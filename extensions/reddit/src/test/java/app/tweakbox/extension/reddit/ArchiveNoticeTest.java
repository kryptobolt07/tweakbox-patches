package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ArchiveSources.*;
import static org.junit.Assert.*;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;

/** Which pages say that an archive is down, and what they say. */
public class ArchiveNoticeTest {
    private static final String POSTS = ActivityRecovery.POSTS;
    private ArchiveSources net;

    @Before public void setUp() {
        net = new ArchiveSources(false);
        ArchiveNotice.begin(POSTS, "alex");
    }
    @After public void tearDown() { net.close(); }

    private static Exception outage() { return new java.util.concurrent.ExecutionException(new ArchiveNotice.Outage()); }

    @Test public void saysWhichArchivesAreSilent() throws Exception {
        Archive.session().page(Archive.Kind.POST, "alex", null, 0);
        assertEquals(ArchiveNotice.State.OFFER, ArchiveNotice.state());

        ExtraFeatures.set(null, ExtraFeatures.PULLPUSH, true);
        Archive.session().page(Archive.Kind.POST, "alex", null, 0);
        assertEquals(ArchiveNotice.State.BOTH, ArchiveNotice.state());

        net.settle();
        net.pullpush(url -> ok());
        assertNull(Archive.session().page(Archive.Kind.POST, "alex", null, 0));
        assertEquals(ArchiveNotice.State.NOTHING, ArchiveNotice.state());
    }

    @Test public void anOutageOnAnEmptyPageGetsTheWholeNotice() {
        ArchiveNotice.failed(POSTS, "Alex", false, outage());
        assertEquals(ArchiveNotice.State.OFFER, ArchiveNotice.shown(POSTS, "alex"));
        assertFalse(ArchiveNotice.quiet(POSTS, "alex"));
        assertNull("another feed", ArchiveNotice.shown(POSTS, "sam"));
        assertNull("the other tab", ArchiveNotice.shown(ProfileRecovery.COMMENTS, "alex"));
    }

    @Test public void rowsOnScreenGetOneLine() {
        ArchiveNotice.failed(POSTS, "alex", true, outage());
        assertTrue(ArchiveNotice.quiet(POSTS, "alex"));
    }

    @Test public void aLiveProfileReadToItsEndGetsNothing() {
        ArchiveNotice.failed(POSTS, "alex", true, new IOException(new ActivityRecovery.Unavailable(true)));
        assertNull(ArchiveNotice.shown(POSTS, "alex"));
        ArchiveNotice.failed(POSTS, "alex", false, new IOException("Reddit failed"));
        assertNull("not the archive's fault", ArchiveNotice.shown(POSTS, "alex"));
        ArchiveNotice.failed(POSTS, "alex", false, new IOException(new ActivityRecovery.Unavailable(true)));
        assertNotNull("a filter left nothing else", ArchiveNotice.shown(POSTS, "alex"));
    }

    @Test public void theNextReadClearsIt() {
        ArchiveNotice.failed(POSTS, "alex", false, outage());
        ArchiveNotice.begin(POSTS, "Alex");
        assertNull(ArchiveNotice.shown(POSTS, "alex"));
    }

    @Test public void aRecoveredArchiveFillsThePageAgain() throws Exception {
        Archive archive = Archive.session();
        assertNull(archive.page(Archive.Kind.POST, "alex", null, 0));
        net.arctic(url -> ok(row("a", 10)));
        Archive.probe();
        assertEquals(1, archive.page(Archive.Kind.POST, "alex", null, 0).size());
        assertTrue(ArchiveSource.ARCTIC.working());
    }

