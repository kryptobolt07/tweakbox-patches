package app.tweakbox.extension.reddit;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.Instant;

/** Only replace an explicit unavailable union after finding activity for that exact name. */
final class ActivityHeaders {
    private ActivityHeaders() {}

    static boolean missingAccount(JSONObject node) {
        if (node == null || !node.optString("id").matches("t2_[a-z0-9]{1,13}")) return false;
        final String type = node.optString("__typename");
        return "DeletedRedditor".equals(type) || "UnavailableRedditor".equals(type);
    }

    static boolean closed(JSONObject node) {
        if (node == null || !"UnavailableSubreddit".equals(node.optString("__typename"))
                || !node.optString("id").matches("t5_[a-z0-9]{1,13}")) return false;
        String reason = node.optString("forbiddenReason");
        return "BANNED".equals(reason) || "PRIVATE".equals(reason);
    }

    static JSONObject account(String name, String id, String label, long earliest, int posts, int comments)
            throws JSONException {
        // Profile is required by Reddit's profile mapper. Keep the original account id, never borrow a subreddit id.
        JSONObject profile = new JSONObject().put("__typename", "Profile").put("id", id)
                .put("title", label).put("publicDescriptionText", label).put("isSubscribed", false)
                .put("createdAt", Instant.ofEpochSecond(earliest).toString()).put("subscribersCount", 0)
                .put("isNsfw", false).put("allowedPostCapabilities", new JSONArray())
                .put("postFlairTemplates", new JSONArray()).put("socialLinks", new JSONArray());
        return new JSONObject().put("__typename", "Redditor").put("id", id).put("name", name)
                .put("prefixedName", "u/" + name).put("sublineText", label).put("profileInfo", profile)
                .put("isEmployee", false).put("isAcceptingChats", false).put("isAcceptingFollowers", false)
                .put("isBlocked", false).put("isGilded", false).put("isProfileContentFiltered", false)
                .put("contributionStats", new JSONObject().put("postCount", posts).put("commentCount", comments))
                .put("profileExemptedExperiments", new JSONArray()).put("accountType", "USER");
    }

    static JSONObject community(String name, String id, String label, long earliest) throws JSONException {
        JSONObject node = new JSONObject().put("__typename", "Subreddit").put("id", id)
                .put("name", name).put("prefixedName", "r/" + name).put("path", "/r/" + name + "/")
                .put("title", label).put("publicDescriptionText", label).put("type", "ARCHIVED")
                .put("createdAt", Instant.ofEpochSecond(earliest).toString()).put("subscribersCount", 0)
                .put("isPostingRestricted", true).put("allowedPostTypes", new JSONArray())
                .put("originalContentCategories", new JSONArray()).put("allowedMediaInComments", new JSONArray());
        for (String field : new String[]{"isNsfw", "isQuarantined", "isSpoilerAvailable", "isUserBanned",
                "isContributor", "isSubscribed", "isFavorite", "isMediaInCommentsSettingShown", "isMuted",
                "isChannelsEnabled", "isCrosspostingAllowed"}) node.put(field, false);
        return node;
    }
}
