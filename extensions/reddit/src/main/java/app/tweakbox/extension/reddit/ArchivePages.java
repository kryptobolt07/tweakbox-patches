package app.tweakbox.extension.reddit;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Opens posts Reddit no longer serves (banned or private communities, deleted posts) on Reddit's own post page:
 * fills the post lookups, the page header and the comment list that Reddit leaves empty, from the archive
 * (ADR 0019). Live posts pass unchanged.
 */
final class ArchivePages {
    private ArchivePages() {}

    static final String POSTS = "PostsByIds", HOME_POSTS = "HomeFeedPostsByIds";
    static final String PAGE = "AdaptivePDP", COMMENTS = "PostComments";
    static final Set<String> OPERATIONS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            POSTS, HOME_POSTS, PAGE, COMMENTS)));
    /** How deep a recovered comment list goes, as Reddit's own first page. */
    private static final int MAX_DEPTH = 8;
    private static final int THREAD_PAGES = 3;

    static boolean enabled() {
        return ExtraFeatures.archive() && (ExtraFeatures.read(ExtraFeatures.COMMUNITIES)
                || ExtraFeatures.read(ExtraFeatures.RECOVER_THREADS));
    }

    /** Fills what Reddit left empty in {@code data}. True when anything changed. Blocks: never on the main thread. */
    static boolean apply(Archive archive, String op, JSONObject variables, JSONObject data, AuthorIcons icons)
            throws Exception {
        if (variables == null || data == null || !archive.active()) return false;
        switch (op) {
            case POSTS:
            case HOME_POSTS:
                return posts(archive, variables, data, icons);
            case PAGE:
                return page(archive, variables, data);
            case COMMENTS:
                return comments(archive, variables, data, icons);
            default:
                return false;
        }
    }

    /** The archive's record of a post if it may be shown, else null. */
    private static JSONObject record(Archive archive, String fullname) {
        Map<String, JSONObject> found = archive.byIds(Archive.Kind.POST, Collections.singletonList(fullname));
        JSONObject record = found.get(fullname);
        return record != null && ThreadRecovery.allowed(record) ? record : null;
    }

    static ArchiveModel.Where where(Archive archive, JSONObject record) {
        JSONObject meta = archive.knownCommunity(record.optString("subreddit"));
        String icon = null, color = null;
        if (meta != null) {
            icon = ActivityCards.sanitizeRedditUrl(meta.optString("community_icon", ""));
            if (icon.isEmpty()) icon = ActivityCards.sanitizeRedditUrl(meta.optString("icon_img", ""));
            if (icon.isEmpty()) icon = null;
            color = ActivityCards.validHex(meta.optString("primary_color", ""));
            if (color == null) color = ActivityCards.validHex(meta.optString("key_color", ""));
        }
        return ArchiveModel.Where.of(record, icon, color);
    }

    private static boolean posts(Archive archive, JSONObject variables, JSONObject data, AuthorIcons icons)
            throws Exception {
        JSONArray ids = variables.optJSONArray("ids");
        JSONArray posts = data.optJSONArray("postsInfoByIds");
        if (ids == null || posts == null || ids.length() != posts.length()) return false;
        List<String> missing = new ArrayList<>();
        for (int i = 0; i < ids.length(); i++) {
            String id = ids.optString(i);
            if (posts.isNull(i) && id.matches("t3_[a-z0-9]{1,13}")) missing.add(id);
        }
        if (missing.isEmpty()) return false;
        Map<String, JSONObject> found = archive.byIds(Archive.Kind.POST, missing);
        if (found.isEmpty() || !archive.active()) return false;
        Set<String> authors = new LinkedHashSet<>();
        for (JSONObject record : found.values()) authors.add(record.optString("author"));
        icons.prefetch(authors);
        boolean changed = false;
        for (int i = 0; i < ids.length(); i++) {
            if (!posts.isNull(i)) continue;
            JSONObject record = found.get(ids.optString(i));
            if (record == null || !ThreadRecovery.allowed(record)) continue;
            JSONObject post = ArchiveModel.post(record, where(archive, record), icons);
            if (post == null) continue;
            posts.put(i, post);
            ActivityBadges.mark(post.getString("id"), ActivityBadges.Kind.ARCHIVE);
            changed = true;
        }
        return changed;
    }

    private static boolean page(Archive archive, JSONObject variables, JSONObject data) throws JSONException {
        String fullname = variables.optString("postId");
        if (!data.isNull("postInfoById") || !fullname.matches("t3_[a-z0-9]{1,13}")) return false;
        JSONObject record = record(archive, fullname);
        JSONObject page = record == null ? null : ArchiveModel.pagePost(record, where(archive, record));
        if (page == null) return false;
        data.put("postInfoById", page);
        return true;
    }

    private static boolean comments(Archive archive, JSONObject variables, JSONObject data, AuthorIcons icons)
            throws Exception {
        String fullname = variables.optString("id");
        if (!data.isNull("postInfoById") || !fullname.matches("t3_[a-z0-9]{1,13}")
                || !variables.isNull("after") && !variables.optString("after").isEmpty()) return false;
        JSONObject record = record(archive, fullname);
        if (record == null) return false;
        List<JSONObject> comments = archive.thread(fullname, THREAD_PAGES);
        if (comments == null || !archive.active()) return false;
        List<JSONObject> shown = new ArrayList<>();
        Set<String> authors = new LinkedHashSet<>();
        for (JSONObject comment : comments) {
            if (!ThreadRecovery.allowed(comment)) continue;
            shown.add(comment);
            authors.add(comment.optString("author"));
        }
        icons.prefetch(authors);
        JSONObject forest = ArchiveModel.forest(record, shown, MAX_DEPTH, icons);
        JSONArray trees = forest.getJSONArray("trees");
        for (int i = 0; i < trees.length(); i++) {
            JSONObject node = trees.getJSONObject(i).optJSONObject("node");
            if (node != null) ActivityBadges.mark(node.getString("id"), ActivityBadges.Kind.ARCHIVE);
        }
        data.put("postInfoById", ArchiveModel.commentsPage(record, where(archive, record), forest));
        return true;
    }
}
