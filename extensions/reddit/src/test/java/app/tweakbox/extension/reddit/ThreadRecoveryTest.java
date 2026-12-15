package app.tweakbox.extension.reddit;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.*;

public class ThreadRecoveryTest {
    private static JSONObject comment(String id) throws Exception {
        return new JSONObject().put("__typename", "Comment").put("id", "t1_" + id)
                .put("authorInfo", new JSONObject().put("__typename", "Redditor")
                        .put("name", "original").put("id", "t2_old").put("prefixedName", "u/original"))
                .put("isLocked", false).put("isArchived", false).put("isSaved", true)
                .put("content", new JSONObject().put("markdown", "live").put("preview", "live")
                        .put("richtextMedia", new JSONArray().put("live-media")));
    }

    private static JSONObject deleted() throws Exception {
        return new JSONObject().put("__typename", "DeletedComment").put("createdAt", "1970-01-01T00:01:00Z");
    }

    private static ThreadRecovery.Plan plan(JSONObject... nodes) throws Exception {
        JSONArray trees = new JSONArray();
        for (JSONObject node : nodes) trees.put(new JSONObject().put("parentId", "t3_abc").put("node", node));
        return ThreadRecovery.plan(new JSONObject().put("postInfoById",
                new JSONObject().put("id", "t3_abc").put("trees", trees)));
    }

    private static JSONObject record(String id) throws Exception {
        return new JSONObject().put("id", id).put("link_id", "t3_abc").put("parent_id", "t3_abc")
                .put("created_utc", 60).put("author", "archived").put("body", "quoted \"reply\"");
    }

    @Test public void keepExistingRowsAndMarkEveryTextRepresentation() throws Exception {
        JSONObject live = comment("a"), removed = comment("b").put("removedByCategory", "MODERATOR");
        ThreadRecovery.Plan plan = plan(live, removed);
        assertEquals(Collections.singletonList("t1_b"), plan.ids());
        assertEquals(1, ThreadRecovery.apply(plan, Collections.singletonMap("t1_b", record("b")), null, "Source"));
        assertTrue(removed.isNull("removedByCategory"));
        JSONObject content = removed.getJSONObject("content");
        assertTrue(content.getString("markdown").startsWith("Source"));
        assertTrue(content.getString("preview").startsWith("Source"));
        assertEquals(2, new JSONObject(content.getString("richtext")).getJSONArray("document").length());
        assertEquals("live", live.getJSONObject("content").getString("markdown"));
    }

    @Test public void rebuildOnlyUniqueMatchesAndNeverInheritIdentity() throws Exception {
        ThreadRecovery.Plan plan = plan(comment("a"), deleted());
        assertArrayEquals(new long[]{59, 61}, plan.window());
        assertEquals(1, ThreadRecovery.apply(plan, Collections.emptyMap(),
                Arrays.asList(record("a"), record("b")), "Source"));
        JSONObject node = plan.gaps.get(0).tree.getJSONObject("node");
        assertEquals("t1_b", node.getString("id"));
        assertTrue(node.getBoolean("isArchived"));
        assertFalse(node.getBoolean("isSaved"));
        assertFalse(node.toString().contains("original"));
        assertFalse(node.toString().contains("live-media"));
    }

    @Test public void collisionsMissingTemplateAndWrongPostLeavePlaceholder() throws Exception {
        for (ThreadRecovery.Plan plan : Arrays.asList(plan(comment("a"), deleted(), deleted()), plan(deleted()))) {
            assertEquals(0, ThreadRecovery.apply(plan, Collections.emptyMap(),
                    Collections.singletonList(record("b")), "Source"));
        }
        ThreadRecovery.Plan plan = plan(comment("a"), deleted());
        assertEquals(0, ThreadRecovery.apply(plan, Collections.emptyMap(),
                Arrays.asList(record("b"), record("c")), "Source"));
        assertEquals(0, ThreadRecovery.apply(plan, Collections.emptyMap(),
                Collections.singletonList(record("b").put("link_id", "t3_other")), "Source"));
    }

    @Test public void skipTakedownsAndUnusableBodies() throws Exception {
        assertTrue(plan(deleted().put("isAdminTakedown", true),
                deleted().put("removedByCategory", "REDDIT")).gaps.isEmpty());
        ThreadRecovery.Plan plan = plan(comment("a").put("isRemoved", true));
        for (JSONObject record : Arrays.asList(record("a").put("body", "[deleted]"),
                record("a").put("removed_by_category", "reddit"), record("wrong"))) {
            assertEquals(0, ThreadRecovery.apply(plan, Collections.singletonMap("t1_a", record), null, "Source"));
        }
    }
}
