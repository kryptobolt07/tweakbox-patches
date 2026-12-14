package app.tweakbox.extension.reddit;

import android.content.Context;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One directory traversal, published index and serial history writer per active session. */
final class ChatDirectory {
    private static final long RETRY_MS = 60000;
    private static final int PAGE_BUDGET = 10;
    private static final long TIME_BUDGET_MS = 15000;
    private static final long LOCAL_REFRESH_MS = 30000;
    private static final long BUDGET = Math.min(32L << 20, Runtime.getRuntime().maxMemory() / 10);
    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    final ChatStorage storage = new ChatStorage();
    private long refreshed;
    private final ChatCatalog catalog = new ChatCatalog();
    private final ChatRoomPages pages = new ChatRoomPages();
    private final Set<Runnable> listeners = new HashSet<>();
    private boolean pinsRead;
    volatile boolean preparing;
    private long refreshAt;
    private volatile long retryAt;
    private volatile long directoryRetryAt;
    private volatile boolean revoked;
    private volatile boolean paused;
    private volatile Set<String> finished = Collections.emptySet();
    volatile ChatCache snapshot;
    volatile boolean incomplete;
    volatile boolean running;
    volatile boolean limited;
    volatile boolean failed;
    volatile boolean resumable;
    private String rotateAfter;
    volatile int remaining;
    volatile int total;

    synchronized void prepare(Context context, Object session) {
        if (revoked || preparing || running || SystemClock.elapsedRealtime() < refreshAt) return;
        preparing = true;
        Context app = context.getApplicationContext();
        writer.execute(() -> load(app, session));
    }

    synchronized void retry(Context context, Object session) {
        if (SystemClock.elapsedRealtime() < directoryRetryAt) return;
        refreshAt = 0;
        prepare(context, session);
    }

    long cooldown() {
        return Math.max(0, (incomplete ? directoryRetryAt : retryAt) - SystemClock.elapsedRealtime());
    }

    synchronized void watch(Runnable ready) { if (!revoked) listeners.add(ready); }

    synchronized void unwatch(Runnable ready) {
        listeners.remove(ready);
        if (listeners.isEmpty()) paused = true;
    }

    synchronized void revoke() {
        revoked = true;
        paused = true;
        listeners.clear();
        snapshot = null;
        // Pending tasks check revocation before reading, publishing or writing.
        writer.execute(storage::close);
        writer.shutdown();
    }

    private void publish(ChatCache cache) {
        if (revoked) return;
        if (cache != null && cache.browse == null) {
            try {
                cache.prepareBrowse();
            } catch (InterruptedException cancelled) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        synchronized (this) {
            if (revoked) return;
            snapshot = cache;
            for (Runnable listener : listeners) listener.run();
        }
    }

    private void check(Object session, String user) throws InterruptedException {
        if (revoked || Thread.currentThread().isInterrupted()
                || user == null || !user.equals(ChatCache.safeCurrentUserId(session))) throw new InterruptedException();
    }

    private void load(Context context, Object session) {
        if (revoked) return;
        boolean localReady = false;
        try {
            ChatCache local = ChatCache.loadGlobal(context, session);
            String me = local.currentUserId;
            if (me == null || me.isEmpty()) throw new IOException();
            check(session, me);
            catalog.local(session, local);
            localReady = true;
            if (snapshot == null) publish(local);
            try {
                storage.open(context, me);
                if (!pages.complete && storage.fresh(local)) {
                    pages.complete = true;
                    pinsRead = true;
                }
                if (storage.preload(catalog) && !pages.complete) commit();
            } catch (RuntimeException error) {
                storage.failure();
            }
            boolean fetching = !pages.complete;
            pages.collect(catalog, cursor -> {
                check(session, me);
                JSONObject page = ChatDirectoryClient.read(session, cursor);
                check(session, me);
                return page;
            });
            catalog.resolveMissing(room -> {
                check(session, me);
                return ChatDirectoryClient.events(session, room, "before=0&after=0&include=state");
            });
            check(session, me);
            catalog.seed(session);
            if (fetching) refreshed = System.currentTimeMillis();
            syncStorage(true, fetching ? refreshed : 0);
            if (!pinsRead) {
                check(session, me);
                try {
                    catalog.pins(ChatDirectoryClient.pins(session, me), true);
                    pinsRead = true;
                } catch (IOException | JSONException failure) {
                    // Pin reads must never block room discovery or history.
                    if (failure instanceof ChatDirectoryClient.Failure) {
                        int code = ((ChatDirectoryClient.Failure) failure).code;
                        pinsRead = code == 404 || code == 405;
                        if (code == 429) retryAt = SystemClock.elapsedRealtime()
                                + ((ChatDirectoryClient.Failure) failure).delayMs;
                    }
                    ChatSearch.logFailure("Using synced account pins" + reason(failure), null);
                }
            }
            check(session, me);
            incomplete = false;
            commit();
        } catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt();
        } catch (IOException | JSONException | RuntimeException error) {
            incomplete = true;
            if (error instanceof ChatDirectoryClient.Failure && ((ChatDirectoryClient.Failure) error).code == 429) {
                directoryRetryAt = SystemClock.elapsedRealtime() + ((ChatDirectoryClient.Failure) error).delayMs;
            }
            if (!revoked) {
                ChatSearch.logFailure("Room directory incomplete" + reason(error), null);
                if (localReady) {
                    try {
                        catalog.seed(session);
                        syncStorage(false, 0);
                        commit();
                    } catch (RuntimeException unavailable) {
                        ChatSearch.logFailure("Local history unavailable", null);
                    }
                }
            }
        } finally {
            synchronized (this) {
                preparing = false;
                refreshAt = SystemClock.elapsedRealtime() + (incomplete ? RETRY_MS : LOCAL_REFRESH_MS);
                publish(snapshot);
            }
        }
    }

