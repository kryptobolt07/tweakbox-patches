package app.tweakbox.extension.reddit;

import android.util.Log;
import android.view.View;

import java.util.List;
import java.util.Map;
import kotlin.jvm.functions.Function2;

/** Only the current screen's visible, session-filtered contributions. Never construct a hidden preference. */
public final class NativeSettingsSearch {
    private static Map<?, ?> slots;
    private NativeSettingsSearch() {}

    public static void bind(Map<?, ?> visible) {
        try {
            slots = ExtraFeatures.read(ExtraFeatures.SETTINGS_SEARCH) ? visible : null;
        } catch (RuntimeException error) {
            slots = null;
            Log.w("Tweakbox", "Settings search unavailable", error);
        }
    }

    static void clear() { slots = null; }

    static String terms(String key) {
        String name = key.replaceFirst("^key_(pref_)?", "").replace('_', ' ');
        if (name.equals("over18")) return "show mature adult content nsfw 18+";
        if (name.equals("auto night2") || name.equals("auto dark q")) return "automatic night dark mode system";
        if (name.equals("blur nsfw")) return "blur mature adult nsfw images media";
        if (name.equals("view mode")) return "default view mode compact card layout";
        return name;
    }

    @SuppressWarnings("unchecked")
    static void append(SettingsPage page, String[] words, List<View> found) {
        if (slots == null || !ExtraFeatures.read(ExtraFeatures.SETTINGS_SEARCH)) return;
        for (Map.Entry<?, ?> item : slots.entrySet()) {
            if (!(item.getKey() instanceof String) || !(item.getValue() instanceof Function2)) continue;
            String key = (String) item.getKey();
            if (SettingsEntry.KEY.equals(key) || !SettingsCategories.matches(words, terms(key))) continue;
            View view = RedditCompose.create(page.activity);
            RedditCompose.content(view, (Function2<Object, Integer, Object>) item.getValue());
            found.add(view);
        }
    }
}
