package app.tweakbox.extension.reddit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class ArchiveCommentPagingTest {
    private static JSONObject post(int comments) throws Exception {
        return new JSONObject().put("id", "abc").put("author", "op").put("subreddit", "x")
                .put("permalink", "/r/x/comments/abc/t/").put("num_comments", comments);
    }

    private static JSONObject comment(String id, String parent, long created) throws Exception {
        return new JSONObject().put("id", id).put("parent_id", parent).put("body", "text " + id)
                .put("author", "u" + id).put("created_utc", created).put("score", 1);
    }

    /** {@code count} top-level comments, one per second. */
    private static ArchiveComments.Source flat(int count) {
        return (post, from) -> {
            List<JSONObject> out = new ArrayList<>();
            try {
                for (int i = 1; i <= count && out.size() < ArchiveComments.CHUNK_COMMENTS; i++) {
                    long created = 1000 + i;
                    if (created >= Math.max(from, 1)) out.add(comment("c" + i, "t3_abc", created));
                }
            } catch (Exception e) { throw new RuntimeException(e); }
            return out;
        };
    }

    private static Set<String> ids(JSONObject forest) throws Exception {
        Set<String> ids = new HashSet<>();
        JSONArray trees = forest.getJSONArray("trees");
        for (int i = 0; i < trees.length(); i++) {
            JSONObject node = trees.getJSONObject(i).optJSONObject("node");
            if (node != null) assertTrue("duplicate " + node.getString("id"), ids.add(node.getString("id")));
        }
        return ids;
    }

    private static JSONObject lastTree(JSONObject forest) throws Exception {
        JSONArray trees = forest.getJSONArray("trees");
        return trees.getJSONObject(trees.length() - 1);
    }

    @Test
    public void firstPageEndsInTopLevelMoreItem() throws Exception {
        ArchiveComments.Held held = ArchiveComments.begin("t3_abc", post(250), null);
        JSONObject forest = held.page(flat(250), 0, 8, ArchiveModel.NO_ICONS);
        assertEquals(ArchiveComments.PAGE_COMMENTS, ids(forest).size());
        JSONObject more = lastTree(forest);
        assertTrue(more.isNull("node"));
        assertTrue(more.isNull("parentId"));
        assertEquals(0, more.getInt("depth"));
        assertEquals(50, more.getInt("childCount"));
        JSONObject inner = more.getJSONObject("more");
        assertEquals(50, inner.getInt("count"));
        assertFalse(inner.getBoolean("isTooDeepForCount"));
        assertEquals("tbx_more:t3_abc:200", inner.getString("cursor"));
        assertTrue(forest.getJSONObject("pageInfo").getBoolean("hasNextPage"));
    }

    @Test
    public void cursorRoundTripSlicesWithoutRepeats() throws Exception {
        String cursor = ArchiveComments.cursor("t3_abc", 200);
        assertEquals("t3_abc", ArchiveComments.cursorPost(cursor));
        assertEquals(200, ArchiveComments.cursorOffset(cursor));
        assertEquals(-1, ArchiveComments.cursorOffset("tbx_more:t3_abc:x"));
        ArchiveComments.Source source = flat(250);
        ArchiveComments.Held held = ArchiveComments.begin("t3_abc", post(250), null);
        Set<String> first = ids(held.page(source, 0, 8, ArchiveModel.NO_ICONS));
        JSONObject second = held.page(source, 200, 8, ArchiveModel.NO_ICONS);
        Set<String> rest = ids(second);
        assertEquals(50, rest.size());
        for (String id : rest) assertFalse(first.contains(id));
        assertFalse(second.getJSONObject("pageInfo").getBoolean("hasNextPage"));
        assertFalse(lastTree(second).isNull("node"));
    }

    @Test
    public void laterChunksAreReadWhenAsked() throws Exception {
        ArchiveComments.Held held = ArchiveComments.begin("t3_abc", post(450), null);
        List<Long> calls = new ArrayList<>();
        ArchiveComments.Source base = flat(450);
        ArchiveComments.Source counting = (p, from) -> { calls.add(from); return base.next(p, from); };
        // 450 comments but the fake source only has a window of 300 per call; later chunks come from a second read.
        JSONObject page = held.page(counting, 0, 8, ArchiveModel.NO_ICONS);
        assertNotNull(page);
        assertEquals(ArchiveComments.PAGE_COMMENTS, ids(page).size());
        assertEquals(1, calls.size());
        assertTrue(lastTree(page).getJSONObject("more").getString("cursor").startsWith("tbx_more:t3_abc:"));
    }

    @Test
    public void deepRepliesGetATooDeepMoreItem() throws Exception {
        List<JSONObject> chain = new ArrayList<>();
        String parent = "t3_abc";
        for (int i = 0; i < 5; i++) {
            chain.add(comment("d" + i, parent, 1000 + i));
            parent = "t1_d" + i;
        }
        ArchiveComments.Held held = ArchiveComments.begin("t3_abc", post(5), null);
        JSONObject forest = held.page((p, from) -> from > 1000 ? new ArrayList<JSONObject>() : chain, 0, 2,
                ArchiveModel.NO_ICONS);
        assertEquals(3, ids(forest).size());
        JSONObject deep = lastTree(forest);
        assertTrue(deep.isNull("node"));
        assertEquals("t1_d2", deep.getString("parentId"));
        assertEquals(3, deep.getInt("depth"));
        assertTrue(deep.getJSONObject("more").getBoolean("isTooDeepForCount"));
        assertFalse(forest.getJSONObject("pageInfo").getBoolean("hasNextPage"));
        JSONObject below = held.subtree("t1_d2", true, 8, ArchiveModel.NO_ICONS);
        assertEquals(3, ids(below).size());
        assertEquals(0, below.getJSONArray("trees").getJSONObject(0).getInt("depth"));
        assertNotNull(ArchiveComments.owner("t1_d4"));
    }

    @Test
    public void commentIdsStayUniqueAcrossPagesAndBoundaryRepeats() throws Exception {
        // The source repeats the boundary comment on every read, as the archive does.
        ArchiveComments.Source source = (p, from) -> {
            List<JSONObject> out = new ArrayList<>();
            try {
                for (int i = 1; i <= 350; i++) {
                    if (1000 + i >= from && out.size() < ArchiveComments.CHUNK_COMMENTS) {
                        out.add(comment("c" + i, "t3_abc", 1000 + i));
                    }
                }
            } catch (Exception e) { throw new RuntimeException(e); }
            return out;
        };
        ArchiveComments.Held held = ArchiveComments.begin("t3_abc", post(350), null);
        Set<String> all = new HashSet<>();
        int offset = 0;
        for (int guard = 0; guard < 5; guard++) {
            JSONObject forest = held.page(source, offset, 8, ArchiveModel.NO_ICONS);
            for (String id : ids(forest)) assertTrue("repeat " + id, all.add(id));
            JSONObject last = lastTree(forest);
            if (last.isNull("node")) offset = ArchiveComments.cursorOffset(last.getJSONObject("more")
                    .getString("cursor"));
            else break;
        }
        assertEquals(350, all.size());
    }

    @Test
    public void partialBudgetedChunkKeepsMorePagingOpen() throws Exception {
        ArchiveComments.Source source = (p, from) -> {
            Archive.ThreadRecords out = new Archive.ThreadRecords(from >= 1200);
            try {
                int start = from <= 0 ? 1 : (int) (from - 1000) + 1;
                for (int i = start; i <= Math.min(start + 99, 250); i++) {
                    out.add(comment("p" + i, "t3_abc", 1000 + i));
                }
            } catch (Exception e) { throw new RuntimeException(e); }
            return out;
        };
        ArchiveComments.Held held = ArchiveComments.begin("t3_abc", post(250), null);
        JSONObject first = held.page(source, 0, 8, ArchiveModel.NO_ICONS);
        assertEquals(200, ids(first).size());
        assertTrue(first.getJSONObject("pageInfo").getBoolean("hasNextPage"));
        JSONObject second = held.page(source, 200, 8, ArchiveModel.NO_ICONS);
        assertEquals(50, ids(second).size());
        assertFalse(second.getJSONObject("pageInfo").getBoolean("hasNextPage"));
    }
}