    private void syncStorage(boolean complete, long timestamp) {
        if (revoked) return;
        try {
            storage.sync(catalog, complete, timestamp);
        } catch (RuntimeException error) {
            storage.failure();
        }
    }

    synchronized void configure(Object session, boolean enable, String room, Set<String> searchAfter) {
        if (revoked || snapshot == null) return;
        paused = true;
        writer.execute(() -> {
            if (revoked) return;
            try {
                check(session, snapshot.currentUserId);
                if (enable) {
                    storage.enable(catalog, refreshed);
                } else {
                    storage.clear(room);
                    catalog.clearHistory(room);
                    catalog.seed(session);
                    resumable = false;
                    commit();
                }
                if (searchAfter != null) toggle(session, searchAfter);
            } catch (InterruptedException cancelled) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException unavailable) {
                storage.failure();
            } finally {
                publish(snapshot);
            }
        });
    }

    private static String reason(Exception error) {
        return error instanceof ChatDirectoryClient.Failure
                ? " (HTTP " + ((ChatDirectoryClient.Failure) error).code + ")" : "";
    }

    private void commit() {
        Set<String> done = new HashSet<>();
        for (ChatHistory room : catalog.histories.values()) {
            if (room.pending() == null) done.add(room.state.room.id);
        }
        finished = done;
        limited = catalog.weight >= BUDGET;
        publish(catalog.snapshot());
    }

    boolean available(Set<String> selected) {
        ChatCache cache = snapshot;
        if (cache == null || revoked) return false;
        Set<String> scope = selected.isEmpty() ? cache.roomById.keySet() : selected;
        for (String id : scope) if (!finished.contains(id) && cache.roomById.containsKey(id)) return true;
        return false;
    }

    synchronized void toggle(Object session, Set<String> selected) {
        if (running) {
            paused = true;
            return;
        }
        if (limited || revoked || snapshot == null || SystemClock.elapsedRealtime() < retryAt) return;
        paused = false;
        running = true;
        resumable = false;
        failed = false;
        remaining = total = 0;
        writer.execute(() -> backfill(session, selected));
        publish(snapshot);
    }

    private void backfill(Object session, Set<String> selected) {
        try {
            if (revoked || !pages.complete || incomplete || snapshot == null) throw new IOException();
            String me = snapshot.currentUserId;
            ArrayDeque<ChatHistory> queue = new ArrayDeque<>();
            int start = 0;
            for (int i = 0; i < snapshot.rooms.size(); i++) {
                if (snapshot.rooms.get(i).id.equals(rotateAfter)) start = i + 1;
            }
            for (int i = 0; i < snapshot.rooms.size(); i++) {
                ChatPeople.Member room = snapshot.rooms.get((start + i) % snapshot.rooms.size());
                if (!selected.isEmpty() && !selected.contains(room.id)) continue;
                ChatHistory history = catalog.histories.get(room.id);
                if (history != null && history.pending() != null) queue.add(history);
            }
            remaining = total = queue.size();
            long published = SystemClock.elapsedRealtime();
            final long deadline = published + TIME_BUDGET_MS;
            int requests = 0;
            while (!queue.isEmpty() && !paused && catalog.weight < BUDGET
                    && requests < PAGE_BUDGET && SystemClock.elapsedRealtime() < deadline) {
                check(session, me);
                ChatHistory history = queue.remove();
                ChatHistoryCursor cursor = history.pending();
                String room = history.state.room.id;
                try {
                    requests++;
                    JSONObject page = ChatDirectoryClient.events(session, room, cursor.parameters());
                    check(session, me);
                    JSONArray events = page.optJSONArray("events");
                    if (events == null) events = page.optJSONArray("chunk");
                    long before = history.weight;
                    history.ingest(events, cursor);
                    catalog.weight += history.weight - before;
                    if (history.pending() != null) queue.add(history);
                } catch (ChatDirectoryClient.Failure error) {
                    if (error.code != 403 && error.code != 404) throw error;
                    history.inaccessible = true;
                }
                check(session, me);
                try {
                    storage.savePage(history, catalog);
                } catch (RuntimeException unavailable) {
                    storage.failure();
                    paused = true;
                }
                rotateAfter = room;
                remaining = queue.size();
                if (!queue.isEmpty() && SystemClock.elapsedRealtime() - published >= 1250) {
                    commit();
                    published = SystemClock.elapsedRealtime();
                }
            }
            resumable = !queue.isEmpty();
        } catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException | JSONException error) {
            failed = true;
            if (error instanceof ChatDirectoryClient.Failure && ((ChatDirectoryClient.Failure) error).code == 429) {
                retryAt = SystemClock.elapsedRealtime() + ((ChatDirectoryClient.Failure) error).delayMs;
            }
            if (!revoked) ChatSearch.logFailure("History paused" + reason(error), null);
        } finally {
            if (!revoked && snapshot != null) commit();
            synchronized (this) {
                running = false;
                publish(snapshot);
            }
        }
    }

    static ChatPeople.Member parse(JSONObject room, String me) {
        return ChatRoomState.read(room, me, null).room;
    }
}
