package app.tweakbox.extension.reddit;

import android.annotation.SuppressLint;
import android.content.Context;
import android.net.ConnectivityManager;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * One room list, published index and history download per active session. All state changes run on one writer thread.
 * Older messages load by themselves, one request at a time, while search or the Chats screen is on screen.
 */
final class ChatDirectory {
    /** What a search can tell the user about work in its scope. */
    enum Progress { IDLE, LISTING, LOADING, WAITING, FULL }

    private static final long RETRY_MS = 60_000;
    private static final long MAX_RETRY_MS = 1_800_000;
    private static final long LOCAL_REFRESH_MS = 30_000;
    private static final long PUBLISH_MS = 1250;
    /** Pause between requests while the user waits for results, and while they only look at their chats. */
    private static final long SEARCH_GAP_MS = 250;
    private static final long IDLE_GAP_MS = 1500;
    /** Messages kept in memory. Saved messages beyond it are searched in storage. */
    private static final long BUDGET = Math.max(16L << 20, Runtime.getRuntime().maxMemory() / 6);

    private final ScheduledExecutorService writer = Executors.newSingleThreadScheduledExecutor();
    final ChatStorage storage = new ChatStorage(BUDGET);
    private final ChatCatalog catalog = new ChatCatalog();
    private final ChatRoomPages pages = new ChatRoomPages();
    private final Set<Runnable> listeners = new HashSet<>();
    /** Views that keep the download alive. True means a search is open. */
    private final Map<Object, Boolean> viewers = new HashMap<>();
    /** Rooms that refused or broke in this session. Never ask again and again. */
    private final Set<String> skipped = new HashSet<>();
    private boolean pinsRead;
    private ScheduledFuture<?> next;
    private long nextAt;
    private long refreshAt;
    private int listFailures;
    private int failures;
    private String rotateAfter;
    private String logged;
    private long published;
    private long publishCost;
    private Context app;
    private Object session;
    private volatile ChatPreferences.Keep keep = ChatPreferences.Keep.SAVED;
    /** A settings change is waiting for the writer. Stop long work early. */
    private volatile boolean changing;
    private volatile long retryAt;
    private volatile boolean revoked;
    private volatile Set<String> focus = Collections.emptySet();
    /** Rooms that still have older messages or an unknown state, and whether an unselected search has any. */
    private volatile Set<String> open = Collections.emptySet();
    private volatile boolean anyOpen;
    private volatile boolean full;
    private volatile boolean stale;
    volatile boolean preparing;
    volatile boolean incomplete;
    volatile ChatRooms.Report report;
    volatile ChatCache snapshot;

    synchronized void prepare(Context context, Object active) {
        if (revoked || preparing || SystemClock.elapsedRealtime() < refreshAt) return;
        app = context.getApplicationContext();
        session = active;
        preparing = true;
        writer.execute(this::load);
    }

    synchronized void watch(Runnable ready) { if (!revoked) listeners.add(ready); }
    synchronized void unwatch(Runnable ready) { listeners.remove(ready); }

    /** Call when a view appears on or leaves the screen. Nothing is requested while no view is visible. */
    synchronized void attend(Object viewer, boolean visible, boolean searching) {
        if (revoked) return;
        if (!visible) {
            viewers.remove(viewer);
            return;
        }
        viewers.put(viewer, searching);
        if (searching && stale) writer.execute(this::commit);
        wake(0);
    }

    /** Load these rooms first. An empty set means no preference. Community rooms load only when named here. */
    void focus(Set<String> rooms) {
        if (focus.equals(rooms)) return;
        focus = rooms;
        wake(0);
    }

    private synchronized boolean searching() { return viewers.containsValue(true); }

    /** On mobile data, only an open search may download. Reddit's own manifest grants the network permission. */
    @SuppressLint("MissingPermission")
    private boolean allowed() {
        if (searching()) return true;
        synchronized (this) { if (viewers.isEmpty()) return false; }
        ConnectivityManager network = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
        return network != null && !network.isActiveNetworkMetered();
    }

