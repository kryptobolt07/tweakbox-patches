package app.tweakbox.extension.reddit;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Supplements Reddit's signed-in, scoped DynamicSearch result. Never owns the route or sends the typed query. */
final class NativeSearch {
    private static final Pattern PATH = Pattern.compile("^/?(user|u|r)/([a-zA-Z0-9_-]{2,30})/?$", Pattern.CASE_INSENSITIVE);
    private static final int MAX_RESULTS = 25;
    final String name, term, sort, range;
    final boolean community, comments, media;
    private final JSONObject main, telemetry;
    private final JSONArray edges;
    private final Set<String> seen = new HashSet<>();
    private final String searchId;
    private final boolean previous, next, allowNsfw;

    private NativeSearch(Matcher scope, boolean comments, boolean media, String term, String sort, String range,
                         JSONObject main, JSONObject telemetry)
            throws JSONException {
        name = scope.group(2);
        community = "r".equalsIgnoreCase(scope.group(1));
        this.comments = comments;
        this.media = media;
        this.term = term;
        this.sort = sort;
        this.range = range;
        this.main = main;
        this.telemetry = telemetry;
        edges = main.getJSONArray("edges");
        JSONObject page = main.getJSONObject("pageInfo");
        previous = page.optBoolean("hasPreviousPage");
        next = page.optBoolean("hasNextPage");
        JSONObject search = telemetry.getJSONObject("trackingContext").getJSONObject("search");
        String qid = search.isNull("queryID") ? "" : search.getString("queryID");
        String prefix = comments ? "c/" : media ? "m/" : "p/";
        searchId = qid.isEmpty() ? "" : prefix + qid + "/" + sort + "/" + range + "/" + term;
        String safeSearch = search.isNull("safeSearch") ? "" : search.optString("safeSearch", "");
        allowNsfw = search.optBoolean("isNsfw", false) || "OFF".equalsIgnoreCase(safeSearch);
    }

    static NativeSearch parse(JSONObject reply) {
        if (reply == null || reply.has("errors")) return null;
        try {
            JSONObject layout = reply.getJSONObject("data").getJSONObject("search")
                    .getJSONObject("dynamic").getJSONObject("components");
            if (!"SearchResultsMainLayout".equals(layout.optString("__typename"))) return null;
            JSONObject state = layout.getJSONObject("appliedState");
            String pane = state.getString("pane");
            boolean comments = "comments".equalsIgnoreCase(pane);
            boolean media = "media".equalsIgnoreCase(pane);
            if (!comments && !media && !"posts".equalsIgnoreCase(pane)) return null;
            JSONObject telemetry = layout.getJSONObject("telemetry");
            JSONObject context = telemetry.getJSONObject("trackingContext").getJSONObject("search");
            Matcher scope = PATH.matcher(context.getJSONObject("scope").getString("path"));
            if (!scope.matches()) return null;
            String rawQuery = state.isNull("query") ? "" : state.optString("query", "");
            String term = rawQuery.trim().toLowerCase(Locale.ROOT);
            if (term.length() > 200 || term.contains(":") || term.contains("\"")) return null;
            String sort = optionValue(context, state, "sort", "sort");
            String range = optionValue(context, state, "range", "t", "time", "range");
            if (!validSort(sort) || !validRange(range)) return null;
            JSONObject main = layout.getJSONObject("main");
            NativeSearch request = new NativeSearch(scope, comments, media, term, sort, range, main, telemetry);
            if ((request.previous || request.next) && request.searchId.isEmpty()) return null;
            return request;
        } catch (JSONException unknownLayout) {
            return null;
        }
    }

