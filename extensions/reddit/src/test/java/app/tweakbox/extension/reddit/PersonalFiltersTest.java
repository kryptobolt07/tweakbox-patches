package app.tweakbox.extension.reddit;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public class PersonalFiltersTest {
    private static final String PANE = PersonalSearch.SAVED;
    private static final long NOW = System.currentTimeMillis() / 1000L;

    private static ListRecord row(String id, String kind, String sub, String author, long seconds, boolean adult) {
        return new ListRecord(id, "t3_x", "Travel", author, sub, kind, "test", seconds, adult);
    }

    @Test public void dropdownActionsRoundTripAndDoNotSendListMembersAsOptions() throws Exception {
        PersonalFilters filters = new PersonalFilters();
        PersonalFilters.Choices choices = new PersonalFilters.Choices();
        choices.add("Trips", "Sam");
        JSONObject nav = new JSONObject().put("behaviors", new JSONArray().put(new JSONObject()
                .put("pane", PANE).put("telemetry", new JSONObject())));
        PersonalFilters.Selection all = filters.read(PANE, null);
        JSONArray bar = filters.bar(nav, all, choices);
        assertEquals(4, bar.length());
        JSONArray actions = bar.getJSONObject(2).getJSONArray("behaviors");
        JSONArray options = actions.getJSONObject(1).getJSONArray("filters");
        assertFalse(options.toString().contains("Trips"));
        PersonalFilters.Selection scoped = filters.read(PANE, options);
        assertEquals("Trips", scoped.community);
        assertEquals("", filters.read(PersonalSearch.HIDDEN, options).community);
        assertEquals("", new PersonalFilters().read(PANE, options).community);
        JSONArray updated = filters.bar(nav, scoped, choices);
        assertTrue(updated.getJSONObject(2).getJSONObject("presentation").getJSONArray("options")
                .getJSONObject(1).getBoolean("isSelected"));
        assertEquals("", filters.read(PANE, updated.getJSONObject(2).getJSONArray("behaviors")
                .getJSONObject(0).getJSONArray("filters")).community);
        assertEquals("Trips", filters.read(PANE, updated.getJSONObject(3).getJSONArray("behaviors")
                .getJSONObject(1).getJSONArray("filters")).community);
    }

    @Test public void archiveIsLocalAndPublicRequestsDropOnlyThePrivateFilter() throws Exception {
        PersonalFilters.Selection all = new PersonalFilters().read(PANE, null);
        PersonalFilters.Selection archive = all.change(4, "archive");
        JSONObject archived = new JSONObject().put("tbx_archived", true);
        assertTrue(archive.archiveOnly());
        assertTrue(archive.matchesSource(archived));
        assertFalse(archive.matchesSource(new JSONObject()));
        assertFalse(all.change(4, "reddit").matchesSource(archived));
        assertFalse(archive.change(4, "").active());
        JSONArray filters = new JSONArray().put(new JSONObject().put("key", "author_names"))
                .put(new JSONObject().put("key", PersonalFilters.OPTION));
        JSONObject payload = new JSONObject().put("variables", new JSONObject().put("filters", filters));
        assertTrue(PersonalFilters.strip(payload));
        assertEquals(1, filters.length());
        assertEquals("author_names", filters.getJSONObject(0).getString("key"));
        assertFalse(PersonalFilters.strip(payload));
    }

    @Test public void privateFiltersPrecedeOffsetAndExcludeIneligibleRows() {
        String owner = "fixture", list = PersonalLists.SAVED;
        PersonalSessionStore.bind(owner);
        try {
            List<ListRecord> rows = Arrays.asList(
                    row("t1_a", "COMMENT", "Trips", "Sam", NOW, false),
                    row("t3_a", "IMAGE", "Trips", "Sam", NOW, false),
                    row("t3_b", "IMAGE", "Trips", "Other", NOW, false),
                    row("t3_c", "IMAGE", "Cats", "Sam", NOW, false),
                    row("t3_d", "IMAGE", "Trips", "Sam", 12, false),
                    row("t3_e", "IMAGE", "Trips", "Sam", NOW, true),
                    row("t3_f", "IMAGE", "Trips", "Sam", NOW, false));
            PersonalSessionStore.store(owner, list, rows, true);
            PersonalFilters.Selection images = new PersonalFilters.Selection(PANE, "IMAGE", "week", "trips", "sam");
            assertTrue(images.wants(false));
            assertFalse(images.wants(true));
            PersonalFilters.Selection comments = images.change(0, "COMMENT");
            assertTrue(comments.wants(true));
            assertFalse(comments.wants(false));
            assertTrue(comments.matches(rows.get(0)));
            assertFalse(images.change(0, "POST").matches(rows.get(0)));
            assertTrue(images.change(0, "POST").matches(rows.get(1)));
            PersonalFilters.Choices names = new PersonalFilters.Choices();
            List<ListRecord> result = PersonalSessionStore.matches(owner, list, new String[]{"travel"}, 1, 10, false, images, names);
            assertEquals(1, result.size());
            assertEquals("t3_f", result.get(0).id);
            assertTrue(names.subs.contains("Cats"));
            assertTrue(PersonalSessionStore.matches(owner, list, new String[]{"miss"}, 0, 10, false, images, null).isEmpty());
            assertTrue(PersonalSessionStore.matches("other", list, null, 0, 10, false, images, null).isEmpty());
        } finally { PersonalSessionStore.bind(null); }
    }
}
