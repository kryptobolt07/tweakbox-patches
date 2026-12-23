package app.tweakbox.extension.reddit;

import android.util.Log;
import okhttp3.HttpUrl;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Reads the public archives of Reddit (ADR 0019, ADR 0021): Arctic Shift first, then PullPush where the first one
 * cannot answer or does not have the thing. Off until the user switches them on, and then only ids, a username or a
 * community name are sent: never Reddit credentials, the reader's account or cookies. Public pages are cached
 * privately for a day, scoped to the active account.
 *
 * <p>Null means nobody could say. "The archive does not have it" is only remembered when every source that may be
 * asked has answered.
 */
final class Archive {
    private static final String LOG_TAG = "TweakboxArchive";
    /** The archives accept more, but replies stay bounded. */
    static final int MAX_IDS = 100;
    static final int PAGE = 25;
    private static final int AUTHOR_PAGE = 100;
    private static final int CACHE_SIZE = 1000;

    private static final Object LOCK = new Object();

    /** The archives that may be asked, in the order they are asked. */
    static List<ArchiveSource> sources() {
        List<ArchiveSource> sources = new ArrayList<>(2);
        if (ArchiveSource.ARCTIC.enabled()) sources.add(ArchiveSource.ARCTIC);
        if (ArchiveSource.PULLPUSH.enabled()) sources.add(ArchiveSource.PULLPUSH);
        return sources;
    }

    static void answered(boolean ok, long now) { ArchiveSource.ARCTIC.answered(ok, now); }

    static boolean down(long now) { return ArchiveSource.ARCTIC.down(now); }

    /** Lets each source be asked once more now, for a retry the user asked for. */
    static void probe() {
        ArchiveSource.ARCTIC.probe();
        ArchiveSource.PULLPUSH.probe();
    }