    private static String optionValue(JSONObject context, JSONObject state, String contextKey, String... optionKeys) {
        if (!context.isNull(contextKey)) {
            String value = context.optString(contextKey, "").trim().toLowerCase(Locale.ROOT);
            if (!value.isEmpty()) return value;
        }
        JSONArray options = state.optJSONArray("options");
        if (options != null) {
            for (int i = 0; i < options.length(); i++) {
                JSONObject opt = options.optJSONObject(i);
                if (opt == null) continue;
                String key = opt.optString("key", "");
                for (String candidate : optionKeys) {
                    if (candidate.equalsIgnoreCase(key) && !opt.isNull("value")) {
                        String value = opt.optString("value", "").trim().toLowerCase(Locale.ROOT);
                        if (!value.isEmpty()) return value;
                    }
                }
            }
        }
        return "";
    }

    private static boolean validSort(String value) {
        return value.isEmpty() || "relevance".equals(value) || "best".equals(value) || "new".equals(value)
                || "top".equals(value) || "hot".equals(value) || "comments".equals(value);
    }

    private static boolean validRange(String value) {
        return value.isEmpty() || "all".equals(value) || "all_time".equals(value) || "hour".equals(value)
                || "day".equals(value) || "week".equals(value) || "month".equals(value) || "year".equals(value);
    }

    private static long minEpochSeconds(String range) {
        long now = System.currentTimeMillis() / 1000L;
        switch (range) {
            case "hour": return now - 3600L;
            case "day": return now - 86400L;
            case "week": return now - 7L * 86400L;
            case "month": return now - 30L * 86400L;
            case "year": return now - 365L * 86400L;
            default: return 0L;
        }
    }

    boolean enabled() {
        return community ? CommunityPages.enabled() : ExtraFeatures.read(ExtraFeatures.RECOVER_PROFILES);
    }

    boolean project(Archive owner, ExecutorService workers) throws Exception {
        return project(owner, workers, false);
    }

    boolean project(Archive owner, ExecutorService workers, boolean liveHandled) throws Exception {
        ActivityIndex index = owner.activity.existing(name, community);
        if (index == null || !enabled() || owner != Archive.session()) return false;
        if (community && (comments || owner.activity.archivedCommunity(name) == null)) return false;
        if (!ready(index)) return false;
        if (!community) {
            // Optional reads share the exact same per-author pages as the feed. A slow source cannot
            // block an available match, and completing late warms the next search without changing this reply.
            List<Future<?>> pending = new ArrayList<>();
            if (!liveHandled && !index.unavailable && (index.filtered || owner.activity.searchesSignedOut(name))) {
                pending.add(workers.submit(() -> index.load(owner, name, comments, ActivityIndex.Source.PUBLIC, null)));
            }
            if (owner.active()) pending.add(workers.submit(() -> {
                index.load(owner, name, comments, ActivityIndex.Source.ARCHIVE, null);
                if (comments && owner.active()) loadParents(owner, index);
                return null;
            }));
            long waitMs = hasResults() || !index.select(comments ? 1 : 0, term).isEmpty() ? 350 : 1900;
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(waitMs);
            for (Future<?> read : pending) {
                try {
                    read.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
                } catch (java.util.concurrent.TimeoutException | java.util.concurrent.ExecutionException unavailable) {
                    // Keep completed pages from the other source.
                }
            }
        }
        if (owner != Archive.session() || !enabled()) return false;
        if (merge(index, owner.active(), liveHandled)) return true;
        // A viewer-blocked or filtered profile may return only navigation edges (or empty edges with hasNextPage),
        // which otherwise spins forever. Show Reddit's empty state and end pagination.
        if (!community && (index.filtered || owner.activity.searchesSignedOut(name)) && !hasResults() && !hasError()) {
            edges.put(SearchRows.empty(telemetry));
            main.getJSONObject("pageInfo").put("hasNextPage", false).put("endCursor", JSONObject.NULL);
            index.markSupplemented(searchId);
            return true;
        }
        return false;
    }