    /** Run the next step after {@code delay}, or earlier when one is already due before that. */
    private synchronized void wake(long delay) {
        if (revoked || session == null) return;
        long due = SystemClock.elapsedRealtime() + delay;
        if (next != null) {
            if (nextAt <= due) return;
            next.cancel(false);
        }
        nextAt = due;
        next = writer.schedule(this::step, delay, TimeUnit.MILLISECONDS);
    }

    Progress progress(Set<String> scope) {
        if (revoked || keep == ChatPreferences.Keep.OFF) return Progress.IDLE;
        long now = SystemClock.elapsedRealtime();
        if (preparing && !pages.resting()) return now < retryAt ? Progress.WAITING : Progress.LISTING;
        if (!(scope.isEmpty() ? anyOpen : !Collections.disjoint(open, scope))) return Progress.IDLE;
        return full ? Progress.FULL : now < retryAt ? Progress.WAITING : Progress.LOADING;
    }

    /** Apply the current setting. Saved files of every account go when asked, or when saving is turned off. */
    synchronized void apply(Context context, boolean erase, Runnable done) {
        if (revoked) return;
        Context target = context.getApplicationContext();
        changing = true;
        writer.execute(() -> {
            changing = false;
            ChatPreferences.Keep next = ChatPreferences.keep(target);
            boolean wipe = erase || next != ChatPreferences.Keep.SAVED;
            try {
                if (wipe) {
                    storage.close();
                    storage.error = false;
                    if (!ChatStorage.deleteAll(target)) ChatSearch.logFailure("Could not delete saved history", null);
                }
                keep = next;
                if (snapshot != null) {
                    // Rows that were only in the deleted file must count as missing, so they can load again.
                    if (erase || next == ChatPreferences.Keep.OFF || (wipe && catalog.floor > 0)) {
                        catalog.clearHistory();
                        skipped.clear();
                        catalog.seed(session);
                    }
                    if (next == ChatPreferences.Keep.SAVED) save();
                    commit();
                }
            } catch (RuntimeException failure) {
                storage.failure();
            }
            // A list that was never read, because search was off, loads the next time Chats or search is open.
            incomplete = next != ChatPreferences.Keep.OFF && !pages.resting();
            refreshAt = 0;
            wake(0);
            done.run();
        });
    }

    private void save() {
        try {
            storage.begin(app, snapshot.currentUserId, catalog, pages);
        } catch (RuntimeException failure) {
            storage.failure();
        }
    }

    synchronized void revoke() {
        revoked = true;
        listeners.clear();
        viewers.clear();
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

    private void check(String user) throws InterruptedException, IOException {
        if (revoked || user == null || !user.equals(ChatCache.safeCurrentUserId(session))) {
            throw new InterruptedException();
        }
        if (changing) throw new IOException();
    }

    private void load() {
        if (revoked) return;
        keep = ChatPreferences.keep(app);
        boolean localReady = false;
        try {
            ChatCache local = ChatCache.loadGlobal(app, session);
            String me = local.currentUserId;
            if (me == null || me.isEmpty()) throw new IOException();
            check(me);
            if (snapshot == null) publish(local);
            // Oldest evidence first: saved rooms, then the native cache, then the server.
            if (keep == ChatPreferences.Keep.SAVED) {
                try {
                    storage.open(app, me);
                    storage.directory(catalog, pages);
                } catch (RuntimeException error) {
                    storage.failure();
                }
            }
            catalog.local(session, local);
            localReady = true;
            try {
                storage.preload(catalog);
            } catch (RuntimeException error) {
                storage.failure();
            }
            boolean traversing = false;
            if (keep != ChatPreferences.Keep.OFF) {
                if (pages.resting() && System.currentTimeMillis() >= pages.due) pages.restart();
                traversing = !pages.resting();
                if (traversing && storage.saving()) commit();
                if (!pages.partial() || traversing) list(me);
                pins(me, traversing);
            }
            check(me);
            catalog.seed(session);
            syncStorage();
            incomplete = false;
            listFailures = 0;
            commit();
        } catch (InterruptedException cancelled) {
            // Account changed or signed out.
        } catch (IOException | JSONException | RuntimeException error) {
            incomplete = true;
            listFailures++;
            delayed(error);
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
                refreshAt = SystemClock.elapsedRealtime() + (incomplete ? backoff(listFailures) : LOCAL_REFRESH_MS);
                publish(snapshot);
                wake(0);
            }
            String counts = report == null ? null : report.toString();
            if (!revoked && counts != null && !counts.equals(logged)) ChatSearch.logCounts(counts);
            logged = counts;
        }
    }

