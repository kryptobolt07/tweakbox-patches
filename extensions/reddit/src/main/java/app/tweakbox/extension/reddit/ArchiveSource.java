package app.tweakbox.extension.reddit;

import android.util.Log;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Locale;

/**
 * One public archive of Reddit: its addresses and parameter names, how often it may be asked, and when it must be
 * left alone. {@link Archive} decides which one to ask (ADR 0021). A source only ever gets item ids, a username or a
 * community name: never Reddit credentials, the reader's account, cookies or search text.
 */
abstract class ArchiveSource {
    private static final String LOG_TAG = "TweakboxArchive";
    /** Largest reply read, so a broken or hostile reply cannot fill memory. */
    private static final long MAX_BYTES = 4L * 1024 * 1024;

    /** What came back: the status, the body when it was successful, and the rate limit headers. */
    static final class Reply {
        final int status;
        final String body, remaining, reset;

        Reply(int status, String body, String remaining, String reset) {
            this.status = status;
            this.body = body;
            this.remaining = remaining;
            this.reset = reset;
        }
    }

    interface Transport {
        Reply get(HttpUrl url) throws IOException;
    }

    final String name;
    private final HttpUrl base;
    private final long timeoutS, spacingMs, downMs;
    private final int downAfter, perMinute;
    /** Replaced by tests only. */
    volatile Transport transport = this::send;
    private volatile OkHttpClient http;

    private long coolUntil, nextRequestAt, downUntil;
    private int failures;
    private final ArrayDeque<Long> sent = new ArrayDeque<>();
    private volatile boolean working = true;

    private ArchiveSource(String name, String base, long timeoutS, long spacingMs, int downAfter, long downMs,
                          int perMinute) {
        this.name = name;
        this.base = HttpUrl.parse(base);
        this.timeoutS = timeoutS;
        this.spacingMs = spacingMs;
        this.downAfter = downAfter;
        this.downMs = downMs;
        this.perMinute = perMinute;
    }

    /** The user allowed this source. */
    abstract boolean enabled();

    abstract HttpUrl ids(Archive.Kind kind, List<String> ids);

    /** A user's or a community's activity on one side of {@code boundary} (epoch seconds, 0 for the first page). */
    abstract HttpUrl page(Archive.Kind kind, String author, String subreddit, long boundary, boolean ascending, int limit);

    /** A post's comments, oldest first, after and before the given times (0 for open ends). */
    abstract HttpUrl thread(String post, long after, long before, int limit);

    /** A community's own record by name, or by id when {@code id} is given. Null when the source keeps none. */
    HttpUrl community(String name, String id) { return null; }

    /** The smaller page or thread size a source under load still answers, or 0. */
    int fallbackSize(boolean thread) { return 0; }

    /** The rows of a reply, or null when it is not an answer. */
    JSONArray rows(JSONObject reply) throws JSONException { return reply.optJSONArray("data"); }

    HttpUrl.Builder at(String path) { return base.newBuilder().addPathSegments(path); }

    static final ArchiveSource ARCTIC = new ArchiveSource("Arctic Shift", "https://arctic-shift.photon-reddit.com/api/",
            12, 350, 2, 30_000L, Integer.MAX_VALUE) {
        @Override boolean enabled() { return ExtraFeatures.archive(); }

        @Override HttpUrl ids(Archive.Kind kind, List<String> ids) {
            return at(kind.path + "/ids").addQueryParameter("ids", String.join(",", ids))
                    .addQueryParameter("md2html", "false").build();
        }

        @Override HttpUrl page(Archive.Kind kind, String author, String subreddit, long boundary, boolean ascending,
                               int limit) {
            HttpUrl.Builder url = at(kind.path + "/search").addQueryParameter("sort", ascending ? "asc" : "desc")
                    .addQueryParameter("limit", String.valueOf(limit));
            if (author != null) url.addQueryParameter("author", author.toLowerCase(Locale.ROOT));
            if (subreddit != null) url.addQueryParameter("subreddit", subreddit);
            if (boundary > 0) url.addQueryParameter(ascending ? "after" : "before", String.valueOf(boundary));
            return url.build();
        }

        @Override HttpUrl thread(String post, long after, long before, int limit) {
            HttpUrl.Builder url = at("comments/search").addQueryParameter("link_id", post)
                    .addQueryParameter("sort", "asc").addQueryParameter("limit", String.valueOf(limit))
                    .addQueryParameter("md2html", "false");
            if (after > 0) url.addQueryParameter("after", String.valueOf(after));
            if (before > 0) url.addQueryParameter("before", String.valueOf(before));
            return url.build();
        }

        @Override HttpUrl community(String name, String id) {
            return id != null ? at("subreddits/ids").addQueryParameter("ids", id).build()
                    : at("subreddits/search").addQueryParameter("subreddit", name).build();
        }

        @Override int fallbackSize(boolean thread) { return thread ? Archive.PAGE : 10; }
    };

