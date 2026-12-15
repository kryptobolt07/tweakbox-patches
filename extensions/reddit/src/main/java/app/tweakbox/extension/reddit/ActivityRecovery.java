package app.tweakbox.extension.reddit;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Scope and paging for profile and community reads. Owned by one Archive session. */
final class ActivityRecovery {
    static final String USER = "UserProfileDetails", SUB = "SubredditInfoByName";
    static final String POSTS = "SubmittedPostsFeedSdui", FEED = "SubredditFeedSdui";
    private static final String COMMENTS = ProfileRecovery.COMMENTS;
    private final Map<String, ActivityIndex> indexes = bounded(4);

    ActivityIndex index(String name) {
        synchronized (indexes) {
            return indexes.computeIfAbsent(key(name, false), ignored -> new ActivityIndex());
        }
    }

    void invalidate() {
        synchronized (indexes) { for (ActivityIndex index : indexes.values()) index.notifyChanged(); }
    }

    private final Map<String, Scope> scopes = bounded(16);
    private final Map<String, Cursor> cursors = bounded(64);

    private static <T> Map<String, T> bounded(int size) {
        return Collections.synchronizedMap(new LinkedHashMap<String, T>(size, 0.75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<String, T> entry) { return size() > size; }
        });
    }

    private static final class Scope {
        final String id;
        final boolean archived;
        final boolean filtered;
        // Consume the evidence used for an unavailable header when Reddit requests its corresponding tab.
        private List<JSONObject> first;
        private boolean comments;

        Scope(String id, boolean archived, boolean filtered) {
            this.id = id;
            this.archived = archived;
            this.filtered = filtered;
        }

        synchronized List<JSONObject> take(boolean forComments) {
            if (comments != forComments) return null;
            List<JSONObject> rows = first;
            first = null;
            return rows;
        }
    }

    private static final class Cursor {
        final String op, name;
        final Scope scope;
        final String search;
        final long before;

        Cursor(String op, String name, Scope scope, String search, long before) {
            this.op = op;
            this.name = name;
            this.scope = scope;
            this.search = search;
            this.before = before;
        }
    }

    static boolean feed(String op) { return COMMENTS.equals(op) || POSTS.equals(op) || FEED.equals(op); }
    static boolean handles(String op) { return USER.equals(op) || SUB.equals(op) || feed(op); }

    static boolean enabled(String op) {
        if (SUB.equals(op) || FEED.equals(op)) return ExtraFeatures.archive() && ExtraFeatures.read(ExtraFeatures.COMMUNITIES);
        return handles(op) && ExtraFeatures.read(ExtraFeatures.RECOVER_PROFILES);
    }

    static String parent(String op) {
        return COMMENTS.equals(op) ? "redditorInfoByName" : POSTS.equals(op) ? "profileFeed" : "subredditV3";
    }

    static String field(String op) { return COMMENTS.equals(op) ? "comments" : "elements"; }

    static String name(String op, JSONObject variables) {
        if (variables == null) return null;
        if (!SUB.equals(op) && !FEED.equals(op)) return ProfileRecovery.username(variables);
        String name = variables.optString("subredditName", "");
        return !variables.isNull("subredditName") && name.matches("[A-Za-z0-9_]{2,21}") ? name : null;
    }

    private static String key(String name, boolean community) {
        return (community ? "r/" : "u/") + name.toLowerCase(Locale.ROOT);
    }

    boolean apply(Archive archive, String op, JSONObject vars, JSONObject data) throws Exception {
        String name = name(op, vars);
        if (name == null || data == null || !data.has(feed(op) ? parent(op)
                : USER.equals(op) ? "redditorInfoByName" : "subredditInfoByName")) return false;
        final boolean community = SUB.equals(op) || FEED.equals(op);
        String key = key(name, community);
        if (!feed(op)) return header(archive, data, name, key, community);
        Scope scope = scopes.get(key);
        if (community && scope == null) return false;
        JSONObject parent = data.optJSONObject(parent(op));
        JSONObject connection = ActivityRows.connection(op, data);
        boolean archived = scope != null && scope.archived;
        if (!archived && (parent == null || connection == null || (POSTS.equals(op)
                && !"SDProfileFeed".equals(parent.optString("__typename"))))) return false;
        final boolean known = scope != null || (!community && index(name).accountId != null);
        if (COMMENTS.equals(op)) {
            if (parent == null || (!"Redditor".equals(parent.optString("__typename"))
                    && !(archived && ActivityHeaders.missingAccount(parent)))) return false;
            String id = parent.optString("id");
            if (!id.matches("t2_[a-z0-9]{1,13}") || (scope != null && !scope.id.equals(id))) return false;
            if (scope == null) scope = new Scope(id, false, false);
        }
        if (connection == null) connection = new JSONObject().put("edges", new JSONArray());
        JSONArray edges = connection.optJSONArray("edges");
        if (edges == null) return false;
        boolean filtered = scope != null && scope.filtered;
        boolean empty = true;
        for (int i = 0; i < edges.length(); i++) {
            JSONObject node = edges.getJSONObject(i).optJSONObject("node");
            if (ActivityRows.banner(node)) filtered = true;
            else {
                empty = false;
                if (!community) index(name).nativeRow(node, COMMENTS.equals(op));
            }
        }
        if (!vars.isNull("after")) return false;
        if (!community) {
            ActivityIndex index = index(name);
            filtered |= index.filtered;
            index.hidden(COMMENTS.equals(op), empty && filtered);
            index.notifyChanged();
        }
        if (!empty && !filtered) return false;
        JSONObject page = connection.optJSONObject("pageInfo");
        if (empty && page != null && (page.optBoolean("hasNextPage") || !page.isNull("endCursor"))) return false;
        if (scope == null) scope = new Scope(null, false, filtered);
        Cursor start = new Cursor(op, name, scope, null, 0);
        boolean changed = !community && !archived && (filtered || (empty && !known))
                && search(archive, start, connection);
        if (!changed && empty && archive.active()) changed = history(archive, start, connection);
        if (!changed) return false;
        if (archived) data.put(parent(op), ActivityRows.page(op, scope.id, connection).get(parent(op)));
        return true;
    }

    private boolean header(Archive archive, JSONObject data, String name, String key, boolean community) throws Exception {
        String field = community ? "subredditInfoByName" : "redditorInfoByName";
        JSONObject node = data.optJSONObject(field);
        scopes.remove(key);
        if (node == null) return false;
        String id = node.optString("id");
        if (!community) {
            if (!id.matches("t2_[a-z0-9]{1,13}")) return false;
            ActivityIndex index = index(name);
            if (index.accountId != null && !id.equals(index.accountId)) {
                indexes.remove(key);
                index = index(name);
            }
            index.accountId = id;
            index.filtered = node.optBoolean("isProfileContentFiltered");
            index.unavailable = ActivityHeaders.missingAccount(node);
        }
        if (!community && "Redditor".equals(node.optString("__typename"))) {
            if (node.optBoolean("isProfileContentFiltered") && name.equalsIgnoreCase(node.optString("name"))
                    && !node.optBoolean("isBlocked") && id.matches("t2_[a-z0-9]{1,13}")) {
                scopes.put(key, new Scope(id, false, true));
            }
            return false;
        }
        if (!archive.active() || !(community ? ActivityHeaders.closed(node) : ActivityHeaders.missingAccount(node))) {
            return false;
        }
        Scope scope = new Scope(id, true, false);
        scope.first = records(archive, new Cursor(community ? FEED : POSTS, name, scope, null, 0));
        if (scope.first.isEmpty() && !community && archive.active()) {
            scope.comments = true;
            scope.first = records(archive, new Cursor(COMMENTS, name, scope, null, 0));
        }
        if (scope.first.isEmpty() || !archive.active()) return false;
        long earliest = Long.MAX_VALUE;
        for (JSONObject row : scope.first) earliest = Math.min(earliest, row.getLong("created_utc"));
        String status = community ? "unavailable_community" : "DeletedRedditor".equals(node.optString("__typename"))
                ? "deleted_account" : "unavailable_account";
        String label = RecoveryInterceptor.label(status) + " · " + RecoveryInterceptor.label("archive_header");
        data.put(field, community ? ActivityHeaders.community(name, id, label, earliest)
                : ActivityHeaders.account(name, id, label, earliest, scope.comments ? 0 : scope.first.size(),
                scope.comments ? scope.first.size() : 0));
        scopes.put(key, scope);
        return true;
    }

    private static List<JSONObject> records(Archive archive, Cursor from) throws Exception {
        boolean community = FEED.equals(from.op);
        boolean comments = COMMENTS.equals(from.op);
        if (!community) {
            ActivityIndex.Page page = archive.activity.index(from.name).load(archive, from.name, comments,
                    ActivityIndex.Source.ARCHIVE, from.before > 0 ? Long.toString(from.before) : null);
            return page == null ? Collections.emptyList() : page.rows;
        }
        List<JSONObject> raw = archive.page(Archive.Kind.POST, null, from.name, from.before);
        List<JSONObject> rows = new ArrayList<>();
        if (raw == null) return rows;
        for (JSONObject row : raw) {
            if (!ActivityRows.eligible(row, from.name, community, from.scope.id)) continue;
            if (community && !row.isNull("subreddit_id")
                    && !from.scope.id.equalsIgnoreCase(row.optString("subreddit_id"))) continue;
            if (from.before > 0 && row.optLong("created_utc") >= from.before) continue;
            if (comments ? ProfileRecovery.node(row, null) != null : ActivityRows.post(row, "") != null) rows.add(row);
        }
        return rows;
    }

    private boolean history(Archive archive, Cursor from, JSONObject connection) throws Exception {
        final boolean comments = COMMENTS.equals(from.op);
        List<JSONObject> rows = from.before == 0 ? from.scope.take(comments) : null;
        if (rows == null) rows = records(archive, from);
        if (rows.isEmpty() || !archive.active()) return false;
        String next = rows.size() < Archive.PAGE ? null : remember(new Cursor(from.op, from.name,
                from.scope, null, rows.get(rows.size() - 1).getLong("created_utc")));
        return ActivityRows.append(connection, rows, comments, RecoveryInterceptor.label("recovered_marker"), next);
    }

    private boolean search(Archive archive, Cursor from, JSONObject connection) throws Exception {
        if (!ExtraFeatures.read(ExtraFeatures.RECOVER_PROFILES)) return false;
        boolean comments = COMMENTS.equals(from.op);
        ActivityIndex.Page found = index(from.name).load(archive, from.name, comments, ActivityIndex.Source.PUBLIC, from.search);
        if (found == null) return false;
        String next = found.next == null || found.next.isEmpty() || found.next.equals(from.search) ? null
                : remember(new Cursor(from.op, from.name, from.scope, found.next, 0));
        return ActivityRows.append(connection, found.rows, comments,
                RecoveryInterceptor.label(index(from.name).hidden(comments) ? "hidden" : "public_marker"), next);
    }

    private String remember(Cursor cursor) {
        String token = ProfileRecovery.CURSOR + UUID.randomUUID();
        cursors.put(token, cursor);
        return token;
    }

    JSONObject continuation(Archive archive, String op, JSONObject vars, boolean enabled) throws Exception {
        Cursor cursor = cursors.get(vars.optString("after"));
        boolean valid = cursor != null && op.equals(cursor.op) && cursor.name.equalsIgnoreCase(name(op, vars));
        JSONObject connection = new JSONObject().put("pageInfo", ActivityRows.pageInfo(null))
                .put("edges", new JSONArray()).put("dist", 0);
        if (valid && enabled) {
            if (cursor.search != null) search(archive, cursor, connection);
            else if (archive.active()) history(archive, cursor, connection);
        }
        return ActivityRows.page(op, valid ? cursor.scope.id : "", connection);
    }
}
