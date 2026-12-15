package app.tweakbox.extension.reddit;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.Instant;
import java.util.List;

/**
 * Fills a profile's Comments tab from the archive when Reddit returns it empty, as it does for a profile that hides its
 * comments (ADR 0019). Reddit draws the archived comments with its own comment cards. Later pages use a cursor of ours:
 * the next page is filled locally without resending the first page to Reddit.
 */
final class ProfileRecovery {
    static final String COMMENTS = "SubmittedComments";
    /** Prefix of our own paging cursor. Reddit never sees it. */
    static final String CURSOR = "tbx-archive:";

    private ProfileRecovery() {}

    /** The username the request asks for, or null. */
    static String username(JSONObject variables) {
        if (variables == null) return null;
        for (String key : new String[]{"username", "userName", "name"}) {
            String value = variables.optString(key, "");
            if (variables.isNull(key)) continue;
            if (value.startsWith("u/")) value = value.substring(2);
            if (value.matches("[A-Za-z0-9_-]{2,30}")) return value;
        }
        return null;
    }

    /** The archive cursor in the request, as the {@code before} time, or 0 for none. */
    static long archiveBefore(JSONObject variables) {
        String after = variables == null ? null : variables.optString("after", null);
        if (after == null || !after.startsWith(CURSOR)) return 0;
        try {
            return Long.parseLong(after.substring(after.lastIndexOf(':') + 1));
        } catch (NumberFormatException broken) {
            return 0;
        }
    }

    /** The comment connection of a Redditor reply with no comments in it, or null when Reddit sent comments. */
    static JSONObject emptyConnection(JSONObject reply) {
        JSONObject data = reply == null ? null : reply.optJSONObject("data");
        JSONObject redditor = data == null ? null : data.optJSONObject("redditorInfoByName");
        if (redditor == null || !"Redditor".equals(redditor.optString("__typename"))) return null;
        JSONObject comments = redditor.optJSONObject("comments");
        if (comments == null) return null;
        JSONArray edges = comments.optJSONArray("edges");
        JSONObject page = comments.optJSONObject("pageInfo");
        if (page != null && page.optBoolean("hasNextPage")) return null;
        return edges != null && edges.length() == 0 ? comments : null;
    }

    /** Writes archived comments into the connection. Returns how many were added. */
    static int fill(JSONObject connection, List<JSONObject> records, String marker) throws JSONException {
        return fill(connection, records, marker, null, 0);
    }

    static void bindCursor(JSONObject connection, String id) throws JSONException {
        JSONObject page = connection.getJSONObject("pageInfo");
        if (page.optBoolean("hasNextPage")) {
            page.put("endCursor", CURSOR + id + ":" + page.getString("endCursor").substring(CURSOR.length()));
        }
    }

    static int fill(JSONObject connection, List<JSONObject> records, String marker, String user, long before)
            throws JSONException {
        JSONArray edges = new JSONArray();
        long last = 0;
        for (JSONObject record : records) {
            if (user != null && !user.equalsIgnoreCase(record.optString("author"))) continue;
            if (before > 0 && record.optLong("created_utc") >= before) continue;
            JSONObject node = node(record, marker);
            if (node == null) continue;
            edges.put(new JSONObject().put("node", node));
            last = record.optLong("created_utc", last);
        }
        connection.put("edges", edges);
        JSONObject page = connection.optJSONObject("pageInfo");
        if (page == null) connection.put("pageInfo", page = new JSONObject());
        boolean more = records.size() >= Archive.PAGE && last > 0;
        page.put("__typename", "PageInfo");
        page.put("hasNextPage", more);
        page.put("endCursor", more ? CURSOR + last : JSONObject.NULL);
        return edges.length();
    }

    static JSONObject node(JSONObject record, String marker) throws JSONException {
        String id = Archive.bare(record.optString("id", null), "t1_");
        String post = Archive.bare(record.optString("link_id", null), "t3_");
        long created = record.optLong("created_utc", 0);
        String body = record.optString("body", "").trim();
        String community = record.optString("subreddit", "");
        if (!ThreadRecovery.allowed(record) || record.isNull("body") || record.isNull("subreddit")
                || !ThreadRecovery.usable(body)) return null;
        if (id == null || post == null || created <= 0 || body.isEmpty() || community.isEmpty()) return null;
        String preview = marker == null || marker.isEmpty() ? body : marker + " · " + body;
        JSONObject content = new JSONObject().put("preview", preview).put("richtextMedia", new JSONArray());
        JSONObject subreddit = new JSONObject().put("prefixedName", "r/" + community);
        JSONObject postInfo = new JSONObject()
                .put("__typename", "SubredditPost")
                .put("id", "t3_" + post)
                .put("title", record.has("link_title") ? record.optString("link_title") : JSONObject.NULL)
                .put("subreddit", subreddit);
        return new JSONObject()
                .put("__typename", "Comment")
                .put("id", "t1_" + id)
                .put("createdAt", Instant.ofEpochSecond(created).toString())
                .put("score", record.optInt("score", 1))
                .put("content", content)
                .put("voteState", "NONE")
                .put("postInfo", postInfo);
    }
}