    /** Keep native ranking and cursors. Append once on the last page, after collecting preceding fullnames.
     * A lone scope switcher is not a page of results and otherwise spins forever for some profiles.
     * Fresh page-1 requests (previous == false) always run so sort/range/tab switches never stall on an old queryID.
     */
    boolean ready(ActivityIndex index) throws JSONException {
        if (previous && index.alreadySupplemented(searchId)) return false;
        if (!previous && !(next && hasResults())) return true;
        for (int i = 0; i < edges.length(); i++) {
            JSONArray children = edges.getJSONObject(i).getJSONObject("node").optJSONArray("children");
            for (int j = 0; children != null && j < children.length(); j++) {
                JSONObject entity = children.getJSONObject(j).optJSONObject(comments ? "comment" : "post");
                if (entity != null) seen.add(entity.optString("id"));
            }
        }
        return index.lastSearchPage(searchId, previous, next, seen);
    }

    private boolean hasResults() throws JSONException {
        for (int i = 0; i < edges.length(); i++) {
            JSONObject node = edges.getJSONObject(i).getJSONObject("node");
            String type = node.optString("__typename");
            if ("SearchListComponent".equals(type) || "SearchGridComponent".equals(type)) {
                JSONArray children = node.optJSONArray("children");
                if (children != null && children.length() > 0) return true;
            }
        }
        return false;
    }

    private boolean hasError() throws JSONException {
        for (int i = 0; i < edges.length(); i++) {
            if ("SearchErrorMessage".equals(edges.getJSONObject(i).getJSONObject("node").optString("__typename"))) return true;
        }
        return false;
    }

    /** One batch for missing parent posts. Search terms never go to the archive. */
    private void loadParents(Archive owner, ActivityIndex index) {
        Set<String> ids = new HashSet<>();
        for (ActivityIndex.Item hit : index.select(1, term)) {
            JSONObject row = index.record(hit.id);
            if (row != null && !row.has("public_comment") && index.record("t3_" + hit.post) == null) {
                ids.add("t3_" + hit.post);
            }
            if (ids.size() >= MAX_RESULTS) break;
        }
        if (!ids.isEmpty() && owner.active()) index.parents(owner.byIds(Archive.Kind.POST, ids));
    }

    boolean merge(ActivityIndex index, boolean archive) throws JSONException {
        return merge(index, archive, false);
    }

