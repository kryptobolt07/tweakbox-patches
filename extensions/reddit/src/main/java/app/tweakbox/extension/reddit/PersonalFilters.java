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
    /** The dropdowns that take several names: Subreddit and Author. Their axis follows {@link #OPTION} in their id. */
    static final int COMMUNITY_AXIS = 2, AUTHOR_AXIS = 3;
    private static final String[] TYPES = {"", "POST", "COMMENT", "TEXT", "IMAGE", "GIF", "VIDEO", "GALLERY", "EMBED", "LINK"};
    private static final String[] RANGES = {"", "day", "week", "month", "year"};
    private static final int MAX_CHOICES = 60;
    /** The picker searches locally, so it can list more communities than a plain dropdown shows. */
    private static final int MAX_COMMUNITIES = 300;
    private final Map<String, Selection> actions = new LinkedHashMap<String, Selection>(128, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Selection> entry) { return size() > 2048; }
    };

    static final class Selection {
        final String pane, type, range, source;
        final java.util.Set<String> communities, authors;
        final long since;

        Selection(String pane, String type, String range, java.util.Collection<String> communities,
                  java.util.Collection<String> authors) {
            this(pane, type, range, communities, authors, "");
        }

        private Selection(String pane, String type, String range, java.util.Collection<String> communities,
                          java.util.Collection<String> authors, String source) {
            this.source = source;
            this.pane = pane;
            this.type = type;
            this.range = range;
            this.communities = names(communities);
            this.authors = names(authors);
            this.since = NativeSearch.minEpochSeconds(range);
        }

        private static java.util.Set<String> names(java.util.Collection<String> from) {
            TreeSet<String> out = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            out.addAll(from);
            return java.util.Collections.unmodifiableSet(out);
        }

        boolean wants(boolean comments) {
            return type.isEmpty() || comments == "COMMENT".equals(type);
        }

        boolean active() {
            return !(source.isEmpty() && type.isEmpty() && range.isEmpty() && communities.isEmpty()
                    && authors.isEmpty());
        }

        boolean archiveOnly() { return "archive".equals(source); }

        boolean matchesSource(JSONObject metadata) {
            return source.isEmpty() || archiveOnly() == (metadata != null && metadata.optBoolean("tbx_archived"));
        }

        boolean matches(ListRecord row) {
            return (since == 0 || row.created >= since)
                    && (type.isEmpty() || type.equals(row.type) || "POST".equals(type) && !"COMMENT".equals(row.type))
                    && (communities.isEmpty() || communities.contains(row.community))
                    && (authors.isEmpty() || authors.contains(row.author));
        }

        Selection change(int axis, String value) {
            if (axis == COMMUNITY_AXIS || axis == AUTHOR_AXIS) {
                return choose(axis, value.isEmpty() ? java.util.Collections.emptySet()
                        : java.util.Collections.singleton(value));
            }
            return new Selection(pane, axis == 0 ? value : type, axis == 1 ? value : range, communities, authors,
                    axis == 4 ? value : source);
        }

        Selection choose(int axis, java.util.Collection<String> names) {
            return new Selection(pane, type, range, axis == COMMUNITY_AXIS ? names : communities,
                    axis == AUTHOR_AXIS ? names : authors, source);
        }

        java.util.Set<String> chosen(int axis) { return axis == COMMUNITY_AXIS ? communities : authors; }
    }

    static final class Choices {
        final TreeSet<String> subs = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        final TreeSet<String> authors = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);

        void add(String sub, String author) {
            if (subs.size() < MAX_COMMUNITIES && sub != null && !sub.isEmpty()) subs.add(sub);
            if (authors.size() < MAX_CHOICES && author != null && !author.isEmpty() && !"[deleted]".equals(author))
                authors.add(author);
        }

        boolean includeSource;
        private int lookahead = 200;

        // Limit work beyond the actual page even when a long list has a single author or community.
        boolean stopAfterPage() { return full() || lookahead-- <= 0; }
        private boolean full() { return subs.size() >= MAX_COMMUNITIES && authors.size() >= MAX_CHOICES; }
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
        return new Selection(pane, "", "", java.util.Collections.emptySet(), java.util.Collections.emptySet());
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
        shown = state;
        names.subs.addAll(state.communities);
        names.authors.addAll(state.authors);
        Map<String, String> communities = new LinkedHashMap<>();
        communities.put("", str("filter_everywhere", "All subreddits"));
        for (String sub : names.subs) communities.put(sub, ArchiveModel.prefixed(sub));
        dropdown(items, template, state, COMMUNITY_AXIS, str("filter_community", "Subreddit"), "", communities);
        Map<String, String> authors = new LinkedHashMap<>();
        authors.put("", str("filter_authors", "All authors"));
        for (String author : names.authors) authors.put(author, author.startsWith("u/") ? author : "u/" + author);
        dropdown(items, template, state, AUTHOR_AXIS, str("filter_author", "Author"), "", authors);
        if (names.includeSource) {
            Map<String, String> sources = new LinkedHashMap<>();
            sources.put("", str("filter_source_all", "All sources"));
            sources.put("reddit", str("filter_reddit", "Reddit only"));
            sources.put("archive", str("filter_activity_archive", "Archived only"));
            dropdown(items, template, state, 4, str("filter_source", "Source"), state.source, sources);
        }
        return items;
    }

    /** The selection behind the dropdowns Reddit shows now, and the handle of each dropdown's "all" choice. */
    private Selection shown;
    private final Map<Integer, String> allHandles = new java.util.HashMap<>();

    /** What the open dropdown has chosen, or null when these dropdowns are not on screen. */
    synchronized java.util.Set<String> chosen(int axis) { return shown == null ? null : shown.chosen(axis); }

    /**
     * Makes the dropdown's first choice stand for these names. Reddit then applies them by its normal path when that
     * choice is sent.
     */
    synchronized boolean prepare(int axis, java.util.Collection<String> names) {
        String handle = allHandles.get(axis);
        if (shown == null || handle == null) return false;
        actions.put(handle, shown.choose(axis, names));
        return true;
    }

    private static String button(Selection state, int axis, String title) {
        java.util.List<String> names = new java.util.ArrayList<>(state.chosen(axis));
        if (names.isEmpty()) return title;
        boolean community = axis == COMMUNITY_AXIS;
        if (names.size() == 1) return (community ? "r/" : "u/") + names.get(0);
        return String.format(java.util.Locale.getDefault(), community ? str("filter_n_communities", "%d subreddits")
                : str("filter_n_authors", "%d authors"), names.size());
    }

    private void dropdown(JSONArray bar, JSONObject template, Selection state, int axis, String title,
                          String selected, Map<String, String> values) throws JSONException {
        if (values.size() < 2) return;
        String id = OPTION + axis;
        boolean many = axis == COMMUNITY_AXIS || axis == AUTHOR_AXIS;
        JSONArray options = new JSONArray(), behaviors = new JSONArray();
        for (Map.Entry<String, String> entry : values.entrySet()) {
            String value = entry.getKey();
            String handle = UUID.randomUUID().toString();
            actions.put(handle, state.change(axis, value));
            if (many && value.isEmpty()) allHandles.put(axis, handle);
            options.put(new JSONObject().put("text", entry.getValue()).put("secondaryText", JSONObject.NULL)
                    .put("isSelected", many ? state.chosen(axis).contains(value)
                            : !selected.isEmpty() && selected.equalsIgnoreCase(value)));
            JSONArray params = new JSONArray().put(new JSONObject().put("key", OPTION).put("value", handle));
            behaviors.put(new JSONObject().put("__typename", "SearchFilterBehavior")
                    .put("id", id + "_" + behaviors.length()).put("pane", state.pane)
                    .put("query", JSONObject.NULL).put("filters", params).put("options", new JSONArray())
                    .put("isAppliedFiltersRemoved", false).put("isAppliedOptionsRemoved", true)
                    .put("navigationType", "REPLACE").put("telemetry", template.opt("telemetry")));
        }
        bar.put(new JSONObject().put("__typename", "SearchDropdown")
                .put("presentation", new JSONObject().put("__typename", "SearchFilterOptionListPresentation")
                        .put("id", id).put("title", title).put("buttonText", many ? button(state, axis, title)
                                : selected.isEmpty() ? title : values.getOrDefault(selected, title))
                        .put("options", options)).put("behaviors", behaviors));
    }
}