    /**
     * The second archive, asked only when the first cannot help. It is often slow, so it gets little time and a long
     * pause after one failure, and it asks callers to stay under about 15 requests a minute.
     */
    static final ArchiveSource PULLPUSH = new ArchiveSource("PullPush", "https://api.pullpush.io/reddit/search/",
            4, 500, 1, 60_000L, 14) {
        @Override boolean enabled() { return ExtraFeatures.archive() && ExtraFeatures.read(ExtraFeatures.PULLPUSH); }

        private HttpUrl.Builder search(Archive.Kind kind, boolean ascending, int limit) {
            return at((kind == Archive.Kind.POST ? "submission" : "comment") + "/")
                    .addQueryParameter("sort", ascending ? "asc" : "desc")
                    .addQueryParameter("sort_type", "created_utc")
                    .addQueryParameter("size", String.valueOf(limit));
        }

        @Override HttpUrl ids(Archive.Kind kind, List<String> ids) {
            return search(kind, false, ids.size()).addQueryParameter("ids", String.join(",", ids)).build();
        }

        @Override HttpUrl page(Archive.Kind kind, String author, String subreddit, long boundary, boolean ascending,
                               int limit) {
            HttpUrl.Builder url = search(kind, ascending, limit);
            if (author != null) url.addQueryParameter("author", author);
            if (subreddit != null) url.addQueryParameter("subreddit", subreddit);
            if (boundary > 0) url.addQueryParameter(ascending ? "after" : "before", String.valueOf(boundary));
            return url.build();
        }

        @Override HttpUrl thread(String post, long after, long before, int limit) {
            HttpUrl.Builder url = search(Archive.Kind.COMMENT, true, limit).addQueryParameter("link_id", post);
            if (after > 0) url.addQueryParameter("after", String.valueOf(after));
            if (before > 0) url.addQueryParameter("before", String.valueOf(before));
            return url.build();
        }

        @Override JSONArray rows(JSONObject reply) throws JSONException {
            JSONArray data = reply.optJSONArray("data");
            if (data == null || !reply.isNull("error") && !reply.optString("error").isEmpty()) return null;
            JSONArray rows = new JSONArray();
            for (int i = 0; i < data.length(); i++) {
                JSONObject row = normalized(data.optJSONObject(i));
                // An unusable row keeps its place, so a full page still counts as one.
                rows.put(row == null ? JSONObject.NULL : row);
            }
            return rows;
        }
    };

    /** Older dumps hold times as decimals or text, and ids without the prefix of what they name. */
    static JSONObject normalized(JSONObject row) throws JSONException {
        if (row == null || Archive.bare(row.optString("id", null), "") == null) return null;
        double created = row.optDouble("created_utc");
        if (!(created > 0)) return null;
        row.put("created_utc", (long) created);
        prefix(row, "link_id", "t3_");
        prefix(row, "subreddit_id", "t5_");
        Object parent = row.opt("parent_id");
        if (parent != null && !row.isNull("parent_id")) {
            String id = parent.toString();
            // Some rows name a parent comment by its number.
            if (parent instanceof Number) id = Long.toString(((Number) parent).longValue(), 36);
            row.put("parent_id", id.matches("t[13]_.*") ? id
                    : (id.equals(row.optString("link_id").replaceFirst("^t3_", "")) ? "t3_" : "t1_") + id);
        }
        return row;
    }

