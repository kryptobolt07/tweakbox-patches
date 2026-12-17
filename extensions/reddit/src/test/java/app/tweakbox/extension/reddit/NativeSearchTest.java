package app.tweakbox.extension.reddit;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

public class NativeSearchTest {
    private static JSONObject layout(String path, String pane) throws Exception {
        JSONObject state = new JSONObject().put("pane", pane).put("query", "update");
        JSONObject search = new JSONObject().put("scope", new JSONObject().put("path", path));
        JSONObject telemetry = new JSONObject().put("trackingContext", new JSONObject().put("search", search));
        JSONObject node = new JSONObject().put("__typename", "SearchErrorMessage");
        JSONObject main = new JSONObject().put("edges", new JSONArray().put(new JSONObject().put("node", node)))
                .put("pageInfo", new JSONObject().put("hasNextPage", false).put("hasPreviousPage", false));
        return new JSONObject().put("__typename", "SearchResultsMainLayout").put("appliedState", state)
                .put("telemetry", telemetry).put("main", main);
    }

    private static NativeSearch parse(JSONObject layout) throws Exception {
        return NativeSearch.parse(new JSONObject().put("data", new JSONObject().put("search", new JSONObject()
                .put("dynamic", new JSONObject().put("components", layout)))));
    }

    private static JSONObject row(String id) throws Exception {
        return new JSONObject().put("id", id).put("author", "Example").put("author_fullname", "t2_a")
                .put("subreddit", "news").put("subreddit_id", "t5_b").put("title", "An update")
                .put("created_utc", 1000).put("num_comments", 15).put("is_self", true);
    }

    @Test public void leavesGlobalUnsupportedPanesAndOperatorsAlone() throws Exception {
        assertNull(parse(layout("/", "posts")));
        assertNull(parse(layout("/u/example/", "people")));
        assertNull(parse(layout("/u/example/", "communities")));
        assertNull(parse(layout("/u/example/posts", "posts")));
        JSONObject layout = layout("/user/example", "posts");
        layout.getJSONObject("main").getJSONObject("pageInfo").put("hasNextPage", true);
        assertNull(parse(layout));
        layout.getJSONObject("telemetry").getJSONObject("trackingContext").getJSONObject("search").put("queryID", "one");
        assertTrue(parse(layout).ready(new ActivityIndex()));
        layout.getJSONObject("main").getJSONArray("edges").getJSONObject(0)
                .getJSONObject("node").put("__typename", "SearchListComponent")
                .put("children", new JSONArray().put(new JSONObject()));
        assertFalse(parse(layout).ready(new ActivityIndex()));
        layout = layout("/user/example", "posts");
        layout.getJSONObject("appliedState").put("query", "flair:test");
        assertNull(parse(layout));
    }

    @Test public void nativeWinsAndArchiveRequiresConsentAndExactScope() throws Exception {
        ActivityIndex index = new ActivityIndex();
        index.add(row("one"), false, ActivityIndex.Source.ARCHIVE);
        index.add(row("two").put("author", "wrong"), false, ActivityIndex.Source.ARCHIVE);
        index.add(row("three").put("over_18", true), false, ActivityIndex.Source.ARCHIVE);
        JSONObject layout = layout("/user/example/", "posts");
        NativeSearch request = parse(layout);
        assertFalse(request.merge(index, false));
        assertTrue(request.merge(index, true));
        JSONObject list = layout.getJSONObject("main").getJSONArray("edges").getJSONObject(0).getJSONObject("node");
        JSONArray children = list.getJSONArray("children");
        assertEquals(1, children.length());
        JSONObject original = children.getJSONObject(0);
        assertEquals("t3_one", original.getJSONObject("post").getString("id"));
        assertEquals(15, original.getJSONObject("post").getInt("commentCount"));
        assertFalse(parse(layout).merge(index, true));
        index.add(row("four"), false, ActivityIndex.Source.ARCHIVE);
        assertTrue(parse(layout).merge(index, true));
        assertSame(original, children.get(0));
        assertEquals(2, children.length());
    }

