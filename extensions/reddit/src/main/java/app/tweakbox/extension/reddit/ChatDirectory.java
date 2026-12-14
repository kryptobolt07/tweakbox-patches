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
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One directory traversal, published index and serial history writer per active session. */
final class ChatDirectory {
    private static final long RETRY_MS = 60000;
    private static final int PAGE_BUDGET = 10;
    private static final int LOOKUP_BUDGET = 3;
    private static final long PUBLISH_MS = 1250;
    private static final long TIME_BUDGET_MS = 15000;
    private static final long LOCAL_REFRESH_MS = 30000;
    private static final long BUDGET = Math.min(32L << 20, Runtime.getRuntime().maxMemory() / 10);
    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    final ChatStorage storage = new ChatStorage();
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
    private volatile boolean refreshRequested;
    /** Rooms a history search could still advance, and whether an unselected search would do any work. */
    private volatile Set<String> open = Collections.emptySet();
    private volatile boolean anyOpen;
    volatile ChatRooms.Report report;
    private String logged;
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

    /** Resume an interrupted list. Start over only when the last traversal ended, finished or not. */
    synchronized void retry(Context context, Object session) {
        if (SystemClock.elapsedRealtime() < directoryRetryAt) return;
        refreshAt = 0;
        refreshRequested = true;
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
            if (snapshot == null) publish(local);
            // Oldest evidence first: saved rooms, then the native cache, then the server.
            try {
                storage.open(context, me);
                storage.directory(catalog, pages);
            } catch (RuntimeException error) {
                storage.failure();
            }
            catalog.local(session, local);
            localReady = true;
            try {
                storage.preload(catalog);
            } catch (RuntimeException error) {
                storage.failure();
            }
            if (refreshRequested ? pages.resting() : pages.complete && System.currentTimeMillis() >= pages.due) {
                pages.restart();
            }
            refreshRequested = false;
            boolean traversing = !pages.resting();
            if (traversing && storage.enabled) commit();
            long[] shown = {SystemClock.elapsedRealtime()};
            pages.collect(catalog, cursor -> {
                check(session, me);
                JSONObject page = ChatDirectoryClient.read(session, cursor);
                check(session, me);
                return page;
            }, () -> {
                savedDirectory();
                if (SystemClock.elapsedRealtime() - shown[0] < PUBLISH_MS) return;
                commit();
                shown[0] = SystemClock.elapsedRealtime();
            });
            check(session, me);
            catalog.seed(session);
            if (!pinsRead && (traversing || !catalog.hasSyncedPins())) {
                try {
                    catalog.pins(ChatDirectoryClient.pins(session, me));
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
            syncStorage();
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
                        syncStorage();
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
            String counts = report == null ? null : report.toString();
            if (!revoked && counts != null && !counts.equals(logged)) ChatSearch.logCounts(counts);
            logged = counts;
        }
    }

    private void savedDirectory() {
        if (revoked) return;
        try {
            storage.saveDirectory(catalog, pages);
        } catch (RuntimeException error) {
            storage.failure();
        }
    }

    private void syncStorage() {
        if (revoked) return;
        try {
            storage.sync(catalog, pages);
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
                    storage.enable(catalog, pages);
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
        Set<String> work = new HashSet<>(catalog.unresolved(Collections.emptySet(), Integer.MAX_VALUE));
        boolean any = !work.isEmpty() || !catalog.pending(Collections.emptySet()).isEmpty();
        for (ChatHistory room : catalog.histories.values()) {
            String id = room.state.room.id;
            if (room.pending() != null && catalog.rooms.readable(id)) work.add(id);
        }
        open = work;
        anyOpen = any;
        limited = catalog.weight >= BUDGET;
        report = catalog.rooms.report(pages.complete);
        publish(catalog.snapshot());
    }

    boolean available(Set<String> selected) {
        if (snapshot == null || revoked) return false;
        return selected.isEmpty() ? anyOpen : !Collections.disjoint(open, selected);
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
            int requests = 0;
            for (String room : catalog.unresolved(selected, LOOKUP_BUDGET)) {
                if (paused) break;
                check(session, me);
                requests++;
                lookup(session, me, room);
            }
            List<ChatHistory> waiting = catalog.pending(selected);
            int start = 0;
            for (int i = 0; i < waiting.size(); i++) {
                if (waiting.get(i).state.room.id.equals(rotateAfter)) start = i + 1;
            }
            Collections.rotate(waiting, -start);
            ArrayDeque<ChatHistory> queue = new ArrayDeque<>(waiting);
            remaining = total = queue.size();
            long published = SystemClock.elapsedRealtime();
            final long deadline = published + TIME_BUDGET_MS;
            while (!queue.isEmpty() && !paused && catalog.weight < BUDGET
                    && requests < PAGE_BUDGET && SystemClock.elapsedRealtime() < deadline) {
                check(session, me);
                ChatHistory history = queue.remove();
                ChatHistoryCursor cursor = history.pending();
                String room = history.state.room.id;
                boolean refused = false;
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
                    catalog.deny(room);
                    refused = true;
                }
                check(session, me);
                try {
                    if (refused) storage.purge(catalog, pages);
                    else storage.savePage(history);
                } catch (RuntimeException unavailable) {
                    storage.failure();
                    paused = true;
                }
                rotateAfter = room;
                remaining = queue.size();
                if (!queue.isEmpty() && SystemClock.elapsedRealtime() - published >= PUBLISH_MS) {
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

    /** Ask for state only. This returns no messages, and the answer is never requested twice. */
    private void lookup(Object session, String me, String room)
            throws IOException, JSONException, InterruptedException {
        try {
            JSONObject state = ChatDirectoryClient.events(session, room, "before=0&after=0&include=state");
            check(session, me);
            catalog.resolve(room, state);
            catalog.seedRooms();
        } catch (ChatDirectoryClient.Failure error) {
            // One odd room must not stop every later history search. Session and server problems still do.
            if (error.code == 401 || error.code == 429 || error.code >= 500) throw error;
            if (error.code == 403 || error.code == 404) catalog.deny(room);
            else catalog.rooms.checked(room);
        }
        savedDirectory();
    }
}
