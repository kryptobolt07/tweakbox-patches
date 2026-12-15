package app.tweakbox.extension.reddit;

import android.content.Context;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.json.JSONArray;
import org.json.JSONObject;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** The app's persisted SearchPosts and SearchComments operations, scoped to one exact author. */
final class ProfileSearch {
    private static final int MAX_BYTES = 4 * 1024 * 1024;
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final class Client {
        static final OkHttpClient HTTP = SignedOutToken.plainClient(4);
    }

    final List<JSONObject> records = new ArrayList<>();
    String next;

    private static String postQuery() { throw new IllegalStateException(); }
    private static String commentQuery() { throw new IllegalStateException(); }

    static ProfileSearch read(String name, boolean comments, String after) {
        final Context context = SignedOutSession.appContext();
        if (context == null) return null;
        try {
            final String token = SignedOutToken.get(context, false);
            if (token == null || !ExtraFeatures.read(ExtraFeatures.RECOVER_PROFILES)) return null;
            final String operation = comments ? "SearchComments" : "SearchPosts";
            final String id = comments ? commentQuery() : postQuery();
            JSONObject variables = new JSONObject().put("query", "author:" + name).put("productSurface", "android")
                    .put("pageSize", 25).put("sort", "NEW").put("afterCursor", after);
            JSONObject persisted = new JSONObject().put("version", 1).put("sha256Hash", id);
            JSONObject body = new JSONObject().put("operationName", operation).put("variables", variables)
                    .put("extensions", new JSONObject().put("persistedQuery", persisted));
            Request request = new Request.Builder().url("https://gql-fed.reddit.com/")
                    .header("X-Apollo-Operation-Name", operation).header("X-Apollo-Operation-Id", id)
                    .header("Authorization", "Bearer " + token).header("User-Agent", SignedOutToken.buildUserAgent(context))
                    .post(RequestBody.create(body.toString(), JSON)).build();
            try (Response response = Client.HTTP.newCall(request).execute()) {
                if (!response.isSuccessful() || response.body() == null || response.body().source().request(MAX_BYTES + 1L)) {
                    return null;
                }
                return decode(new JSONObject(response.body().string()), name, comments);
            }
        } catch (Exception unavailable) {
            android.util.Log.w("TweakboxRecover", "Public activity search unavailable");
            return null;
        }
    }

    static ProfileSearch decode(JSONObject reply, String name, boolean comments) throws Exception {
        if (reply.has("errors")) return null;
        JSONObject page = reply.getJSONObject("data").getJSONObject("search").getJSONObject("general")
                .getJSONObject(comments ? "comments" : "posts");
        ProfileSearch result = new ProfileSearch();
        JSONArray edges = page.getJSONArray("edges");
        for (int i = 0; i < edges.length(); i++) {
            JSONObject edge = edges.optJSONObject(i);
            JSONObject item = edge == null ? null : edge.optJSONObject("node");
            if (item == null || !ThreadRecovery.allowed(item)) continue;
            JSONObject author = item.optJSONObject("authorInfo");
            JSONObject post = comments ? item.optJSONObject("postInfo") : item;
            if (author == null || !name.equalsIgnoreCase(author.optString("name")) || post == null
                    || !"SubredditPost".equals(post.optString("__typename")) || post.optBoolean("isNsfw")
                    || post.optBoolean("isSpoiler") || !ThreadRecovery.allowed(post)) continue;
            JSONObject sub = post.optJSONObject("subreddit");
            if (sub == null || sub.optBoolean("isNsfw") || sub.optBoolean("isQuarantined") || !"Subreddit".equals(sub.optString("__typename"))) continue;
            JSONObject content = item.optJSONObject("content");
            String community = sub.optString("name", sub.optString("prefixedName", "").replaceFirst("^r/", ""));
            long created;
            try {
                created = Instant.parse(item.optString("createdAt")).getEpochSecond();
            } catch (java.time.DateTimeException invalid) {
                continue;
            }
            JSONObject row = new JSONObject().put("author", name).put("author_fullname", author.opt("id"))
                    .put("id", item.opt("id")).put("created_utc", created).put("subreddit", community)
                    .put("score", item.opt("score")).put("link_id", post.opt("id"))
                    .put(comments ? "link_title" : "title", post.opt(comments ? "title" : "postTitle"));
            if (content != null) row.put(comments ? "body" : "selftext", content.opt("markdown"));
            result.records.add(row);
        }
        JSONObject info = page.optJSONObject("pageInfo");
        if (info != null && info.optBoolean("hasNextPage")) result.next = info.optString("endCursor", null);
        return result;
    }
}
