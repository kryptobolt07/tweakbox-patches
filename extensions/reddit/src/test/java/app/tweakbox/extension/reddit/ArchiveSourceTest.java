package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ArchiveSources.*;
import static org.junit.Assert.*;

import okhttp3.HttpUrl;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;

/**
 * PullPush's requests and replies as three open source clients of it document them (sources.md). No reply of the live
 * service has been seen, so these fixtures are built from those clients, not recorded.
 */
public class ArchiveSourceTest {
    private static final ArchiveSource SOURCE = ArchiveSource.PULLPUSH;
    private ArchiveSources net;

    @Before public void setUp() { net = new ArchiveSources(true); }
    @After public void tearDown() { net.close(); }

    private JSONArray ask(String body) {
        SOURCE.reset();
        net.pullpush(url -> body(body));
        return SOURCE.ask(SOURCE.ids(Archive.Kind.POST, Arrays.asList("a")), new int[1]);
    }

    // ---- Requests --------------------------------------------------------------------------------------------------

    @Test public void asksForIds() {
        HttpUrl posts = SOURCE.ids(Archive.Kind.POST, Arrays.asList("a", "b"));
        assertEquals("api.pullpush.io", posts.host());
        assertEquals("/reddit/search/submission/", posts.encodedPath());
        assertEquals("a,b", posts.queryParameter("ids"));
        assertEquals("2", posts.queryParameter("size"));
        assertEquals("/reddit/search/comment/", SOURCE.ids(Archive.Kind.COMMENT, Arrays.asList("a")).encodedPath());
    }

    @Test public void asksForAPageOnOneSideOfATime() {
        HttpUrl older = SOURCE.page(Archive.Kind.COMMENT, "Alex", null, 500, false, 100);
        assertEquals("Alex", older.queryParameter("author"));
        assertNull(older.queryParameter("subreddit"));
        assertEquals("500", older.queryParameter("before"));
        assertNull(older.queryParameter("after"));
        assertEquals("desc", older.queryParameter("sort"));
        assertEquals("created_utc", older.queryParameter("sort_type"));
        assertEquals("100", older.queryParameter("size"));
        assertNull("only the size name both validating clients use", older.queryParameter("limit"));

        HttpUrl newer = SOURCE.page(Archive.Kind.POST, null, "news", 500, true, 25);
        assertEquals("news", newer.queryParameter("subreddit"));
        assertEquals("500", newer.queryParameter("after"));
        assertEquals("asc", newer.queryParameter("sort"));
        HttpUrl first = SOURCE.page(Archive.Kind.POST, null, "news", 0, false, 25);
        assertNull(first.queryParameter("before"));
        assertNull(first.queryParameter("after"));
    }

    @Test public void asksForAThreadByItsBareId() {
        HttpUrl thread = SOURCE.thread("abc", 10, 20, 100);
        assertEquals("/reddit/search/comment/", thread.encodedPath());
        assertEquals("abc", thread.queryParameter("link_id"));
        assertEquals("asc", thread.queryParameter("sort"));
        assertEquals("10", thread.queryParameter("after"));
        assertEquals("20", thread.queryParameter("before"));
        assertNull("it keeps no community records", SOURCE.community("news", null));
    }

    // ---- Replies ---------------------------------------------------------------------------------------------------

    @Test public void readsPlainRowsWithOrWithoutMetadata() throws Exception {
        JSONArray comments = ask("{\"data\":[{\"id\":\"c1\",\"author\":\"alex\",\"body\":\"Hi\",\"created_utc\":1700000000,"
                + "\"score\":3,\"subreddit\":\"news\",\"parent_id\":\"t3_abc\",\"link_id\":\"t3_abc\"}],"
                + "\"metadata\":{\"total_results\":1}}");
        assertEquals("t3_abc", comments.getJSONObject(0).getString("parent_id"));
        assertEquals(1700000000L, comments.getJSONObject(0).getLong("created_utc"));
        assertTrue("neither permalink nor url is needed", comments.getJSONObject(0).isNull("permalink"));
        assertEquals(0, ask("{\"data\":[]}").length());
    }

