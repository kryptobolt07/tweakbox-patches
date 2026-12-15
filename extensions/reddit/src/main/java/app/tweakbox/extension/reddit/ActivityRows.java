package app.tweakbox.extension.reddit;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Converts public activity to the app's existing SubmittedComments or SDUI feed edge types. */
final class ActivityRows {
    private ActivityRows() {}

    static boolean eligible(JSONObject record, String name, boolean community, String accountId) {
        if (record == null || !name.equalsIgnoreCase(record.optString(community ? "subreddit" : "author"))
                || record.optBoolean("over_18") || record.optBoolean("over18") || record.optBoolean("quarantine")
                || record.optBoolean("spoiler") || !ThreadRecovery.allowed(record)) return false;
        String type = record.optString("subreddit_type", "public");
        if (!"public".equalsIgnoreCase(type) && !"restricted".equalsIgnoreCase(type)
                && !"user".equalsIgnoreCase(type)) return false;
        if (!community && accountId != null && !record.isNull("author_fullname")
                && !accountId.equalsIgnoreCase(record.optString("author_fullname"))) return false;
        final long time = record.optLong("created_utc");
        return time > 0 && time <= Instant.now().getEpochSecond() + 86400;
    }

    static boolean banner(JSONObject node) {
        if (node == null) return false;
        String type = node.optString("__typename");
        return "ProfileVisibilityBannerUnit".equals(type) || ("ProfilesNoContentBannerUnit".equals(type)
                && "POST_VISITOR_FILTERED".equals(node.optString("profileNoContentType")));
    }

    static JSONObject post(JSONObject row, String label) throws JSONException {
        String id = Archive.bare(row.optString("id", null), "t3_");
        String title = row.optString("title", "").trim();
        if (id == null || row.isNull("title") || !ThreadRecovery.usable(title)) return null;
        String key = "t3_" + id;
        String context = label + " · r/" + row.optString("subreddit") + " · u/" + row.optString("author")
                + " · " + Instant.ofEpochSecond(row.getLong("created_utc")).toString().substring(0, 10);
        String body = row.optString("selftext", "").trim();
        if (!row.isNull("selftext") && ThreadRecovery.usable(body)) context += "\n" + body;
        JSONArray cells = new JSONArray()
                .put(new JSONObject().put("__typename", "TitleCell").put("id", key + "-title")
                        .put("title", title).put("isVisited", false))
                .put(new JSONObject().put("__typename", "PreviewTextCell").put("id", key + "-preview")
                        .put("text", context).put("isRead", false));
        return new JSONObject().put("__typename", "CellGroup").put("id", key).put("groupId", key)
                .put("cells", cells).put("crosspostCells", new JSONArray()).put("behaviors", new JSONArray());
    }

    static JSONObject connection(String op, JSONObject data) {
        JSONObject parent = data.optJSONObject(ActivityRecovery.parent(op));
        return parent == null ? null : parent.optJSONObject(ActivityRecovery.field(op));
    }

    static JSONObject page(String op, String id, JSONObject connection) throws JSONException {
        JSONObject parent = new JSONObject().put(ActivityRecovery.field(op), connection);
        if (ProfileRecovery.COMMENTS.equals(op)) parent.put("__typename", "Redditor").put("id", id);
        if (ActivityRecovery.POSTS.equals(op)) parent.put("__typename", "SDProfileFeed");
        return new JSONObject().put(ActivityRecovery.parent(op), parent);
    }

    /** Preserve Reddit's rows and cursor on a partially filtered first page. */
    static boolean append(JSONObject connection, List<JSONObject> rows, boolean comments, String label,
                          String cursor) throws JSONException {
        JSONArray edges = new JSONArray();
        Set<String> seen = new HashSet<>();
        JSONArray original = connection.optJSONArray("edges");
        for (int i = 0; original != null && i < original.length(); i++) {
            JSONObject edge = original.getJSONObject(i);
            JSONObject node = edge.optJSONObject("node");
            if (banner(node)) continue;
            edges.put(edge);
            if (node == null) continue;
            seen.add(node.optString("id"));
            seen.add(node.optString("groupId"));
            JSONObject post = node.optJSONObject("post");
            if (post != null) seen.add(post.optString("id"));
        }
        final int kept = edges.length();
        for (JSONObject row : rows) {
            JSONObject node = comments ? ProfileRecovery.node(row, label) : post(row, label);
            if (node == null || !seen.add(node.getString("id"))) continue;
            JSONObject edge = new JSONObject().put("node", node);
            if (!comments) edge.put("__typename", "FeedElementEdge");
            edges.put(edge);
        }
        if (edges.length() == kept) return false;
        connection.put("edges", edges);
        if (kept == 0) connection.put("pageInfo", pageInfo(cursor));
        if (!comments) connection.put("dist", edges.length());
        return true;
    }

    static JSONObject pageInfo(String cursor) throws JSONException {
        return new JSONObject().put("__typename", "PageInfo").put("hasNextPage", cursor != null)
                .put("endCursor", cursor == null ? JSONObject.NULL : cursor);
    }
}
