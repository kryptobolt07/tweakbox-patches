package app.tweakbox.extension.reddit;

import okhttp3.HttpUrl;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Answers for the two archives instead of the network, with every address they were asked. */
final class ArchiveSources {
    interface Answer { ArchiveSource.Reply to(HttpUrl url) throws Exception; }

    final List<HttpUrl> arctic = new ArrayList<>(), pullpush = new ArrayList<>();
    private final ArchiveSource.Transport[] real = {ArchiveSource.ARCTIC.transport, ArchiveSource.PULLPUSH.transport};

    ArchiveSources(boolean second) {
        InstalledPatches.setForTest("recovery", true);
        ExtraFeatures.set(null, ExtraFeatures.ARCHIVE, true);
        ExtraFeatures.set(null, ExtraFeatures.PULLPUSH, second);
        Archive.clear();
        settle();
        arctic(url -> down());
        pullpush(url -> silent());
    }

    void arctic(Answer answer) { ArchiveSource.ARCTIC.transport = url -> reply(arctic, answer, url); }
    void pullpush(Answer answer) { ArchiveSource.PULLPUSH.transport = url -> reply(pullpush, answer, url); }

    private static ArchiveSource.Reply reply(List<HttpUrl> asked, Answer answer, HttpUrl url) throws IOException {
        asked.add(url);
        try {
            return answer.to(url);
        } catch (IOException failed) {
            throw failed;
        } catch (Exception wrong) {
            throw new AssertionError(wrong);
        }
    }

    /** Ends every pause, as time would. */
    void settle() {
        ArchiveSource.ARCTIC.reset();
        ArchiveSource.PULLPUSH.reset();
    }

    void close() {
        ArchiveSource.ARCTIC.transport = real[0];
        ArchiveSource.PULLPUSH.transport = real[1];
        settle();
        ExtraFeatures.set(null, ExtraFeatures.PULLPUSH, false);
        ExtraFeatures.set(null, ExtraFeatures.ARCHIVE, false);
        InstalledPatches.setForTest("recovery", null);
        Archive.clear();
    }

    static ArchiveSource.Reply down() {
        return new ArchiveSource.Reply(500, null, null, null);
    }

    static ArchiveSource.Reply silent() throws IOException { throw new java.net.SocketTimeoutException("timeout"); }

    static ArchiveSource.Reply ok(JSONObject... rows) throws Exception {
        JSONArray data = new JSONArray();
        for (JSONObject row : rows) data.put(row);
        return body(new JSONObject().put("data", data).toString());
    }

    static ArchiveSource.Reply body(String body) { return new ArchiveSource.Reply(200, body, null, null); }

    static JSONObject row(String id, long time) throws Exception {
        return new JSONObject().put("id", id).put("created_utc", time).put("author", "alex").put("subreddit", "news")
                .put("title", "Title " + id).put("body", "Text " + id).put("link_id", "t3_post");
    }

    /** Serves {@code rows} the way both archives do: sorted by time, on one side of an exclusive boundary, limited. */
    static Answer serving(List<JSONObject> rows) {
        return url -> {
            boolean ascending = "asc".equals(url.queryParameter("sort"));
            String size = url.queryParameter("size") != null ? url.queryParameter("size") : url.queryParameter("limit");
            long before = number(url, "before", Long.MAX_VALUE), after = number(url, "after", 0);
            List<JSONObject> page = new ArrayList<>();
            for (JSONObject row : rows) {
                long time = row.getLong("created_utc");
                if (time < before && time > after) page.add(new JSONObject(row.toString()));
            }
            page.sort((a, b) -> (ascending ? 1 : -1) * Long.compare(a.optLong("created_utc"), b.optLong("created_utc")));
            return ok(page.subList(0, Math.min(page.size(), Integer.parseInt(size))).toArray(new JSONObject[0]));
        };
    }

    private static long number(HttpUrl url, String name, long fallback) {
        return url.queryParameter(name) == null ? fallback : Long.parseLong(url.queryParameter(name));
    }
}