    @Test public void readsTimesAndIdsInOlderForms() throws Exception {
        JSONArray rows = ask("{\"data\":[{\"id\":\"a\",\"created_utc\":\"1700000000\"},{\"id\":\"b\",\"created_utc\":1.7e9},"
                + "{\"id\":\"c\",\"created_utc\":1700000000.0,\"link_id\":\"abc\",\"parent_id\":\"abc\",\"subreddit_id\":\"2qh1i\"},"
                + "{\"id\":\"d\",\"created_utc\":1700000000,\"link_id\":\"t3_abc\",\"parent_id\":\"c1\"},"
                + "{\"id\":\"e\",\"created_utc\":1700000000,\"link_id\":\"t3_abc\",\"parent_id\":36},"
                + "{\"id\":\"f\",\"created_utc\":1700000000,\"link_id\":\"t3_abc\",\"parent_id\":null}]}");
        for (int i = 0; i < rows.length(); i++) assertEquals(1700000000L, rows.getJSONObject(i).getLong("created_utc"));
        assertEquals("t3_abc", rows.getJSONObject(2).getString("link_id"));
        assertEquals("t3_abc", rows.getJSONObject(2).getString("parent_id"));
        assertEquals("t5_2qh1i", rows.getJSONObject(2).getString("subreddit_id"));
        assertEquals("t1_c1", rows.getJSONObject(3).getString("parent_id"));
        assertEquals("t1_10", rows.getJSONObject(4).getString("parent_id"));
        assertTrue(rows.getJSONObject(5).isNull("parent_id"));
    }

    @Test public void anUnusableRowKeepsItsPlaceButIsNeverShown() throws Exception {
        JSONArray rows = ask("{\"data\":[{\"id\":\"a\",\"created_utc\":5},{\"author\":\"x\",\"created_utc\":5},"
                + "{\"id\":\"b\"},{\"id\":\"c\",\"created_utc\":\"soon\"},7,null]}");
        assertEquals(6, rows.length());
        assertNotNull(rows.optJSONObject(0));
        for (int i = 1; i < 6; i++) assertNull(rows.optJSONObject(i));
        Archive.Records page = Archive.Records.of(rows, 6, 0, false);
        assertTrue(page.full());
        assertEquals(1, page.size());
    }

    @Test public void anErrorOrAnotherShapeIsNoAnswer() {
        assertNull(ask("{\"error\":\"Too busy\"}"));
        assertNull(ask("{\"data\":[],\"error\":\"Too busy\"}"));
        assertFalse(SOURCE.working());
        assertNull(ask("{\"data\":null}"));
        assertNull(ask("{\"detail\":\"Not found\"}"));
        assertNull(ask("<html>Just a moment</html>"));
        assertNotNull(ask("{\"data\":[],\"error\":null}"));
        assertTrue(SOURCE.working());
    }

    // ---- When it is left alone -------------------------------------------------------------------------------------

    private JSONArray ask() { return SOURCE.ask(SOURCE.ids(Archive.Kind.POST, Arrays.asList("a")), new int[1]); }

    @Test public void oneTimeoutPausesItForAMinute() {
        assertNull(ask());
        long now = System.currentTimeMillis();
        assertTrue(SOURCE.down(now));
        assertTrue(SOURCE.down(now + 55_000));
        assertFalse(SOURCE.down(now + 61_000));
        assertNull(ask());
        assertEquals("not asked while paused", 1, net.pullpush.size());
        SOURCE.probe();
        assertNull(ask());
        assertEquals("a retry the user asked for goes through", 2, net.pullpush.size());
        assertTrue("and one more failure pauses it again", SOURCE.down(System.currentTimeMillis()));
    }

    @Test public void aRateLimitHoldsEvenForARetry() {
        net.pullpush(url -> new ArchiveSource.Reply(429, null, null, "120"));
        assertNull(ask());
        long now = System.currentTimeMillis();
        assertTrue(SOURCE.coolingDown(now + 100_000));
        assertFalse(SOURCE.coolingDown(now + 121_000));
        SOURCE.probe();
        assertNull(ask());
        assertEquals(1, net.pullpush.size());
        assertFalse("the other archive is not held back", ArchiveSource.ARCTIC.coolingDown(now));
    }

    @Test public void staysUnderItsRequestsPerMinute() {
        for (int i = 0; i < 14; i++) assertTrue(SOURCE.turn(1_000_000 + i) >= 0);
        assertEquals(-1, SOURCE.turn(1_000_100));
        assertTrue(SOURCE.turn(1_000_000 + 60_000) >= 0);
        for (int i = 0; i < 50; i++) assertTrue(ArchiveSource.ARCTIC.turn(1_000_000 + i) >= 0);
    }

    @Test public void workingAgainClearsThePause() throws Exception {
        assertNull(ask());
        SOURCE.probe();
        net.pullpush(url -> ok(row("a", 5)));
        assertEquals(1, ask().length());
        assertTrue(SOURCE.working());
        assertFalse(SOURCE.down(System.currentTimeMillis()));
    }

    @Test public void theFirstArchiveStillPausesAfterTwo() {
        long now = 1_000_000;
        ArchiveSource.ARCTIC.answered(false, now);
        assertFalse(ArchiveSource.ARCTIC.down(now));
        ArchiveSource.ARCTIC.answered(false, now);
        assertTrue(ArchiveSource.ARCTIC.down(now + 29_000));
        assertFalse(ArchiveSource.ARCTIC.down(now + 30_000));
    }
}
