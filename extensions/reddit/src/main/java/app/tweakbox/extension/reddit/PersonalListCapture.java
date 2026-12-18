package app.tweakbox.extension.reddit;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import okhttp3.Response;

/** Observe only Reddit's signed-in replies. Never issue another request or store a request/header. */
final class PersonalListCapture {
    private PersonalListCapture() {}

    static boolean enabled(String op) {
        if ("SavedPostsFeedSdui".equals(op) || "SavedComments".equals(op)) return ExtraFeatures.read(PersonalLists.SAVED);
        return ("AdaptivePDP".equals(op) || "PostsByIds".equals(op) || "AdaptivePDPFull".equals(op)
                || "AdaptivePDPTruncated".equals(op)) && (ExtraFeatures.read(PersonalLists.HISTORY)
                || ExtraFeatures.read(PersonalLists.ARCHIVED) && ExtraFeatures.read(PersonalLists.AUTO_SAVE)
                && ExtraFeatures.read(PersonalLists.SAVED));
    }

    static void observe(String owner, String op, JSONObject vars, Response response) {
        if (owner == null || vars == null || !owner.equals(PersonalLists.owner())) return;
        try {
            JSONObject reply = RecoveryInterceptor.readJson(response);
            JSONObject data = reply == null ? null : reply.optJSONObject("data");
            if (data == null || reply.has("errors")) return;
            if ("PostsByIds".equals(op)) {
                JSONArray posts = data.optJSONArray("postsInfoByIds");
                for (int i = 0; posts != null && i < posts.length(); i++) {
                    JSONObject node = posts.optJSONObject(i);
                    if (node == null || node.optBoolean("tweakboxArchive")) continue;
                    ListRecord row = ListRecord.history(node);
                    if (row != null) PersonalLists.detail(owner, row.id, row);
                }
            } else if (op.startsWith("AdaptivePDP")) {
                JSONObject post = data.optJSONObject("postInfoById");
                String id = vars.optString("postId", "");
                if (post != null && id.equals(post.optString("id")) && vars.isNull("after")
                        && !post.isNull("title") && id.matches("t3_[a-z0-9]{1,13}")) {
                    if (post.optBoolean("tweakboxArchive")) {
                        if (!ExtraFeatures.read(PersonalLists.ARCHIVED)) return;
                        JSONObject raw = Archive.session().cachedPost(id);
                        if (raw == null || !ThreadRecovery.allowed(raw) || !NsfwPolicy.visible(raw)) return;
                        ListRecord row = ListRecord.archived(raw);
                        if (row == null || !id.equals(row.id) || row.adult && !NsfwPolicy.allowed()) return;
                        List<ListRecord> rows = java.util.Collections.singletonList(row);
                        if (ExtraFeatures.read(PersonalLists.HISTORY)) PersonalLists.store(owner, PersonalLists.HISTORY, rows, false);
                        if (ExtraFeatures.read(PersonalLists.AUTO_SAVE) && ExtraFeatures.read(PersonalLists.SAVED))
                            PersonalLists.store(owner, PersonalLists.SAVED, rows, false);
                    } else PersonalLists.detail(owner, id, null);
                }
            } else {
                boolean comments = "SavedComments".equals(op);
                JSONObject parent = data.optJSONObject(comments ? "identity" : "savedV3");
                JSONObject connection = parent == null ? null : parent.optJSONObject(comments ? "savedComments" : "elements");
                JSONArray edges = connection == null ? null : connection.optJSONArray("edges");
                List<ListRecord> rows = new ArrayList<>();
                for (int i = 0; edges != null && i < edges.length(); i++) {
                    JSONObject edge = edges.optJSONObject(i);
                    ListRecord row = edge == null ? null : ListRecord.saved(edge.optJSONObject("node"), comments);
                    if (row != null) rows.add(row);
                }
                PersonalLists.store(owner, PersonalLists.SAVED, rows, !vars.optString("after", "").isEmpty());
            }
        } catch (java.io.IOException | RuntimeException failure) {
            Log.w("Tweakbox", "List projection unavailable");
        }
    }
}
