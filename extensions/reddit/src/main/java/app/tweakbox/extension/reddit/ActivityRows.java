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
                || (!community && record.optBoolean("quarantine")) || !ThreadRecovery.allowed(record)) return false;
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
        return ActivityCards.post(row, false, null, null);
    }

    static JSONObject post(JSONObject row, boolean communityFeed, String fallbackSubIcon, ActivityBadges.Kind badge)
            throws JSONException {
        if (!NsfwPolicy.visible(row)) return null;
        ArchiveModel.Where where = ArchivePages.where(Archive.session(), row);
        if (where.icon == null && fallbackSubIcon != null) {
            where = new ArchiveModel.Where(where.id, where.name, fallbackSubIcon, where.color, where.nsfw);
        }
        return ArchiveModel.card(row, where, communityFeed, AuthorIcons.current());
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

    /** Preserve Reddit's rows and cursor on a partially filtered first page, interleaving newer hidden rows by time. */
    static boolean append(JSONObject connection, List<JSONObject> rows, boolean comments, String label,
                          String cursor) throws JSONException {
        return append(connection, rows, comments, false, null, null, cursor);
    }

    static boolean append(JSONObject connection, List<JSONObject> rows, boolean comments, boolean communityFeed,
                          String fallbackSubIcon, ActivityBadges.Kind badge, String cursor) throws JSONException {
        return append(connection, rows, comments, communityFeed, fallbackSubIcon, badge, cursor, null);
    }

    static boolean append(JSONObject connection, List<JSONObject> rows, boolean comments, boolean communityFeed,
                          String fallbackSubIcon, ActivityBadges.Kind badge, String cursor,
                          ActivityFilters.State filter) throws JSONException {
        java.util.List<JSONObject> nativeEdges = new java.util.ArrayList<>();
        java.util.List<Long> nativeTimes = new java.util.ArrayList<>();
        Set<String> seen = new HashSet<>();
        boolean filteredOutNative = false;
        JSONArray original = connection.optJSONArray("edges");
        for (int i = 0; original != null && i < original.length(); i++) {
            JSONObject edge = original.getJSONObject(i);
            JSONObject node = edge.optJSONObject("node");
            if (banner(node)) continue;
            if (node != null) {
                seen.add(node.optString("id"));
                seen.add(node.optString("groupId"));
                JSONObject post = node.optJSONObject("post");
                if (post != null) seen.add(post.optString("id"));
            }
            if (!isSortEdge(node) && filter != null && filter.filtersItems()
                    && !ActivityFilters.matchesNode(filter, node, comments, true, null)) {
                filteredOutNative = true;
                continue;
            }
            nativeEdges.add(edge);
            nativeTimes.add(edgeTime(node, comments));
        }
        if (!comments && !communityFeed) {
            java.util.Map<String, String> communities = new java.util.LinkedHashMap<>();
            for (JSONObject row : rows) {
                String subId = row.optString("subreddit_id", "");
                if (subId.matches("t5_[a-z0-9]{1,13}")) communities.put(subId, row.optString("subreddit", ""));
            }
            AuthorIcons.prefetchCommunityIdsCurrent(communities);
        }
        if (!comments && communityFeed) {
            java.util.Set<String> authors = new java.util.LinkedHashSet<>();
            for (JSONObject row : rows) authors.add(row.optString("author"));
            AuthorIcons.prefetchCurrent(authors);
        }
        java.util.List<JSONObject> addedEdges = new java.util.ArrayList<>();
        java.util.List<Long> addedTimes = new java.util.ArrayList<>();
        for (JSONObject row : rows) {
            boolean removed = !row.isNull("removed_by_category") || row.optBoolean("is_removed");
            ActivityBadges.Kind effectiveBadge = badge == null ? null
                    : (removed ? ActivityBadges.Kind.REMOVED : badge);
            if (filter != null && filter.filtersItems()
                    && !ActivityFilters.matchesRecord(filter, row, comments, effectiveBadge)) {
                continue;
            }
            JSONObject node = comments ? ProfileRecovery.node(row, null)
                    : post(row, communityFeed, fallbackSubIcon, effectiveBadge);
            if (node == null) continue;
            String id = node.getString("id");
            // Reddit's cards carry an encoded id; the post's own id is the group id.
            String group = node.optString("groupId", id);
            if (seen.contains(group) || !seen.add(id)) continue;
            seen.add(group);
            // Reddit's header hooks look recovered posts up by their t3_ fullname (the group id), not the card id.
            if (effectiveBadge != null) ActivityBadges.mark(group, effectiveBadge);
            JSONObject edge = new JSONObject().put("node", node);
            if (!comments) edge.put("__typename", "FeedElementEdge");
            addedEdges.add(edge);
            addedTimes.add(row.optLong("created_utc", 0));
        }
        if (addedEdges.isEmpty() && !filteredOutNative) {
            // Rows Reddit already showed are not the end of the stream: keep paging from our cursor.
            JSONObject info = connection.optJSONObject("pageInfo");
            if (cursor == null || (info != null && info.optBoolean("hasNextPage"))) return false;
            connection.put("pageInfo", pageInfo(cursor));
            return true;
        }
        JSONArray edges = new JSONArray();
        int ni = 0, ai = 0;
        while (ni < nativeEdges.size() && ai < addedEdges.size()) {
            long nt = nativeTimes.get(ni);
            long at = addedTimes.get(ai);
            if (nt > 0 && at > nt) {
                edges.put(addedEdges.get(ai++));
            } else {
                edges.put(nativeEdges.get(ni++));
            }
        }
        while (ni < nativeEdges.size()) edges.put(nativeEdges.get(ni++));
        while (ai < addedEdges.size()) edges.put(addedEdges.get(ai++));
        connection.put("edges", edges);
        if (nativeEdges.isEmpty() || communityFeed
                || (nativeEdges.size() == 1 && isSortEdge(nativeEdges.get(0).optJSONObject("node")))) {
            connection.put("pageInfo", pageInfo(cursor));
        } else if (cursor != null) {
            JSONObject existingInfo = connection.optJSONObject("pageInfo");
            if (existingInfo != null && !existingInfo.optBoolean("hasNextPage")) {
                connection.put("pageInfo", pageInfo(cursor));
            }
        }
        if (!comments) connection.put("dist", edges.length());
        return true;
    }

    /** Reddit's sort bar row ({@code SortCell}) at the top of a community feed. */
    static JSONObject sortGroup(String community) throws JSONException {
        String key = "sort_" + community.toLowerCase(java.util.Locale.ROOT);
        JSONObject cell = new JSONObject().put("__typename", "SortCell").put("id", ArchiveModel.cellId("SortCell", key))
                .put("isModerator", false).put("layoutOptions", JSONObject.NULL);
        return new JSONObject().put("__typename", "CellGroup").put("adPayload", JSONObject.NULL)
                .put("aiDisclosure", JSONObject.NULL).put("cells", new JSONArray().put(cell))
                .put("crosspostCells", new JSONArray().put(new JSONObject().put("__typename", "SortCell")))
                .put("groupId", key).put("groupRecommendationContext", JSONObject.NULL)
                .put("id", ArchiveModel.groupId(key)).put("payload", JSONObject.NULL);
    }

    static boolean isSortEdge(JSONObject node) {
        if (node == null) return false;
        JSONArray cells = node.optJSONArray("cells");
        return cells != null && cells.length() > 0
                && "SortCell".equals(cells.optJSONObject(0).optString("__typename"));
    }

    static long edgeTime(JSONObject node, boolean comments) {
        if (node == null) return 0;
        if (comments) return ThreadRecovery.epochSeconds(node.optString("createdAt"));
        long direct = ThreadRecovery.epochSeconds(node.optString("createdAt"));
        if (direct > 0) return direct;
        JSONArray cells = node.optJSONArray("cells");
        for (int i = 0; cells != null && i < cells.length(); i++) {
            JSONObject cell = cells.optJSONObject(i);
            if (cell == null) continue;
            long cellTime = ThreadRecovery.epochSeconds(cell.optString("createdAt"));
            if (cellTime > 0) return cellTime;
        }
        return 0;
    }

    static JSONObject pageInfo(String cursor) throws JSONException {
        return new JSONObject().put("__typename", "PageInfo").put("hasNextPage", cursor != null)
                .put("endCursor", cursor == null ? JSONObject.NULL : cursor);
    }
}
