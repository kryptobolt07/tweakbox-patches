package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ActivityFilters.str;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;

/** One private search session. Only opaque handles, never list members, go in filter state. */
final class PersonalFilters {
    static final String OPTION = "tbx_list_filter";
    private static final String[] TYPES = {"", "POST", "COMMENT", "TEXT", "IMAGE", "GIF", "VIDEO", "GALLERY", "EMBED", "LINK"};
    private static final String[] RANGES = {"", "day", "week", "month", "year"};
    private static final int MAX_CHOICES = 60;
    private final Map<String, Selection> actions = new LinkedHashMap<String, Selection>(128, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Selection> entry) { return size() > 2048; }
    };

    static final class Selection {
        final String pane, type, range, community, author, source;
        final long since;

        Selection(String pane, String type, String range, String community, String author) {
            this(pane, type, range, community, author, "");
        }

        private Selection(String pane, String type, String range, String community, String author, String source) {
            this.source = source;
            this.pane = pane;
            this.type = type;
            this.range = range;
            this.community = community;
            this.author = author;
            this.since = NativeSearch.minEpochSeconds(range);
        }

        boolean wants(boolean comments) {
            return type.isEmpty() || comments == "COMMENT".equals(type);
        }

        boolean active() {
            return !(source.isEmpty() && type.isEmpty() && range.isEmpty() && community.isEmpty() && author.isEmpty());
        }

        boolean archiveOnly() { return "archive".equals(source); }

        boolean matchesSource(JSONObject metadata) {
            return source.isEmpty() || archiveOnly() == (metadata != null && metadata.optBoolean("tbx_archived"));
        }

        boolean matches(ListRecord row) {
            return (since == 0 || row.created >= since)
                    && (type.isEmpty() || type.equals(row.type) || "POST".equals(type) && !"COMMENT".equals(row.type))
                    && (community.isEmpty() || community.equalsIgnoreCase(row.community))
                    && (author.isEmpty() || author.equalsIgnoreCase(row.author));
        }

        Selection change(int axis, String value) {
            return new Selection(pane, axis == 0 ? value : type, axis == 1 ? value : range,
                    axis == 2 ? value : community, axis == 3 ? value : author, axis == 4 ? value : source);
        }
    }

    static final class Choices {
        final TreeSet<String> subs = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        final TreeSet<String> authors = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);

        void add(String sub, String author) {
            if (subs.size() < MAX_CHOICES && sub != null && !sub.isEmpty()) subs.add(sub);
            if (authors.size() < MAX_CHOICES && author != null && !author.isEmpty() && !"[deleted]".equals(author))
                authors.add(author);
        }

        boolean includeSource;
        private int lookahead = 200;

        // Limit work beyond the actual page even when a long list has a single author or community.
        boolean stopAfterPage() { return full() || lookahead-- <= 0; }
        private boolean full() { return subs.size() >= MAX_CHOICES && authors.size() >= MAX_CHOICES; }
    }

    static boolean strip(JSONObject payload) {
        JSONObject vars = payload == null ? null : payload.optJSONObject("variables");
        JSONArray filters = vars == null ? null : vars.optJSONArray("filters");
        boolean changed = false;
        for (int i = filters == null ? -1 : filters.length() - 1; i >= 0; i--) {
            JSONObject entry = filters.optJSONObject(i);
            if (entry != null && OPTION.equals(entry.optString("key"))) {
                filters.remove(i);
                changed = true;
            }
        }
        return changed;
    }

    synchronized Selection read(String pane, JSONArray filters) {
        for (int i = 0; filters != null && i < filters.length(); i++) {
            JSONObject option = filters.optJSONObject(i);
            if (option == null || !OPTION.equals(option.optString("key"))) continue;
            Selection found = actions.get(option.optString("value"));
            if (found != null && pane.equals(found.pane)) return found;
        }
        return new Selection(pane, "", "", "", "");
    }

    synchronized JSONArray bar(JSONObject navigation, Selection state, Choices names) throws JSONException {
        JSONArray items = new JSONArray();
        JSONArray behaviors = navigation.optJSONArray("behaviors");
        JSONObject template = null;
        for (int i = 0; behaviors != null && i < behaviors.length(); i++) {
            JSONObject item = behaviors.optJSONObject(i);
            if (item != null && state.pane.equals(item.optString("pane"))) {
                template = item;
                break;
            }
        }
        if (template == null) return items;
        boolean saved = PersonalSearch.SAVED.equals(state.pane);
        Map<String, String> types = new LinkedHashMap<>();
        String[] labels = {"All types", "Posts", "Comments", "Text", "Image", "GIF", "Video", "Gallery", "Embedded media", "Link"};
        for (int i = 0; i < TYPES.length; i++) {
            if (!saved && (i == 1 || i == 2)) continue;
            String key = TYPES[i].isEmpty() ? "all" : TYPES[i].toLowerCase(java.util.Locale.ROOT);
            types.put(TYPES[i], str("filter_type_" + key, labels[i]));
        }
        dropdown(items, template, state, 0, str("filter_post_type", "Post type"), state.type, types);
        Map<String, String> dates = new LinkedHashMap<>();
        String[] dateLabels = {"Any time", "Past 24 hours", "Past week", "Past month", "Past year"};
        for (int i = 0; i < RANGES.length; i++)
            dates.put(RANGES[i], str("filter_date_" + (i == 0 ? "any" : RANGES[i]), dateLabels[i]));
        dropdown(items, template, state, 1, str("filter_date", "Date"), state.range, dates);
        if (!state.community.isEmpty()) names.subs.add(state.community);
        if (!state.author.isEmpty()) names.authors.add(state.author);
        Map<String, String> communities = new LinkedHashMap<>();
        communities.put("", str("filter_everywhere", "All subreddits"));
        for (String sub : names.subs) communities.put(sub, ArchiveModel.prefixed(sub));
        dropdown(items, template, state, 2, str("filter_community", "Subreddit"), state.community, communities);
        Map<String, String> authors = new LinkedHashMap<>();
        authors.put("", str("filter_authors", "All authors"));
        for (String author : names.authors) authors.put(author, author.startsWith("u/") ? author : "u/" + author);
        dropdown(items, template, state, 3, str("filter_author", "Author"), state.author, authors);
        if (names.includeSource) {
            Map<String, String> sources = new LinkedHashMap<>();
            sources.put("", str("filter_source_all", "All sources"));
            sources.put("reddit", str("filter_reddit", "Reddit only"));
            sources.put("archive", str("filter_activity_archive", "Archived only"));
            dropdown(items, template, state, 4, str("filter_source", "Source"), state.source, sources);
        }
        return items;
    }

    private void dropdown(JSONArray bar, JSONObject template, Selection state, int axis, String title,
                          String selected, Map<String, String> values) throws JSONException {
        if (values.size() < 2) return;
        String id = OPTION + axis;
        JSONArray options = new JSONArray(), behaviors = new JSONArray();
        for (Map.Entry<String, String> entry : values.entrySet()) {
            String value = entry.getKey();
            String handle = UUID.randomUUID().toString();
            actions.put(handle, state.change(axis, value));
            options.put(new JSONObject().put("text", entry.getValue()).put("secondaryText", JSONObject.NULL)
                    .put("isSelected", !selected.isEmpty() && selected.equalsIgnoreCase(value)));
            JSONArray params = new JSONArray().put(new JSONObject().put("key", OPTION).put("value", handle));
            behaviors.put(new JSONObject().put("__typename", "SearchFilterBehavior")
                    .put("id", id + "_" + behaviors.length()).put("pane", state.pane)
                    .put("query", JSONObject.NULL).put("filters", params).put("options", new JSONArray())
                    .put("isAppliedFiltersRemoved", false).put("isAppliedOptionsRemoved", true)
                    .put("navigationType", "REPLACE").put("telemetry", template.opt("telemetry")));
        }
        bar.put(new JSONObject().put("__typename", "SearchDropdown")
                .put("presentation", new JSONObject().put("__typename", "SearchFilterOptionListPresentation")
                        .put("id", id).put("title", title).put("buttonText", selected.isEmpty() ? title : values.getOrDefault(selected, title))
                        .put("options", options)).put("behaviors", behaviors));
    }
}