    private void list(String me) throws IOException, JSONException, InterruptedException {
        pages.collect(catalog, cursor -> {
            check(me);
            JSONObject page = ChatDirectoryClient.read(session, cursor);
            check(me);
            return page;
        }, () -> {
            savedDirectory();
            commitSoon();
        });
    }

    private void pins(String me, boolean traversing) throws InterruptedException, IOException {
        if (pinsRead || (!traversing && catalog.hasSyncedPins())) return;
        check(me);
        try {
            catalog.pins(ChatDirectoryClient.pins(session, me));
            pinsRead = true;
        } catch (IOException | JSONException failure) {
            // Pin reads must never block room discovery or history.
            int code = code(failure);
            pinsRead = code == 404 || code == 405;
            delayed(failure);
            ChatSearch.logFailure("Using synced account pins" + reason(failure), null);
        }
    }

    private void delayed(Exception error) {
        if (code(error) == 429) {
            retryAt = SystemClock.elapsedRealtime() + ((ChatDirectoryClient.Failure) error).delayMs;
        }
    }

    private static long backoff(int failures) {
        return Math.min(MAX_RETRY_MS, RETRY_MS << Math.min(5, Math.max(0, failures - 1)));
    }

    private static int code(Exception error) {
        return error instanceof ChatDirectoryClient.Failure ? ((ChatDirectoryClient.Failure) error).code : 0;
    }