    @Test public void commentSearchKeepsParentAndDestinationDistinct() throws Exception {
        ActivityIndex index = new ActivityIndex();
        JSONObject comment = row("c").put("link_id", "t3_q").put("body", "Update")
                .put("link_title", "Question").put("parent_id", "t1_z");
        index.add(comment, true, ActivityIndex.Source.ARCHIVE);
        index.parents(java.util.Collections.singletonMap("t3_q", row("q").put("title", "Question")));
        JSONObject layout = layout("/u/example", "comments");
        assertTrue(parse(layout).merge(index, true));
        JSONObject child = layout.getJSONObject("main").getJSONArray("edges").getJSONObject(0)
                .getJSONObject("node").getJSONArray("children").getJSONObject(0);
        assertEquals("SearchComment", child.getString("__typename"));
        assertEquals("t3_q", child.getJSONObject("comment").getJSONObject("postInfo").getString("id"));
        assertEquals("t1_z", child.getJSONObject("comment").getJSONObject("parent").getString("id"));
        assertEquals("t1_c", child.getJSONObject("behaviors").getJSONObject("default").getString("id"));
        JSONObject author = child.getJSONObject("comment").getJSONObject("authorInfo");
        assertEquals("Example", author.getString("name"));
        assertEquals("u/Example", author.getString("prefixedName"));
        assertTrue(author.isNull("karma"));
        assertTrue(author.isNull("profile"));
    }

    @Test public void multiWordAndNsfwPolicyMatchInScopedSearch() throws Exception {
        NsfwPolicy.reset();
        ActivityIndex index = new ActivityIndex();
        index.add(row("m1").put("title", "President Coronavirus Guidelines"), false, ActivityIndex.Source.ARCHIVE);
        index.add(row("n1").put("title", "President Guidelines Mature").put("over_18", true),
                false, ActivityIndex.Source.ARCHIVE);
        JSONObject safeLayout = layout("/user/example/", "posts");
        safeLayout.getJSONObject("appliedState").put("query", "president guidelines");
        assertTrue(parse(safeLayout).merge(index, true));
        JSONArray safeChildren = safeLayout.getJSONObject("main").getJSONArray("edges").getJSONObject(0)
                .getJSONObject("node").getJSONArray("children");
        assertEquals(1, safeChildren.length());
        assertEquals("t3_m1", safeChildren.getJSONObject(0).getJSONObject("post").getString("id"));

        JSONObject nsfwLayout = layout("/user/example/", "posts");
        nsfwLayout.getJSONObject("appliedState").put("query", "president guidelines");
        nsfwLayout.getJSONObject("telemetry").getJSONObject("trackingContext").getJSONObject("search").put("isNsfw", true);
        assertTrue(parse(nsfwLayout).merge(index, true));
        JSONArray nsfwChildren = nsfwLayout.getJSONObject("main").getJSONArray("edges").getJSONObject(0)
                .getJSONObject("node").getJSONArray("children");
        assertEquals(2, nsfwChildren.length());
    }

    @Test public void replacingEmptyScopeSwitcherEndsPaginationAndDoesNotRepeat() throws Exception {
        ActivityIndex index = new ActivityIndex();
        index.add(row("one"), false, ActivityIndex.Source.ARCHIVE);
        JSONObject layout = layout("/user/example/", "posts");
        layout.getJSONObject("telemetry").getJSONObject("trackingContext").getJSONObject("search").put("queryID", "q1");
        layout.getJSONObject("main").getJSONObject("pageInfo").put("hasNextPage", true);
        layout.getJSONObject("main").getJSONArray("edges").getJSONObject(0)
                .getJSONObject("node").put("__typename", "SearchScopeSwitcher");
        NativeSearch first = parse(layout);
        assertTrue(first.ready(index));
        assertTrue(first.merge(index, true));
        assertFalse(layout.getJSONObject("main").getJSONObject("pageInfo").getBoolean("hasNextPage"));
        // A follow-up page (hasPreviousPage == true) for the same queryID must not duplicate injected cards.
        JSONObject followUp = layout("/user/example/", "posts");
        followUp.getJSONObject("telemetry").getJSONObject("trackingContext").getJSONObject("search").put("queryID", "q1");
        followUp.getJSONObject("main").getJSONObject("pageInfo").put("hasPreviousPage", true);
        assertFalse(parse(followUp).ready(index));
        // A fresh page 1 (sort/range/tab switch reusing queryID) must still supplement instead of spinning.
        JSONObject reSort = layout("/user/example/", "posts");
        reSort.getJSONObject("telemetry").getJSONObject("trackingContext").getJSONObject("search")
                .put("queryID", "q1").put("sort", "new");
        assertTrue(parse(reSort).ready(index));
        assertTrue(parse(reSort).merge(index, true));
    }

