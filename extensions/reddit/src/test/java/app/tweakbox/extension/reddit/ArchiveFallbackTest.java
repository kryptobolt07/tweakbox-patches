package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ArchiveSources.*;
import static org.junit.Assert.*;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Which archive is asked, when the second one is, and what may be remembered. */
public class ArchiveFallbackTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private ArchiveSources net;

    @Before public void setUp() { net = new ArchiveSources(true); }
    @After public void tearDown() throws Exception {
        disk(null);
        net.close();
    }

    private static Archive archive() { return Archive.session(); }

    private static List<String> ids(List<JSONObject> rows) {
        List<String> ids = new ArrayList<>();
        for (JSONObject row : rows) ids.add(row.optString("id"));
        return ids;
    }

    private static List<JSONObject> posts(long before) { return archive().page(Archive.Kind.POST, "alex", null, before); }

    // ---- Order and reasons -----------------------------------------------------------------------------------------

    @Test public void theFirstArchiveAloneAnswersAnOrdinaryPage() throws Exception {
        net.arctic(url -> ok(row("a", 20), row("b", 10)));
        assertEquals(Arrays.asList("a", "b"), ids(posts(0)));
        assertEquals(1, net.arctic.size());
        assertEquals(0, net.pullpush.size());
    }

    @Test public void aServerErrorAsksTheSecond() throws Exception {
        net.pullpush(url -> ok(row("a", 20)));
        assertEquals(Collections.singletonList("a"), ids(posts(0)));
        assertFalse("the first one comes first", net.arctic.isEmpty());
        assertEquals(1, net.pullpush.size());
    }

    @Test public void aTimeoutARateLimitAndAPauseAskTheSecond() throws Exception {
        net.pullpush(url -> ok(row("a", 20)));
        net.arctic(url -> silent());
        assertEquals(1, posts(0).size());

        net.settle();
        net.arctic(url -> new ArchiveSource.Reply(429, null, null, "60"));
        assertEquals(1, posts(50).size());
        int asked = net.arctic.size();
        assertTrue(ArchiveSource.ARCTIC.coolingDown(System.currentTimeMillis()));
        assertFalse("PullPush may still be asked", Archive.coolingDown());
        assertEquals(1, posts(60).size());
        assertEquals("not asked during its pause", asked, net.arctic.size());
    }

    @Test public void onlyTheIdsTheFirstLacksGoToTheSecond() throws Exception {
        net.arctic(url -> ok(row("a", 20)));
        net.pullpush(url -> ok(row("b", 10)));
        Map<String, JSONObject> found = archive().byIds(Archive.Kind.COMMENT, Arrays.asList("t1_a", "t1_b"));
        assertEquals(new java.util.HashSet<>(Arrays.asList("t1_a", "t1_b")), found.keySet());
        assertEquals("b", net.pullpush.get(0).queryParameter("ids"));
    }

    @Test public void anEmptyFirstPageAndAnEmptyThreadAskTheSecond() throws Exception {
        net.arctic(url -> ok());
        net.pullpush(url -> ok(row("a", 20)));
        assertEquals(Collections.singletonList("a"), ids(posts(0)));
        assertEquals(Collections.singletonList("a"), ids(archive().thread("t3_post", 2)));
        assertEquals(2, net.pullpush.size());
        assertEquals("post", net.pullpush.get(1).queryParameter("link_id"));
    }

    @Test public void switchedOffMeansNoRequest() throws Exception {
        ExtraFeatures.set(null, ExtraFeatures.PULLPUSH, false);
        assertNull(posts(0));
        assertTrue(archive().byIds(Archive.Kind.POST, Collections.singletonList("a")).isEmpty());
        assertNull(archive().thread("post", 1));
        net.settle();
        net.arctic(url -> ok());
        assertTrue(archive().page(Archive.Kind.POST, null, "news", 0).isEmpty());
        assertEquals(0, net.pullpush.size());

        ExtraFeatures.set(null, ExtraFeatures.PULLPUSH, true);
        ExtraFeatures.set(null, ExtraFeatures.ARCHIVE, false);
        assertFalse("does nothing without the archive switch", ArchiveSource.PULLPUSH.enabled());
        assertTrue(Archive.sources().isEmpty());
        archive().byIds(Archive.Kind.POST, Collections.singletonList("c"));
        assertEquals(0, net.pullpush.size());
    }

    @Test public void theSecondOneIsOffUntilAsked() {
        assertFalse(ExtraFeatures.startsOn(ExtraFeatures.PULLPUSH));
        assertEquals(ExtraFeatures.ARCHIVE, SettingsNeed.neededBy(ExtraFeatures.PULLPUSH));
    }

    // ---- Missing or unavailable ------------------------------------------------------------------------------------

    @Test public void missingIsOnlyRememberedWhenEveryoneAnswered() throws Exception {
        net.pullpush(url -> ok());
        assertTrue(archive().byIds(Archive.Kind.COMMENT, Collections.singletonList("a")).isEmpty());
        assertFalse("the first one never spoke", archive().answered(Archive.Kind.COMMENT, "t1_a"));

        net.settle();
        net.arctic(url -> ok());
        net.pullpush(url -> silent());
        archive().byIds(Archive.Kind.COMMENT, Collections.singletonList("b"));
        assertFalse("the second one never spoke", archive().answered(Archive.Kind.COMMENT, "t1_b"));

        net.settle();
        net.pullpush(url -> ok());
        archive().byIds(Archive.Kind.COMMENT, Collections.singletonList("c"));
        assertTrue(archive().answered(Archive.Kind.COMMENT, "t1_c"));
        int asked = net.arctic.size();
        archive().byIds(Archive.Kind.COMMENT, Collections.singletonList("c"));
        assertEquals("not asked again", asked, net.arctic.size());
    }

    @Test public void turningTheSecondOnReopensWhatNobodyHad() throws Exception {
        ExtraFeatures.set(null, ExtraFeatures.PULLPUSH, false);
        net.arctic(url -> ok());
        archive().byIds(Archive.Kind.COMMENT, Collections.singletonList("a"));
        assertTrue(archive().answered(Archive.Kind.COMMENT, "t1_a"));
        ExtraFeatures.set(null, ExtraFeatures.PULLPUSH, true);
        assertFalse(archive().answered(Archive.Kind.COMMENT, "t1_a"));
        net.pullpush(url -> ok(row("a", 10)));
        assertEquals(1, archive().byIds(Archive.Kind.COMMENT, Collections.singletonList("a")).size());
    }

    @Test public void nothingFromTheSecondDoesNotMeanEmptyWhileTheFirstIsSilent() throws Exception {
        net.pullpush(url -> ok());
        assertNull(posts(0));
        assertNull(archive().thread("post", 1));

        net.settle();
        net.arctic(url -> ok());
        net.pullpush(url -> silent());
        List<JSONObject> rows = posts(5);
        assertTrue(rows.isEmpty());
        assertFalse("asked again next time", ((Archive.Rows) rows).settled);
    }

    @Test public void aFailureLeavesNothingOnDisk() throws Exception {
        java.io.File folder = temporary.newFolder("store");
        disk(new ArchiveStore(folder, "owner-"));
        net.pullpush(url -> ok());
        archive().byIds(Archive.Kind.POST, Collections.singletonList("a"));
        assertNull(posts(0));
        for (okhttp3.HttpUrl asked : net.arctic) {
            assertNull(new ArchiveStore(folder, "owner-").read(asked.toString(), System.currentTimeMillis()));
        }

        // A new session finds the second archive's empty answer on disk, and still asks the first.
        Archive.session().reconsider();
        net.settle();
        net.arctic(url -> ok(row("a", 10)));
        assertEquals(1, archive().byIds(Archive.Kind.POST, Collections.singletonList("a")).size());
        assertEquals(Collections.singletonList("a"), ids(posts(0)));
    }

    @Test public void aPostFromTheSecondIsServedFromDisk() throws Exception {
        disk(new ArchiveStore(temporary.newFolder("pages"), "owner-"));
        net.pullpush(url -> ok(row("a", 10)));
        assertEquals(1, posts(0).size());
        int asked = net.pullpush.size();
        archive().reconsider();
        assertEquals("Title a", archive().byIds(Archive.Kind.POST, Collections.singletonList("a")).get("t3_a").getString("title"));
        assertEquals(asked, net.pullpush.size());
    }

    /** An account's own store, which only exists once Reddit named the account. */
    private static void disk(ArchiveStore store) throws Exception {
        for (Object[] field : new Object[][]{{"owner", store == null ? null : "owner-"}, {"store", store}}) {
            Field target = Archive.class.getDeclaredField((String) field[0]);
            target.setAccessible(true);
            target.set(null, field[1]);
        }
    }

    // ---- Paging across a change ------------------------------------------------------------------------------------

    /** Reads a whole profile, with {@code change} called before each page. */
    private static List<String> readAll(java.util.function.IntConsumer change) {
        List<String> all = new ArrayList<>();
        long boundary = 0;
        for (int page = 0; page < 20; page++) {
            change.accept(page);
            Archive.Records rows = (Archive.Records) posts(boundary);
            assertNotNull("page " + page, rows);
            all.addAll(ids(rows));
            if (!rows.full()) return all;
            boundary = rows.stream().mapToLong(row -> row.optLong("created_utc")).min().getAsLong();
        }
        throw new AssertionError("never ended");
    }

    @Test public void noRowIsLostOrRepeatedWhenTheSourceChanges() throws Exception {
        List<JSONObject> rows = new ArrayList<>();
        List<String> expected = new ArrayList<>();
        // Three rows share each second, so page ends fall inside one.
        for (int i = 0; i < 340; i++) rows.add(row(Integer.toString(i + 40, 36), 100_000 - i / 3));
        for (JSONObject row : rows) expected.add(row.getString("id"));
        net.pullpush(serving(rows));
        for (int start = 0; start < 2; start++) {
            final int odd = start;
            Archive.clear();
            List<String> read = readAll(page -> {
                net.settle();
                net.arctic(page % 2 == odd ? serving(rows) : url -> down());
            });
            assertEquals("no row twice", read.size(), new java.util.HashSet<>(read).size());
            Collections.sort(read);
            List<String> sorted = new ArrayList<>(expected);
            Collections.sort(sorted);
            assertEquals(sorted, read);
        }
    }

    @Test public void onePageComesFromOneSource() throws Exception {
        net.arctic(url -> ok(row("a", 20)));
        net.pullpush(url -> ok(row("b", 10)));
        Archive.Records rows = (Archive.Records) posts(0);
        assertEquals(Collections.singletonList("a"), ids(rows));
        assertFalse(rows.full());
    }

    @Test public void aThreadReadsOnFromTheOtherSourceWithoutAGap() throws Exception {
        List<JSONObject> rows = new ArrayList<>();
        for (int i = 0; i < 150; i++) rows.add(row(Integer.toString(i + 40, 36), 1000 + i / 2));
        net.arctic(serving(rows));
        List<JSONObject> first = archive().threadFrom("post", 0, 1);
        assertFalse(((Archive.ThreadRecords) first).complete);
        net.arctic(url -> down());
        net.pullpush(serving(rows));
        long last = first.get(first.size() - 1).getLong("created_utc");
        List<JSONObject> second = archive().threadFrom("post", last, 2);
        assertTrue(((Archive.ThreadRecords) second).complete);
        assertFalse(((Archive.ThreadRecords) second).settled);
        java.util.Set<String> all = new java.util.HashSet<>(ids(first));
        all.addAll(ids(second));
        assertEquals(150, all.size());
    }

    @Test public void aRecoveredFirstArchiveTakesOverAgain() throws Exception {
        net.pullpush(url -> ok(row("b", 10)));
        assertEquals(Collections.singletonList("b"), ids(posts(0)));
        net.settle();
        net.arctic(url -> ok(row("a", 20)));
        int asked = net.pullpush.size();
        assertEquals(Collections.singletonList("a"), ids(posts(0)));
        assertEquals(asked, net.pullpush.size());
    }
}