    boolean merge(ActivityIndex index, boolean archive, boolean liveHandled) throws JSONException {
        if (liveHandled && !archive) return false;
        boolean nativeChildren = false;
        JSONObject container = null;
        String containerType = media ? "SearchGridComponent" : "SearchListComponent";
        for (int i = 0; i < edges.length(); i++) {
            JSONObject node = edges.getJSONObject(i).getJSONObject("node");
            if (!containerType.equals(node.optString("__typename"))) continue;
            JSONArray children = node.getJSONArray("children");
            if (media || "SearchListComponentDefaultPresentation".equals(
                    node.optJSONObject("presentation") == null ? ""
                            : node.optJSONObject("presentation").optString("__typename"))) {
                container = node;
            }
            for (int j = 0; j < children.length(); j++) {
                JSONObject child = children.getJSONObject(j);
                JSONObject entity = child.optJSONObject(comments ? "comment" : "post");
                if (entity == null) continue;
                seen.add(entity.optString("id"));
                nativeChildren = true;
            }
        }
        boolean nsfwAllowed = allowNsfw && !NsfwPolicy.hidden();
        long minTime = minEpochSeconds(range);
        List<ActivityIndex.Item> matched = new ArrayList<>();
        for (ActivityIndex.Item item : index.select(comments ? 1 : 0, term)) {
            if ((liveHandled && item.source != ActivityIndex.Source.ARCHIVE)
                    || seen.contains(item.id) || (minTime > 0 && item.time < minTime)
                    || (!term.isEmpty() && !ActivityIndex.matchesQuery(item.text, term))) continue;
            JSONObject row = index.record(item.id);
            if (row == null || (!archive && !row.has(comments ? "post_info" : "public_post"))
                    || !name.equalsIgnoreCase(row.optString(community ? "subreddit" : "author"))
                    || !ThreadRecovery.allowed(row) || row.optBoolean("spoiler")
                    || (!nsfwAllowed && row.optBoolean("over_18"))) continue;
            matched.add(item);
        }
        sortMatches(matched, index);
        List<ActivityIndex.Item> candidates = new ArrayList<>();
        List<JSONObject> candidateRows = new ArrayList<>();
        Set<String> prefetchAuthors = new HashSet<>();
        java.util.Map<String, String> prefetchCommunities = new java.util.LinkedHashMap<>();
        for (ActivityIndex.Item item : matched) {
            JSONObject row = index.record(item.id);
            if (row == null) continue;
            candidates.add(item);
            candidateRows.add(row);
            String author = row.optString("author", "");
            if (!ArchiveModel.deletedName(author)) prefetchAuthors.add(author);
            JSONObject parent = comments ? index.record("t3_" + item.post) : row;
            if (parent != null) {
                String subId = parent.optString("subreddit_id", "");
                if (subId.matches("t5_[a-z0-9]{1,13}")) prefetchCommunities.put(subId, parent.optString("subreddit", ""));
            }
            if (candidates.size() >= MAX_RESULTS * 2) break;
        }
        if (!prefetchAuthors.isEmpty()) AuthorIcons.prefetchCurrent(prefetchAuthors);
        if (!prefetchCommunities.isEmpty()) AuthorIcons.prefetchCommunityIdsCurrent(prefetchCommunities);
        JSONArray additions = new JSONArray();
        for (int i = 0; i < candidates.size(); i++) {
            ActivityIndex.Item item = candidates.get(i);
            JSONObject row = candidateRows.get(i);
            JSONObject child = media
                    ? SearchRows.mediaChild(item, row, telemetry, nsfwAllowed)
                    : SearchRows.child(item, row, index.record("t3_" + item.post), telemetry, nsfwAllowed);
            if (child == null) continue;
            additions.put(child);
            if (additions.length() >= MAX_RESULTS) break;
        }
        if (additions.length() == 0) return false;
        if (container != null) {
            JSONArray children = container.getJSONArray("children");
            for (int i = 0; i < additions.length(); i++) children.put(additions.get(i));
            if (!nativeChildren) {
                main.getJSONObject("pageInfo").put("hasNextPage", false).put("endCursor", JSONObject.NULL);
            }
        } else {
            if (nativeChildren) return false;
            JSONArray result = new JSONArray();
            for (int i = 0; i < edges.length(); i++) {
                JSONObject edge = edges.getJSONObject(i);
                String type = edge.getJSONObject("node").optString("__typename");
                if ("SearchScopeSwitcher".equals(type) || "SearchSpellCorrectionApplied".equals(type)) result.put(edge);
                else if (!"SearchErrorMessage".equals(type)) return false;
            }
            result.put(media ? SearchRows.grid(additions, telemetry) : SearchRows.list(additions, telemetry));
            main.put("edges", result);
            main.getJSONObject("pageInfo").put("hasNextPage", false).put("endCursor", JSONObject.NULL);
        }
        index.markSupplemented(searchId);
        return true;
    }

    private void sortMatches(List<ActivityIndex.Item> items, ActivityIndex index) {
        boolean byScore = "top".equals(sort) || "best".equals(sort) || "hot".equals(sort)
                || (term.isEmpty() && "relevance".equals(sort));
        boolean byComments = !comments && "comments".equals(sort);
        if (!byScore && !byComments) return;
        items.sort((a, b) -> {
            JSONObject ra = index.record(a.id);
            JSONObject rb = index.record(b.id);
            int ka = ra == null ? 0 : ra.optInt(byComments ? "num_comments" : "score", 0);
            int kb = rb == null ? 0 : rb.optInt(byComments ? "num_comments" : "score", 0);
            int cmp = Integer.compare(kb, ka);
            if (cmp != 0) return cmp;
            cmp = Long.compare(b.time, a.time);
            return cmp != 0 ? cmp : a.id.compareTo(b.id);
        });
    }
}