    private static volatile Archive current = new Archive();
    /** Records by fullname ({@code t1_…}, {@code t3_…}). A {@code null} value means the archive does not have it. */
    private final Map<String, JSONObject> cache = new LinkedHashMap<String, JSONObject>(256, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, JSONObject> eldest) {
            return size() > CACHE_SIZE;
        }
    };

    final ActivityRecovery activity = new ActivityRecovery();
    private Archive() {}

    static Archive session() { return current; }
    boolean active() { return this == current && ExtraFeatures.archive(); }

    /** The set of sources changed: what nobody had, and which pages stand, is open again. */
    void reconsider() {
        synchronized (LOCK) { cache.values().removeIf(java.util.Objects::isNull); }
        activity.forgetPages();
    }

    enum Kind {
        COMMENT("comments", "t1_"), POST("posts", "t3_");
        final String path;
        final String prefix;
        Kind(String path, String prefix) { this.path = path; this.prefix = prefix; }
    }

    private static volatile String owner;

    static synchronized void bind(Object id, boolean switched) {
        if (switched) clear();
        String digest = id == null ? null : ArchiveStore.digest(id.toString());
        owner = digest == null ? null : digest + "-";
        store = null;
    }

    /** Forgets everything, as on an account switch. */
    static synchronized void clear() {
        current = new Archive();
        SearchStreams.clear();
        NativeSearchReplay.clear();
        ArchiveStore kept = ArchiveStore.app("");
        if (kept != null) kept.clear();
        store = null;
        ArchiveComments.clear();
        NsfwPolicy.reset();
        AuthorIcons.clear();
        CommentCommunities.clear();
        ActivityBadges.clear();
        ActivityFilters.clear();
    }

    /**
     * Archive records for the given ids (with or without their prefix), keyed by fullname. Missing ids are left out.
     * Blocks the calling thread: never call it on the main thread.
     */
    Map<String, JSONObject> byIds(Kind kind, Collection<String> ids) {
        Map<String, JSONObject> found = new HashMap<>();
        List<String> wanted = new ArrayList<>();
        synchronized (LOCK) {
            for (String raw : ids) {
                String id = bare(raw, kind.prefix);
                if (id == null) continue;
                String key = kind.prefix + id;
                if (cache.containsKey(key)) {
                    JSONObject known = cache.get(key);
                    if (known != null) found.put(key, known);
                } else if (!wanted.contains(id)) {
                    wanted.add(id);
                }
            }
        }
        ArchiveStore disk = kind == Kind.POST && !wanted.isEmpty() ? store() : null;
        if (disk != null) {
            long now = System.currentTimeMillis();
            for (java.util.Iterator<String> it = wanted.iterator(); it.hasNext();) {
                String id = it.next();
                JSONObject saved = disk.post(id, now);
                if (saved == null) continue;
                found.put(kind.prefix + id, saved);
                synchronized (LOCK) { cache.put(kind.prefix + id, saved); }
                it.remove();
            }
        }
        for (List<String> batch : batches(wanted, MAX_IDS)) {
            List<String> left = new ArrayList<>(batch);
            boolean asked = false, everyone = true;
            for (ArchiveSource source : sources()) {
                if (left.isEmpty()) break;
                JSONArray data = get(source, source.ids(kind, left), RETRIES);
                if (data == null) {
                    everyone = false;
                    continue;
                }
                asked = true;
                Map<String, JSONObject> page = new HashMap<>();
                for (int i = 0; i < data.length(); i++) {
                    JSONObject record = data.optJSONObject(i);
                    String id = record == null ? null : bare(record.optString("id", null), kind.prefix);
                    if (id != null && left.remove(id)) page.put(kind.prefix + id, record);
                }
                // Kept before the next source is asked, so a caller that stops waiting still finds these.
                synchronized (LOCK) { page.forEach((key, record) -> remember(kind, key, record)); }
                found.putAll(page);
            }
            if (!asked) break;
            if (everyone) synchronized (LOCK) { for (String id : left) remember(kind, kind.prefix + id, null); }
        }
        return found;
    }

    // Called under LOCK. An overlapping empty or placeholder page cannot erase an earlier success.
    private void remember(Kind kind, String key, JSONObject value) {
        JSONObject old = cache.get(key);
        if (old != null && value == null) return;
        if (kind == Kind.COMMENT && old != null && ThreadRecovery.usable(old.optString("body", null))
                && ThreadRecovery.allowed(value) && (!ThreadRecovery.usable(value.optString("body", null))
                || value.isNull("author") && !old.isNull("author"))) return;
        cache.put(key, value);
    }

    void rememberThread(String post, List<JSONObject> rows) {
        if (rows == null) return;
        synchronized (LOCK) {
            for (JSONObject row : rows) {
                String id = bare(row.optString("id"), "t1_");
                if (id != null && post.equalsIgnoreCase(row.optString("link_id"))) remember(Kind.COMMENT, "t1_" + id, row);
            }
        }
    }

    JSONObject cachedPost(String id) {
        synchronized (LOCK) { return cache.get(id); }
    }

    Map<String, JSONObject> knownComments(Collection<String> ids) {
        Map<String, JSONObject> known = new HashMap<>();
        synchronized (LOCK) {
            for (String id : ids) {
                JSONObject row = cache.get(id);
                if (row != null) known.put(id, row);
            }
        }
        return known;
    }

    /** Whether the archive already answered for this record, even if only to say it has none. */
    boolean answered(Kind kind, String fullname) {
        String id = bare(fullname, kind.prefix);
        if (id == null) return false;
        synchronized (LOCK) { return cache.containsKey(kind.prefix + id); }
    }

    /**
     * One page of a user's or a community's archived activity, newest first. {@code before} is the
     * {@code created_utc} of the last record on the previous page, or 0 for the first page. Null when the archive
     * cannot answer now.
     */
    List<JSONObject> page(Kind kind, String author, String subreddit, long before) {
        return page(kind, author, subreddit, before, false);
    }

    /** One page of archived activity in newest-first ({@code ascending=false}) or oldest-first order. */
    List<JSONObject> page(Kind kind, String author, String subreddit, long boundary, boolean ascending) {
        // A small first read helps cold profiles. Later author pages cost about the same at 100 rows as at 10, and
        // skipping long runs of ineligible rows (a quarantined community, say) would otherwise take ten times the calls.
        return page(kind, author, subreddit, boundary, ascending,
                author == null && kind == Kind.POST ? PAGE : boundary > 0 && author != null ? AUTHOR_PAGE : 10);
    }

    /**
     * A newest-first page sized for a search scan, which matches terms on the device: the largest page the archive
     * serves, since most rows will not match. Null when the archive cannot answer now.
     */
    List<JSONObject> scan(Kind kind, String author, String subreddit, long before) {
        return page(kind, author, subreddit, before, false, AUTHOR_PAGE);
    }

    private Records page(Kind kind, String author, String subreddit, long boundary, boolean ascending, int size) {
        // Further down a list the only archive that answers may end it. The next visit asks both again.
        return first(boundary > 0, source -> page(source, kind, author, subreddit, boundary, ascending, size));
    }

    /** Rows from one source. */
    static class Rows extends ArrayList<JSONObject> {
        /** Every source asked before settling on these rows answered, so asking again would change nothing. */
        boolean settled = true;

        boolean none() { return isEmpty(); }
    }

    /**
     * The first source that has something. Having nothing is the first archive's word to give: when it is silent and
     * another one has nothing, nobody can say, unless {@code anyEnd} lets whoever answered end a list.
     */
    private static <T extends Rows> T first(boolean anyEnd, java.util.function.Function<ArchiveSource, T> read) {
        T empty = null;
        boolean everyone = true, believed = false;
        for (ArchiveSource source : sources()) {
            T rows = read.apply(source);
            if (rows == null) {
                everyone = false;
            } else if (!rows.none()) {
                rows.settled = everyone;
                return rows;
            } else if (empty == null) {
                empty = rows;
                believed = everyone || anyEnd;
            }
        }
        if (empty == null || !believed) return null;
        empty.settled = everyone;
        return empty;
    }

    private Records page(ArchiveSource source, Kind kind, String author, String subreddit, long boundary,
                         boolean ascending, int size) {
        int smaller = source.fallbackSize(false);
        boolean canShrink = smaller > 0 && size > smaller;
        JSONArray data = get(source, source.page(kind, author, subreddit, boundary, ascending, size), canShrink ? 0 : 1);
        if (data == null) {
            long now = System.currentTimeMillis();
            if (!canShrink || !active() || source.coolingDown(now) || source.down(now) || !pause(600)) return null;
            // A busy archive answers smaller pages; the caller pages on, judging fullness against this size.
            return page(source, kind, author, subreddit, boundary, ascending, smaller);
        }
        Records records = Records.of(data, size, boundary, ascending);
        synchronized (LOCK) {
            for (JSONObject record : records) {
                String id = bare(record.optString("id", null), kind.prefix);
                if (id != null && (author == null || author.equalsIgnoreCase(record.optString("author")))
                        && (subreddit == null || subreddit.equalsIgnoreCase(record.optString("subreddit")))) {
                    remember(kind, kind.prefix + id, record);
                }
            }
        }
        return records;
    }

    private static boolean pause(long ms) {
        try {
            Thread.sleep(ms);
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** One archive page. A page the source filled means more may follow. */
    static final class Records extends Rows {
        /** How many rows the source sent, before any were left for the next page. */
        final int raw;
        private final boolean full;
        private Records(int raw, boolean full) {
            this.raw = raw;
            this.full = full;
        }

        /**
         * The rows on the asked side of the boundary. A full page gives up its last second, which the source may have
         * cut in half: the next page starts there, from whichever source answers it.
         */
        static Records of(JSONArray data, int limit, long boundary, boolean ascending) {
            Records records = new Records(data.length(), data.length() >= limit);
            long last = 0;
            boolean several = false;
            for (int i = 0; i < data.length(); i++) {
                JSONObject record = data.optJSONObject(i);
                if (record == null) continue;
                long time = record.optLong("created_utc");
                if (boundary > 0 && time > 0 && (ascending ? time <= boundary : time >= boundary)) continue;
                records.add(record);
                if (time <= 0) continue;
                several |= last > 0 && last != time;
                last = last == 0 ? time : ascending ? Math.max(last, time) : Math.min(last, time);
            }
            if (records.full && several) {
                final long cut = last;
                records.removeIf(record -> record.optLong("created_utc") == cut);
            }
            return records;
        }

        boolean full() { return full; }

        @Override boolean none() { return raw == 0; }
    }

    /**
     * Comments of one post created between {@code after} and {@code before} (epoch seconds, exclusive), oldest first,
     * at most {@code pages} pages. Null when no archive can answer now.
     */
    List<JSONObject> threadWindow(String postId, long after, long before, int pages) {
        String id = bare(postId, Kind.POST.prefix);
        return id == null ? null : first(false, source -> threadWindow(source, id, after, before, pages));
    }

    private ThreadRecords threadWindow(ArchiveSource source, String id, long after, long before, int pages) {
        ThreadRecords records = new ThreadRecords(true);
        long from = after;
        for (int page = 0; page < pages; page++) {
            JSONArray data = get(source, source.thread(id, from, before, PAGE), RETRIES);
            if (data == null) return page == 0 ? null : records;
            long last = addThread(records, data, id, from);
            if (data.length() < PAGE || last <= from) break;
            // Records sharing the boundary second are read again on the next page; callers match by id or time.
            from = last - 1;
        }
        return records;
    }

    /** Adds the comments that belong to the post and returns the time of the last one. */
    private static long addThread(List<JSONObject> records, JSONArray data, String post, long last) {
        for (int i = 0; i < data.length(); i++) {
            JSONObject record = data.optJSONObject(i);
            if (record == null) continue;
            String link = bare(record.optString("link_id", null), Kind.POST.prefix);
            if (link != null && !link.equals(post)) continue;
            records.add(record);
            last = Math.max(last, record.optLong("created_utc", last));
        }
        return last;
    }

    /** A whole thread's comments, oldest first, up to {@code pages} pages of 100. Null when none can answer now. */
    List<JSONObject> thread(String postId, int pages) { return threadFrom(postId, 0, pages); }

    /** One stretch of an archived thread's comments, plus whether the archive genuinely reached its end. */
    static final class ThreadRecords extends Rows {
        final boolean complete;

        ThreadRecords(boolean complete) {
            this.complete = complete;
        }
    }

    /**
     * The next stretch of a thread for comment paging: up to {@code pages} pages of 100, oldest first, starting at
     * {@code fromUtc} (epoch seconds; 0 for the start). Records of the boundary second come again, callers match by
     * id. Stops after a soft wall-clock budget once at least one page has loaded, so long threads return a first page
     * plus a native More row instead of timing out. When a page of 100 runs too long the source is asked for its
     * smaller size. Null when no archive can answer now.
     */
    List<JSONObject> threadFrom(String postId, long fromUtc, int pages) {
        String id = bare(postId, Kind.POST.prefix);
        if (id == null) return null;
        return first(false, source -> {
            ThreadRecords records = threadFrom(source, id, fromUtc, pages, 100, 0);
            int smaller = source.fallbackSize(true);
            return records != null || smaller == 0 ? records
                    : threadFrom(source, id, fromUtc, pages * (100 / smaller), smaller, RETRIES);
        });
    }

    private static final long THREAD_BUDGET_MS = 5500L;

    private ThreadRecords threadFrom(ArchiveSource source, String id, long fromUtc, int pages, int size, int retries) {
        List<JSONObject> records = new ArrayList<>();
        long from = Math.max(0, fromUtc);
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(THREAD_BUDGET_MS);
        boolean complete = false;
        for (int page = 0; page < pages; page++) {
            if (page > 0 && System.nanoTime() >= deadline) break;
            JSONArray data = get(source, source.thread(id, from > 0 ? from - 1 : 0, 0, size), page == 0 ? retries : 0);
            if (data == null) {
                if (page == 0) return null;
                break;
            }
            long last = addThread(records, data, id, from);
            if (data.length() < size || last <= from) {
                complete = true;
                break;
            }
            from = last;
        }
        ThreadRecords out = new ThreadRecords(complete);
        out.addAll(records);
        return out;
    }

    /** Posts with at most this many comments have their whole archived thread read to find left-out replies. */
    static final int DISCOVER_MAX_COMMENTS = 1000;
    private final Map<String, List<JSONObject>> discovered = java.util.Collections.synchronizedMap(
            new java.util.LinkedHashMap<String, List<JSONObject>>(16, 0.75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<String, List<JSONObject>> eldest) {
                    return size() > 8;
                }
            });

    /** A post's archived thread for finding left-out replies, read once per session. Null when unavailable now. */
    List<JSONObject> discoveryThread(String postId) {
        List<JSONObject> known = discovered.get(postId);
        if (known != null) return known;
        List<JSONObject> records = thread(postId, DISCOVER_MAX_COMMENTS / 100);
        // A part of a thread serves this view. The next one reads on.
        if (records instanceof ThreadRecords && ((ThreadRecords) records).complete && ((ThreadRecords) records).settled) {
            discovered.put(postId, records);
        }
        return records;
    }

    private final Map<String, JSONObject> communities = new HashMap<>();

    /** The archive's record of a community (matched case-insensitively on {@code display_name}), or null. */
    JSONObject community(String name, String id) {
        if (name == null || name.isEmpty()) return null;
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        synchronized (communities) {
            if (communities.containsKey(lower)) return communities.get(lower);
        }
        JSONObject found = lookupCommunity(lower, id);
        if (found != null) {
            synchronized (communities) { communities.put(lower, found); }
        }
        return found;
    }

    /** The community's record if it was looked up already this session; never blocks. */
    JSONObject knownCommunity(String name) {
        if (name == null) return null;
        synchronized (communities) { return communities.get(name.toLowerCase(java.util.Locale.ROOT)); }
    }

    private JSONObject lookupCommunity(String lower, String id) {
        String bare = bare(id, "t5_");
        if (bare == null) return null;
        JSONArray data = null;
        for (ArchiveSource source : sources()) {
            HttpUrl named = source.community(lower, null);
            if (named == null) continue;
            data = get(source, named, 0);
            if (data != null && data.length() == 0) data = get(source, source.community(lower, bare), 0);
        }
        return matchingCommunity(data, lower, bare);
    }

    static JSONObject matchingCommunity(JSONArray data, String name, String id) {
        for (int i = 0; data != null && i < data.length(); i++) {
            JSONObject item = data.optJSONObject(i);
            if (item != null && name.equalsIgnoreCase(item.optString("display_name"))
                    && id.equals(bare(item.optString("id"), "t5_"))) return item;
        }
        return null;
    }

    /** True while every archive that may be asked told us to wait. */
    static boolean coolingDown() {
        long now = System.currentTimeMillis();
        List<ArchiveSource> sources = sources();
        for (ArchiveSource source : sources) if (!source.coolingDown(now)) return false;
        return !sources.isEmpty();
    }

    // A second view of a thread can arrive before its first lookup has finished.
    private final Map<HttpUrl, java.util.concurrent.FutureTask<JSONArray>> inFlight = new HashMap<>();

    private static final long KEEP_MS = 10 * 60_000L;
    // Parsed responses retain entire JSON trees. Disk still serves evicted pages.
    private static final int KEEP = 24;

    /** Recent answers by URL, so revisiting a page or thread doesn't ask the archive again. */
    private final Map<HttpUrl, Object[]> answers = new java.util.LinkedHashMap<HttpUrl, Object[]>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<HttpUrl, Object[]> eldest) {
            return size() > KEEP;
        }
    };

    private JSONArray get(ArchiveSource source, HttpUrl url, int retries) {
        synchronized (answers) {
            Object[] kept = answers.get(url);
            if (kept != null && System.currentTimeMillis() - (Long) kept[0] < KEEP_MS) return (JSONArray) kept[1];
        }
        return share(source, url, retries);
    }

    private JSONArray load(ArchiveSource source, HttpUrl url, int retries) {
        if (!active()) return null;
        ArchiveStore store = store();
        JSONArray data = store == null ? null : store.read(url.toString(), System.currentTimeMillis());
        if (data == null) {
            data = fetch(source, url, retries);
            if (data != null && store != null && active()) store.write(url.toString(), data);
        }
        if (data != null) {
            synchronized (answers) { answers.put(url, new Object[]{System.currentTimeMillis(), data}); }
        }
        return data;
    }

    private static volatile ArchiveStore store;

    private static synchronized ArchiveStore store() {
        if (owner == null) return null;
        ArchiveStore kept = store;
        if (kept == null) kept = store = ArchiveStore.app(owner);
        return kept;
    }

    private JSONArray share(ArchiveSource source, HttpUrl url, int retries) {
        java.util.concurrent.FutureTask<JSONArray> job;
        synchronized (inFlight) {
            job = inFlight.get(url);
            if (job == null) {
                // A previous task may have completed between the fast cache check and joining this flight.
                synchronized (answers) {
                    Object[] kept = answers.get(url);
                    if (kept != null && System.currentTimeMillis() - (Long) kept[0] < KEEP_MS) return (JSONArray) kept[1];
                }
                job = new java.util.concurrent.FutureTask<>(() -> load(source, url, retries));
                inFlight.put(url, job);
            }
        }
        job.run();
        try {
            return job.get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        } catch (java.util.concurrent.ExecutionException failed) {
            Log.w(LOG_TAG, "Archive lookup failed");
            return null;
        } finally {
            synchronized (inFlight) {
                if (job.isDone() && inFlight.get(url) == job) inFlight.remove(url);
            }
        }
    }

    private JSONArray fetch(ArchiveSource source, HttpUrl url, int retries) {
        int[] status = new int[1];
        JSONArray data = active() ? source.ask(url, status) : null;
        // The archive answers 422 when a query runs past its time limit under load; a later try often succeeds.
        for (int attempt = 1; data == null && status[0] == 422 && attempt <= retries; attempt++) {
            if (!pause(RETRY_MS * attempt)) return null;
            data = active() ? source.ask(url, status) : null;
        }
        return active() ? data : null;
    }

    private static final long RETRY_MS = 800L;
    private static final int RETRIES = 2;

    /**
     * When to try again after a reply, or 0 to go on. A 429 without a time waits a minute. A wait never exceeds ten
     * minutes, so a wrong header cannot switch the archive off for good.
     */
    static long cooldown(long now, int status, String remaining, String reset) {
        boolean exhausted = status == 429 || "0".equals(remaining == null ? null : remaining.trim());
        if (!exhausted) return 0;
        long until = 0;
        if (reset != null) {
            try {
                double value = Double.parseDouble(reset.trim());
                if (value > 1e12) until = (long) value;
                else if (value > 1e9) until = (long) (value * 1000);
                else if (value >= 0) until = now + (long) (value * 1000);
            } catch (NumberFormatException ignored) {
                // Fall through to the default wait.
            }
        }
        if (until <= now) until = now + 60_000L;
        return Math.min(until, now + 600_000L);
    }

    /** The id without its prefix, or null when it is not a plain base-36 id. */
    static String bare(String id, String prefix) {
        if (id == null) return null;
        String value = id.trim().toLowerCase(java.util.Locale.US);
        if (value.startsWith(prefix)) value = value.substring(prefix.length());
        if (value.isEmpty() || value.length() > 13) return null;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'z'))) return null;
        }
        return value;
    }

    static <T> List<List<T>> batches(List<T> items, int size) {
        if (items.isEmpty()) return Collections.emptyList();
        List<List<T>> out = new ArrayList<>();
        for (int i = 0; i < items.size(); i += size) out.add(items.subList(i, Math.min(items.size(), i + size)));
        return out;
    }
}