    @Test public void querylessProfileSearchSupportsNewBestAndTimeRange() throws Exception {
        long now = System.currentTimeMillis() / 1000L;
        ActivityIndex index = new ActivityIndex();
        index.add(row("recentlow").put("created_utc", now - 600).put("score", 5), false, ActivityIndex.Source.ARCHIVE);
        index.add(row("olderhigh").put("created_utc", now - 10 * 86400L).put("score", 500), false, ActivityIndex.Source.ARCHIVE);

        JSONObject bestLayout = layout("/user/example/", "posts");
        bestLayout.getJSONObject("appliedState").put("query", "");
        bestLayout.getJSONObject("telemetry").getJSONObject("trackingContext").getJSONObject("search")
                .put("sort", "best").put("queryID", "q_best");
        NativeSearch best = parse(bestLayout);
        assertNotNull(best);
        assertEquals("", best.term);
        assertTrue(best.merge(index, true));
        JSONArray bestChildren = bestLayout.getJSONObject("main").getJSONArray("edges").getJSONObject(0)
                .getJSONObject("node").getJSONArray("children");
        assertEquals(2, bestChildren.length());
        assertEquals("t3_olderhigh", bestChildren.getJSONObject(0).getJSONObject("post").getString("id"));

        JSONObject newDayLayout = layout("/u/example/", "posts");
        newDayLayout.getJSONObject("appliedState").put("query", JSONObject.NULL);
        newDayLayout.getJSONObject("telemetry").getJSONObject("trackingContext").getJSONObject("search")
                .put("sort", "new").put("range", "day").put("queryID", "q_new_day");
        NativeSearch newDay = parse(newDayLayout);
        assertNotNull(newDay);
        assertTrue(newDay.merge(index, true));
        JSONArray dayChildren = newDayLayout.getJSONObject("main").getJSONArray("edges").getJSONObject(0)
                .getJSONObject("node").getJSONArray("children");
        assertEquals(1, dayChildren.length());
        assertEquals("t3_recentlow", dayChildren.getJSONObject(0).getJSONObject("post").getString("id"));
    }

    @Test public void mediaPaneBuildsSearchGridFromVisualPostsOnly() throws Exception {
        ActivityIndex index = new ActivityIndex();
        index.add(row("textonly").put("is_self", true), false, ActivityIndex.Source.ARCHIVE);
        index.add(row("imgpost").put("is_self", false).put("url", "https://i.redd.it/example.jpg"),
                false, ActivityIndex.Source.ARCHIVE);
        JSONObject mediaLayout = layout("/user/example/", "media");
        mediaLayout.getJSONObject("appliedState").put("query", "");
        mediaLayout.getJSONObject("telemetry").getJSONObject("trackingContext").getJSONObject("search")
                .put("sort", "new").put("queryID", "q_media");
        NativeSearch req = parse(mediaLayout);
        assertNotNull(req);
        assertTrue(req.media);
        assertTrue(req.merge(index, true));
        JSONObject grid = mediaLayout.getJSONObject("main").getJSONArray("edges").getJSONObject(0).getJSONObject("node");
        assertEquals("SearchGridComponent", grid.getString("__typename"));
        JSONArray children = grid.getJSONArray("children");
        assertEquals(1, children.length());
        JSONObject tile = children.getJSONObject(0);
        assertEquals("SearchMediaPost", tile.getString("__typename"));
        assertEquals("t3_imgpost", tile.getJSONObject("post").getString("id"));
        assertEquals("SearchMediaNavigationBehavior",
                tile.getJSONObject("behaviors").getJSONObject("default").getString("__typename"));

        // An empty SearchGridComponent with hasNextPage=true must still fill and end pagination.
        JSONObject emptyGridLayout = layout("/user/example/", "media");
        emptyGridLayout.getJSONObject("appliedState").put("query", "");
        emptyGridLayout.getJSONObject("telemetry").getJSONObject("trackingContext").getJSONObject("search")
                .put("sort", "new").put("queryID", "q_media_empty");
        emptyGridLayout.getJSONObject("main").getJSONObject("pageInfo").put("hasNextPage", true);
        emptyGridLayout.getJSONObject("main").getJSONArray("edges").getJSONObject(0).put("node",
                new JSONObject().put("__typename", "SearchGridComponent").put("id", "g0").put("children", new JSONArray()));
        NativeSearch emptyReq = parse(emptyGridLayout);
        assertTrue(emptyReq.ready(index));
        assertTrue(emptyReq.merge(index, true));
        assertEquals(1, emptyGridLayout.getJSONObject("main").getJSONArray("edges").getJSONObject(0)
                .getJSONObject("node").getJSONArray("children").length());
        assertFalse(emptyGridLayout.getJSONObject("main").getJSONObject("pageInfo").getBoolean("hasNextPage"));
    }

