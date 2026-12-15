package app.tweakbox.extension.reddit;

import android.util.Log;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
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
 * Reads the public Arctic Shift archive of Reddit (ADR 0019). Off until the user switches on the archive, and then
 * only ids, a username or a community name are sent: never Reddit credentials, the reader's account or cookies.
 * Records stay in memory for this run of the app.
 */
final class Archive {
    private static final String LOG_TAG = "TweakboxArchive";
    private static final String BASE = "https://arctic-shift.photon-reddit.com/api/";
    /** Arctic Shift accepts more, but replies stay bounded. */
    static final int MAX_IDS = 100;
    static final int PAGE = 100;
    private static final long TIMEOUT_S = 12;
    /** Largest reply read, so a broken or hostile reply cannot fill memory. */
    private static final long MAX_BYTES = 4L * 1024 * 1024;
    private static final int CACHE_SIZE = 1000;

    private static final Object LOCK = new Object();
    private static volatile OkHttpClient http;
    private static long coolUntil;
    private static volatile Archive current = new Archive();
    /** Records by fullname ({@code t1_…}, {@code t3_…}). A {@code null} value means the archive does not have it. */
    private final Map<String, JSONObject> cache = new LinkedHashMap<String, JSONObject>(256, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, JSONObject> eldest) {
            return size() > CACHE_SIZE;
        }
    };

    private final Map<String, String> profiles = new LinkedHashMap<String, String>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > 64;
        }
    };

    synchronized boolean remember(String id, String user) {
        if (!id.startsWith("t2_") || bare(id, "t2_") == null) return false;
        profiles.put(id, user);
        return true;
    }

    synchronized boolean validCursor(String id, String user) {
        return user.equalsIgnoreCase(profiles.get(id));
    }

    private Archive() {}

    static Archive session() { return current; }
    boolean active() { return this == current && ExtraFeatures.archive(); }

    enum Kind {
        COMMENT("comments", "t1_"), POST("posts", "t3_");
        final String path;
        final String prefix;
        Kind(String path, String prefix) { this.path = path; this.prefix = prefix; }
    }

    /** Forgets everything, as on an account switch. */
    static void clear() {
        current = new Archive();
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
        for (List<String> batch : batches(wanted, MAX_IDS)) {
            JSONArray data = get(HttpUrl.parse(BASE + kind.path + "/ids").newBuilder()
                    .addQueryParameter("ids", String.join(",", batch))
                    .addQueryParameter("md2html", "false")
                    .build());
            if (data == null) break;
            Map<String, JSONObject> page = new HashMap<>();
            for (int i = 0; i < data.length(); i++) {
                JSONObject record = data.optJSONObject(i);
                String id = record == null ? null : bare(record.optString("id", null), kind.prefix);
                if (id != null && batch.contains(id)) page.put(kind.prefix + id, record);
            }
            synchronized (LOCK) {
                for (String id : batch) cache.put(kind.prefix + id, page.get(kind.prefix + id));
            }
            found.putAll(page);
        }
        return found;
    }

    /**
     * One page of a user's or a community's archived activity, newest first. {@code before} is the
     * {@code created_utc} of the last record on the previous page, or 0 for the first page. Null when the archive
     * cannot answer now.
     */
    List<JSONObject> page(Kind kind, String author, String subreddit, long before) {
        HttpUrl.Builder url = HttpUrl.parse(BASE + kind.path + "/search").newBuilder()
                .addQueryParameter("sort", "desc")
                .addQueryParameter("limit", String.valueOf(PAGE))
                .addQueryParameter("md2html", "false");
        if (author != null) url.addQueryParameter("author", author);
        if (subreddit != null) url.addQueryParameter("subreddit", subreddit);
        if (before > 0) url.addQueryParameter("before", String.valueOf(before));
        JSONArray data = get(url.build());
        if (data == null) return null;
        List<JSONObject> records = new ArrayList<>();
        synchronized (LOCK) {
            for (int i = 0; i < data.length(); i++) {
                JSONObject record = data.optJSONObject(i);
                String id = record == null ? null : bare(record.optString("id", null), kind.prefix);
                if (id == null) continue;
                records.add(record);
                if (author == null || author.equalsIgnoreCase(record.optString("author"))) cache.put(kind.prefix + id, record);
            }
        }
        return records;
    }

    /**
     * Comments of one post created between {@code after} and {@code before} (epoch seconds, exclusive), oldest first,
     * at most {@code pages} pages. Null when the archive cannot answer now.
     */
    List<JSONObject> threadWindow(String postId, long after, long before, int pages) {
        String id = bare(postId, Kind.POST.prefix);
        if (id == null) return null;
        List<JSONObject> records = new ArrayList<>();
        long from = after;
        for (int page = 0; page < pages; page++) {
            JSONArray data = get(HttpUrl.parse(BASE + "comments/search").newBuilder()
                    .addQueryParameter("link_id", id)
                    .addQueryParameter("after", String.valueOf(from))
                    .addQueryParameter("before", String.valueOf(before))
                    .addQueryParameter("sort", "asc")
                    .addQueryParameter("limit", String.valueOf(PAGE))
                    .addQueryParameter("md2html", "false")
                    .build());
            if (data == null) return page == 0 ? null : records;
            long last = from;
            for (int i = 0; i < data.length(); i++) {
                JSONObject record = data.optJSONObject(i);
                if (record == null) continue;
                records.add(record);
                last = Math.max(last, record.optLong("created_utc", last));
            }
            if (data.length() < PAGE || last <= from) break;
            // Records sharing the boundary second are read again on the next page; callers match by id or time.
            from = last - 1;
        }
        return records;
    }

    /** The archive's record of a community, or null. */
    JSONObject community(String name) {
        JSONArray data = get(HttpUrl.parse(BASE + "subreddits/search").newBuilder()
                .addQueryParameter("subreddit", name)
                .addQueryParameter("limit", "1")
                .build());
        return data == null || data.length() == 0 ? null : data.optJSONObject(0);
    }

    /** True while the archive asked us to wait. */
    static boolean coolingDown() {
        synchronized (LOCK) { return System.currentTimeMillis() < coolUntil; }
    }

    // A second view of a thread can arrive before its first lookup has finished.
    private final Map<HttpUrl, java.util.concurrent.FutureTask<JSONArray>> inFlight = new HashMap<>();

    private JSONArray get(HttpUrl url) {
        java.util.concurrent.FutureTask<JSONArray> job;
        synchronized (inFlight) {
            job = inFlight.get(url);
            if (job == null) {
                job = new java.util.concurrent.FutureTask<>(() -> fetch(url));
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

    private JSONArray fetch(HttpUrl url) {
        if (!active()) return null;
        long now = System.currentTimeMillis();
        synchronized (LOCK) {
            if (now < coolUntil) return null;
        }
        Request request = new Request.Builder().url(url)
                .header("User-Agent", "Tweakbox (Android)")
                .header("Accept", "application/json")
                .build();
        try (Response response = client().newCall(request).execute()) {
            long until = cooldown(System.currentTimeMillis(), response.code(),
                    response.header("X-RateLimit-Remaining"), response.header("X-RateLimit-Reset"));
            if (until > 0) {
                synchronized (LOCK) { coolUntil = Math.max(coolUntil, until); }
            }
            ResponseBody body = response.body();
            if (!response.isSuccessful() || body == null) {
                Log.w(LOG_TAG, "Archive HTTP " + response.code());
                return null;
            }
            if (body.contentLength() > MAX_BYTES) return null;
            String text = body.source().request(MAX_BYTES + 1) ? null : body.string();
            if (text == null) {
                Log.w(LOG_TAG, "Archive reply too large");
                return null;
            }
            JSONObject json = new JSONObject(text);
            JSONArray data = json.optJSONArray("data");
            return active() ? data : null;
        } catch (Exception failed) {
            Log.w(LOG_TAG, "Archive request failed (" + failed.getClass().getSimpleName() + ")");
            return null;
        }
    }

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

    private static OkHttpClient client() {
        OkHttpClient current = http;
        if (current != null) return current;
        synchronized (LOCK) {
            if (http == null) http = SignedOutToken.plainClient(TIMEOUT_S);
            return http;
        }
    }
}