    private static String reason(Exception error) {
        int code = code(error);
        return code == 0 ? "" : " (HTTP " + code + ")";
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

    /** Rebuilding a large index takes time. Never spend more than about a tenth of the writer on it. */
    private void commitSoon() {
        stale = true;
        if (!searching()) return;
        if (SystemClock.elapsedRealtime() - published >= Math.max(PUBLISH_MS, publishCost * 10)) commit();
    }

    private void commit() {
        if (revoked || snapshot == null) return;
        long start = SystemClock.elapsedRealtime();
        Set<String> work = new HashSet<>();
        boolean any = false;
        for (String room : catalog.unresolved(Collections.emptySet(), Integer.MAX_VALUE)) {
            if (skipped.contains(room)) continue;
            any = true;
            work.add(room);
        }
        for (ChatHistory history : catalog.histories.values()) {
            ChatRooms.Room room = catalog.rooms.get(history.state.room.id);
            if (history.pending() == null || !room.readable() || skipped.contains(room.id)) continue;
            work.add(room.id);
            any |= room.type() != ChatRooms.Type.COMMUNITY;
        }
        open = work;
        anyOpen = any;
        full = !storage.saving() && catalog.weight >= BUDGET;
        report = catalog.rooms.report(pages.complete);
        ChatCache next = catalog.snapshot();
        next.stored = storage.older(catalog);
        stale = false;
        publish(next);
        published = SystemClock.elapsedRealtime();
        publishCost = published - start;
    }

    /** One unit of work, then make room for other tasks. Stops by itself when nothing is left or nobody looks. */
    private void step() {
        synchronized (this) { next = null; }
        if (revoked || changing || preparing || !allowed()) return;
        long now = SystemClock.elapsedRealtime();
        if (incomplete && now >= refreshAt && now >= retryAt) {
            prepare(app, session);
            return;
        }
        if (snapshot == null) {
            if (incomplete) wake(Math.max(1000, Math.max(refreshAt, retryAt) - now));
            return;
        }
        if (keep == ChatPreferences.Keep.OFF) return;
        if (now < retryAt) {
            publish(snapshot);
            wake(retryAt - now);
            return;
        }
        long delay = -1;
        try {
            String me = snapshot.currentUserId;
            check(me);
            Set<String> first = focus;
            if (advance(me, first) || (!first.isEmpty() && advance(me, Collections.emptySet()))) {
                delay = searching() ? SEARCH_GAP_MS : IDLE_GAP_MS;
                commitSoon();
            }
            failures = 0;
        } catch (InterruptedException cancelled) {
            return;
        } catch (IOException | RuntimeException error) {
            failures++;
            retryAt = SystemClock.elapsedRealtime() + Math.min(MAX_RETRY_MS, 5000L << Math.min(8, failures - 1));
            delayed(error);
            if (!revoked && !changing) ChatSearch.logFailure("History paused" + reason(error), null);
            delay = Math.max(0, retryAt - SystemClock.elapsedRealtime());
        }
        if (delay < 0 || delay > IDLE_GAP_MS) {
            if (stale) commit();
            else publish(snapshot);
        }
        if (delay < 0) {
            // Nothing is open. Try the list again later if it did not finish.
            if (!incomplete) return;
            delay = Math.max(1000, refreshAt - SystemClock.elapsedRealtime());
        }
        wake(delay);
    }

    /** Returns false when the scope has nothing left. Problems with one room never stop the others. */
    private boolean advance(String me, Set<String> scope) throws IOException, InterruptedException {
        for (String room : catalog.unresolved(scope, Integer.MAX_VALUE)) {
            if (skipped.contains(room)) continue;
            ask(me, room, () -> {
                // Ask for state only. This returns no messages, and the answer is never requested twice.
                JSONObject state = ChatDirectoryClient.events(session, room, "before=0&after=0&include=state");
                check(me);
                catalog.resolve(room, state);
                catalog.seedRooms();
            });
            savedDirectory();
            return true;
        }
        for (String room : catalog.anonymous(scope, Integer.MAX_VALUE)) {
            if (skipped.contains(room)) continue;
            ask(me, room, () -> {
                JSONObject members;
                try {
                    members = ChatDirectoryClient.members(session, room);
                } catch (ChatDirectoryClient.Failure refused) {
                    // This says nothing about the messages, so it must not count as lost access.
                    if (refused.code == 403 || refused.code == 404) return;
                    throw refused;
                }
                check(me);
                catalog.members(room, members);
            });
            catalog.rooms.asked(room);
            skipped.remove(room);
            savedDirectory();
            return true;
        }
        if (!storage.saving() && catalog.weight >= BUDGET) return false;
        List<ChatHistory> waiting = catalog.pending(scope);
        waiting.removeIf(history -> skipped.contains(history.state.room.id));
        if (waiting.isEmpty()) return false;
        int start = 0;
        for (int i = 0; i < waiting.size(); i++) {
            if (waiting.get(i).state.room.id.equals(rotateAfter)) start = i + 1;
        }
        // Every chat moves back in time at the same pace, so recent months fill in first.
        ChatHistory history = waiting.get(start % waiting.size());
        String room = history.state.room.id;
        rotateAfter = room;
        ChatHistoryCursor cursor = history.pending();
        ask(me, room, () -> {
            JSONObject page = ChatDirectoryClient.events(session, room, cursor.parameters());
            check(me);
            JSONArray events = page.optJSONArray("events");
            if (events == null) events = page.optJSONArray("chunk");
            long before = history.weight;
            history.ingest(events, cursor);
            catalog.weight += history.weight - before;
        });
        try {
            if (catalog.rooms.lost(room)) storage.purge(catalog, pages);
            else if (!skipped.contains(room)) storage.savePage(catalog, history);
        } catch (RuntimeException unavailable) {
            storage.failure();
        }
        return true;
    }

    private interface Request { void run() throws IOException, JSONException, InterruptedException; }

    /** Connection, session and server problems stop the download. Anything else only concerns this room. */
    private void ask(String me, String room, Request request) throws IOException, InterruptedException {
        check(me);
        try {
            request.run();
        } catch (ChatDirectoryClient.Failure error) {
            if (error.code == 401 || error.code == 429 || error.code >= 500) throw error;
            if (error.code == 403 || error.code == 404) catalog.deny(room);
            else skipped.add(room);
        } catch (ChatDirectoryClient.Unreachable error) {
            throw error;
        } catch (IOException | JSONException malformed) {
            if (changing) throw new IOException();
            skipped.add(room);
        }
    }
}
