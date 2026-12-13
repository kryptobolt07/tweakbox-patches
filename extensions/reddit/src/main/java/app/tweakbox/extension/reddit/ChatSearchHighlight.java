package app.tweakbox.extension.reddit;

import android.content.Context;
import android.graphics.Color;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;

import java.util.IdentityHashMap;
import java.util.Set;

/** One observable for visible Compose bubbles. Keep cached annotations only during navigation. */
public final class ChatSearchHighlight {
    private static Object state;
    private static Active active;

    private ChatSearchHighlight() {}

    private static final class Active {
        final String term;
        final String selected;
        final int normal, strong;
        final Set<String> ids;
        final IdentityHashMap<Object, Object> cache = new IdentityHashMap<>();

        Active(Context context, String query, Set<String> ids, String selected) {
            this.term = ChatSearchIndex.fold(query);
            this.ids = ids;
            this.selected = selected;
            normal = color(context, false);
            strong = color(context, true);
        }
    }

    static void setQuery(Context context, String query, Set<String> ids, String selected) {
        if (ids.isEmpty() || query.isEmpty()) {
            clear();
            return;
        }
        active = new Active(context, query, ids, selected);
        if (state != null) publish(state, active);
    }

    static void clear() {
        if (active == null) return;
        active = null;
        if (state != null) publish(state, null);
    }

    static int color(Context context, boolean strong) {
        int primary = ChatSearchUi.color(context, "rdt_ds_color_primary");
        return Color.argb(strong ? 0x80 : 0x40, Color.red(primary), Color.green(primary), Color.blue(primary));
    }

    static CharSequence mark(String value, String needle, int color) {
        if (value == null || needle.isEmpty()) return value;
        String folded = ChatSearchIndex.fold(value);
        int start = folded.indexOf(needle);
        if (start < 0) return value;
        SpannableString result = new SpannableString(value);
        while (start >= 0) {
            int end = start + needle.length();
            result.setSpan(new BackgroundColorSpan(color), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            start = folded.indexOf(needle, end);
        }
        return result;
    }

    public static Object highlight(Object message, Object original) {
        try {
            if (state == null) state = create(active);
            Active search = (Active) observe(state);
            if (search == null || original == null) return original;
            Object cached = search.cache.get(original);
            if (cached != null) return cached;
            String id = eventId(message);
            if (id == null || !search.ids.contains(id)) return original;
            String value = ChatSearchIndex.fold(original.toString());
            int position = value.indexOf(search.term);
            if (position < 0) return original;
            Object builder = copy(original);
            int color = id.equals(search.selected) ? search.strong : search.normal;
            Object style = background(((long) color) << 32);
            while (position >= 0) {
                int end = position + search.term.length();
                add(builder, style, position, end);
                position = value.indexOf(search.term, end);
            }
            Object decorated = build(builder);
            if (search.cache.size() >= 64) search.cache.clear();
            search.cache.put(original, decorated);
            return decorated;
        } catch (RuntimeException exception) {
            ChatSearch.logFailure("Could not highlight a chat bubble", exception);
            return original;
        }
    }

    private static Object create(Object value) { throw new IllegalStateException(); }
    private static Object observe(Object state) { throw new IllegalStateException(); }
    private static void publish(Object state, Object value) { throw new IllegalStateException(); }
    private static String eventId(Object message) { throw new IllegalStateException(); }
    private static Object copy(Object original) { throw new IllegalStateException(); }
    private static Object background(long color) { throw new IllegalStateException(); }
    private static void add(Object builder, Object style, int start, int end) { throw new IllegalStateException(); }
    private static Object build(Object builder) { throw new IllegalStateException(); }
}