    @Test public void aPostTheFirstArchiveDoesNotHaveIsNoOutage() throws Exception {
        ExtraFeatures.set(null, ExtraFeatures.PULLPUSH, true);
        net.arctic(url -> ok());
        assertTrue(Archive.session().byIds(Archive.Kind.POST, java.util.Collections.singletonList("t3_a")).isEmpty());
        assertFalse("PullPush was silent", Archive.session().answered(Archive.Kind.POST, "t3_a"));
        ArchiveNotice.post("t3_a", true);
        assertNull("Arctic Shift did answer", ArchiveNotice.lost());
    }

    @Test public void aLostPostIsNamedOnlyOnItsOwnPage() {
        Archive.session().page(Archive.Kind.POST, "alex", null, 0);
        ArchiveNotice.post("t3_a", true);
        assertEquals("t3_a", ArchiveNotice.lost());
        ArchiveNotice.opening("t3_a");
        assertEquals("t3_a", ArchiveNotice.lost());
        ArchiveNotice.opening("t3_b");
        assertNull(ArchiveNotice.lost());
        ArchiveNotice.post("t3_a", true);
        ArchiveNotice.post("t3_a", false);
        assertNull(ArchiveNotice.lost());
    }

    @Test public void onlyCommunityAndProfileFeedsAreExplained() {
        assertEquals(ActivityRecovery.FEED, ArchiveNotice.operation("SUBREDDIT"));
        assertEquals(POSTS, ArchiveNotice.operation("SUBMITTED_POSTS"));
        assertEquals(ProfileRecovery.COMMENTS, ArchiveNotice.operation("SUBMITTED_COMMENTS"));
        assertNull(ArchiveNotice.operation("HOME"));
        assertNull(ArchiveNotice.operation("SAVED_POSTS"));
        assertNull(ArchiveNotice.operation(null));
    }

    // ---- A filter choice empties the feed --------------------------------------------------------------------------

    private static boolean emptied(String key, ActivityFilters.State state) {
        ActivityFilters.askStartOver(key, state);
        return ActivityFilters.startsOver("SORT_CHANGE");
    }

    @Test public void onlyADifferentChoiceEmptiesAFeed() {
        ActivityFilters.State state = new ActivityFilters.State();
        assertFalse("nothing chosen", emptied("u/alex", state));
        state.activity = ActivityFilters.ActivityMode.ARCHIVE;
        assertTrue(emptied("u/alex", state));
        assertFalse("the same again", emptied("u/alex", state));
        state.sort = "TOP";
        assertFalse("Reddit's own sort", emptied("u/alex", state));
        state.activity = ActivityFilters.ActivityMode.ALL;
        assertTrue("back to everything", emptied("u/alex", state));
    }

    @Test public void onlyProfilesAndCommunitiesAndOnlyThatReload() {
        for (String key : new String[]{"u/alex", "r/news", "c/u/alex"}) {
            ActivityFilters.State state = new ActivityFilters.State();
            state.oldestFirst = true;
            ActivityFilters.askStartOver(key, state);
            assertFalse("a pull to refresh keeps the rows", ActivityFilters.startsOver("PULL_TO_REFRESH"));
            assertTrue(key, ActivityFilters.startsOver("SORT_CHANGE"));
            assertFalse("once", ActivityFilters.startsOver("SORT_CHANGE"));
        }
        ActivityFilters.State state = new ActivityFilters.State();
        state.oldestFirst = true;
        assertFalse(emptied("l/me/saved", state));
        assertFalse(emptied("l/me/history", state));
    }

    @Test public void aTextPostsPreviewHasItsDate() throws Exception {
        JSONObject node = new JSONObject().put("__typename", "PostPreviewComponent").put("id", "t3_a")
                .put("post", new JSONObject().put("createdAt", "2025-01-01T00:00:00.000000+0000"));
        assertEquals(1735689600L, ActivityRows.edgeTime(node, false));
        ActivityFilters.State day = new ActivityFilters.State();
        day.date = ActivityFilters.DateRange.values()[1];
        assertFalse("an old post under a date filter", ActivityMatching.matchesNode(day, node, false, true, null));
    }
}
