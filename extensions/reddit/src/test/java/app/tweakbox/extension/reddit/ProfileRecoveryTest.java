package app.tweakbox.extension.reddit;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

public class ProfileRecoveryTest {
    private static JSONObject row(int index) throws Exception {
        return new JSONObject().put("id", "c" + index).put("author", "author").put("link_id", "t3_123")
                .put("body", "body").put("subreddit", "community").put("created_utc", 500 - index);
    }

    @Test public void requireExplicitEmptyConnection() throws Exception {
        JSONObject comments = new JSONObject();
        JSONObject person = new JSONObject().put("__typename", "Redditor").put("comments", comments);
        JSONObject reply = new JSONObject().put("data", new JSONObject().put("redditorInfoByName", person));
        assertNull(ProfileRecovery.emptyConnection(reply));
        JSONArray edges = new JSONArray();
        comments.put("edges", edges);
        assertSame(comments, ProfileRecovery.emptyConnection(reply));
        edges.put(new JSONObject());
        assertNull(ProfileRecovery.emptyConnection(reply));
        assertNull(ProfileRecovery.username(new JSONObject().put("name", "u/bad/path")));
    }

    @Test public void profilePageIsMarkedAndAdvances() throws Exception {
        JSONObject connection = new JSONObject();
        List<JSONObject> records = new ArrayList<>();
        for (int i = 0; i < Archive.PAGE; i++) records.add(row(i));
        assertEquals(Archive.PAGE, ProfileRecovery.fill(connection, records, "Source", "Author", 0));
        ProfileRecovery.bindCursor(connection, "t2_user");
        JSONObject page = connection.getJSONObject("pageInfo");
        assertTrue(page.getBoolean("hasNextPage"));
        JSONObject vars = new JSONObject().put("name", "u/Author").put("after", page.getString("endCursor"));
        assertEquals("Author", ProfileRecovery.username(vars));
        assertEquals(501 - Archive.PAGE, ProfileRecovery.archiveBefore(vars));
        JSONObject node = connection.getJSONArray("edges").getJSONObject(0).getJSONObject("node");
        assertTrue(node.getJSONObject("content").getString("preview").startsWith("Source"));
        assertEquals("t3_123", node.getJSONObject("postInfo").getString("id"));
    }

    @Test public void discardUnrelatedOrRestrictedRecordsAndStaleSessions() throws Exception {
        JSONObject connection = new JSONObject();
        assertEquals(0, ProfileRecovery.fill(connection, Arrays.asList(row(0), row(3).put("author", "other"),
                row(4).put("removed_by_category", "reddit"), row(5).put("body", "[removed]")), "Source", "author", 499));
        assertFalse(connection.getJSONObject("pageInfo").getBoolean("hasNextPage"));
        Archive first = Archive.session();
        assertTrue(first.remember("t2_user", "Author"));
        assertTrue(first.validCursor("t2_user", "author"));
        assertFalse(first.validCursor("t2_user", "other"));
        Archive.clear();
        assertFalse(Archive.session().validCursor("t2_user", "author"));
    }

    @Test public void diagnosticsOmitContent() throws Exception {
        String shape = ReplyShape.of(row(1));
        assertFalse(shape.contains("community"));
        assertFalse(shape.contains("t3_123"));
        assertFalse(shape.contains("499"));
    }
}