    private static void prefix(JSONObject row, String field, String prefix) throws JSONException {
        String id = row.isNull(field) ? "" : row.optString(field);
        if (!id.isEmpty() && !id.startsWith(prefix)) row.put(field, prefix + id);
    }

    // ---- Asking ----------------------------------------------------------------------------------------------------

    /** Counts an unanswered request or a server error, and pauses requests after a few in a row. */
    synchronized void answered(boolean ok, long now) {
        if (ok) {
            failures = 0;
            downUntil = 0;
        } else if (++failures >= downAfter) {
            downUntil = now + downMs;
        }
    }

    synchronized boolean down(long now) { return now < downUntil; }

    synchronized boolean coolingDown(long now) { return now < coolUntil; }

    /** Whether its last answer was a usable one. A source nobody asked yet counts as working. */
    boolean working() { return working; }

    /** Lets one request through a pause, for a retry the user asked for. A rate limit still holds. */
    synchronized void probe() {
        if (downUntil > 0) failures = downAfter - 1;
        downUntil = 0;
    }

    /** As new, for tests. */
    synchronized void reset() {
        coolUntil = nextRequestAt = downUntil = 0;
        failures = 0;
        sent.clear();
        working = true;
    }

    /** How long to wait before the next request, or -1 when none may be sent now. */
    synchronized long turn(long now) {
        if (now < coolUntil || now < downUntil) return -1;
        while (!sent.isEmpty() && now - sent.peek() >= 60_000L) sent.poll();
        if (sent.size() >= perMinute) return -1;
        sent.add(now);
        long wait = nextRequestAt - now;
        nextRequestAt = Math.max(now, nextRequestAt) + spacingMs;
        return Math.max(0, Math.min(wait, 1500L));
    }

    /** Asks once. Null when the source cannot answer now, with the HTTP status in {@code status[0]} if there was one. */
    JSONArray ask(HttpUrl url, int[] status) {
        long wait = turn(System.currentTimeMillis());
        if (wait < 0) {
            working = false;
            return null;
        }
        JSONArray rows = null;
        try {
            if (wait > 0) Thread.sleep(wait);
            if (!enabled()) return null;
            Reply reply = transport.get(url);
            long now = System.currentTimeMillis();
            status[0] = reply.status;
            answered(reply.status < 500, now);
            long until = Archive.cooldown(now, reply.status, reply.remaining, reply.reset);
            if (until > 0) synchronized (this) { coolUntil = Math.max(coolUntil, until); }
            if (reply.body == null) Log.w(LOG_TAG, name + " HTTP " + reply.status);
            else rows = rows(new JSONObject(reply.body));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception failed) {
            if (Thread.currentThread().isInterrupted()) return null;
            if (failed instanceof IOException) answered(false, System.currentTimeMillis());
            Log.w(LOG_TAG, name + " request failed (" + failed.getClass().getSimpleName() + ")");
        }
        working = rows != null;
        return rows;
    }

    private Reply send(HttpUrl url) throws IOException {
        Request request = new Request.Builder().url(url)
                .header("User-Agent", "Tweakbox (Android)")
                .header("Accept", "application/json")
                .build();
        try (Response response = client().newCall(request).execute()) {
            String reset = response.header("Retry-After");
            if (reset == null || reset.trim().isEmpty()) reset = response.header("X-RateLimit-Reset");
            ResponseBody body = response.body();
            return new Reply(response.code(), !response.isSuccessful() || body == null ? null
                    : TweakboxNetwork.readBoundedUtf8(body, MAX_BYTES), response.header("X-RateLimit-Remaining"), reset);
        }
    }

    private synchronized OkHttpClient client() {
        if (http == null) http = SignedOutToken.plainClient(timeoutS);
        return http;
    }
}