    @Test public void paginationDeduplicatesEarlierNativeResultsWithoutCrossingSearches() {
        ActivityIndex index = new ActivityIndex();
        java.util.Set<String> first = new java.util.HashSet<>(java.util.Collections.singleton("t3_a"));
        assertFalse(index.lastSearchPage("p/1", false, true, first));
        java.util.Set<String> last = new java.util.HashSet<>();
        assertFalse(index.lastSearchPage("c/1", true, false, last));
        assertTrue(last.isEmpty());
        assertTrue(index.lastSearchPage("p/1", true, false, last));
        assertTrue(last.contains("t3_a"));
    }

    @Test public void liveHandledReplayMergesArchiveOnly() throws Exception {
        ActivityIndex index = new ActivityIndex();
        index.add(row("pub1").put("public_post", new JSONObject()), false, ActivityIndex.Source.PUBLIC);
        index.add(row("arch1"), false, ActivityIndex.Source.ARCHIVE);
        JSONObject layout = layout("/user/example/", "posts");
        assertFalse(parse(layout).merge(index, false, true));
        assertTrue(parse(layout).merge(index, true, true));
        JSONArray children = layout.getJSONObject("main").getJSONArray("edges").getJSONObject(0)
                .getJSONObject("node").getJSONArray("children");
        assertEquals(1, children.length());
        assertEquals("t3_arch1", children.getJSONObject(0).getJSONObject("post").getString("id"));
    }

    @Test public void metadataMustMatchBothNameAndId() throws Exception {
        JSONObject exact = new JSONObject().put("display_name", "News").put("id", "b");
        JSONArray records = new JSONArray().put(exact);
        assertSame(exact, Archive.matchingCommunity(records, "news", "b"));
        assertNull(Archive.matchingCommunity(records, "other", "b"));
        assertNull(Archive.matchingCommunity(records, "news", "c"));
    }

    @Test public void populatedMediaGridDoesNotKeepAnEmptySibling() throws Exception {
        JSONObject layout = layout("/r/news", "media");
        JSONArray edges = layout.getJSONObject("main").getJSONArray("edges");
        JSONArray children = new JSONArray();
        edges.put(new JSONObject().put("node", new JSONObject().put("__typename", "SearchGridComponent")
                .put("children", children)));
        assertFalse(parse(layout).removeEmptyPanel());
        children.put(new JSONObject().put("post", new JSONObject().put("id", "t3_abc")));
        assertTrue(parse(layout).removeEmptyPanel());
        assertEquals(1, edges.length());
        assertEquals("SearchGridComponent", edges.getJSONObject(0).getJSONObject("node").getString("__typename"));
    }

    @Test public void communityCommentsUseMatchingParentAndCommentIdentity() throws Exception {
        ActivityIndex index = new ActivityIndex();
        JSONObject comment = row("c").put("body", "update").put("link_id", "t3_q");
        index.add(comment, true, ActivityIndex.Source.ARCHIVE);
        JSONObject layout = layout("/r/news", "comments");
        assertFalse(parse(layout).merge(index, true));
        index.parents(java.util.Collections.singletonMap("t3_q", row("q")));
        assertTrue(parse(layout).merge(index, true));
        JSONObject first = layout.getJSONObject("main").getJSONArray("edges").getJSONObject(0)
                .getJSONObject("node").getJSONArray("children").getJSONObject(0);
        assertEquals("t1_c", first.getJSONObject("comment").getString("id"));
    }
}
