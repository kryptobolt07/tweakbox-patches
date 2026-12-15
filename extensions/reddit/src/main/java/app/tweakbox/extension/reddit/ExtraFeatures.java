package app.tweakbox.extension.reddit;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Which installed features are switched on. A feature that is off leaves Reddit as it is: no UI, hooks return at
 * once and nothing works in the background (interaction contract I12 of search).
 */
final class ExtraFeatures {
    private static final String FILE = "tweakbox_features";
    static final String SEARCH = "chat_search";

    private static volatile Context app;
    private static volatile Boolean search;

    private ExtraFeatures() {}

    static void bind(Context context) {
        if (app == null && context != null) app = context.getApplicationContext();
    }

    static boolean search() { return read(SEARCH); }

    static boolean enabled(Context context, String key) {
        bind(context);
        return read(key);
    }

    static void set(Context context, String key, boolean value) {
        bind(context);
        if (SEARCH.equals(key)) search = value;
        SharedPreferences preferences = preferences();
        if (preferences != null) preferences.edit().putBoolean(key, value).apply();
    }

    private static boolean read(String key) {
        Boolean known = SEARCH.equals(key) ? search : null;
        if (known != null) return known;
        SharedPreferences preferences = preferences();
        // Applying a patch is the user's choice to have it, so every feature starts on.
        boolean value = preferences == null || preferences.getBoolean(key, true);
        if (preferences != null) {
            if (SEARCH.equals(key)) search = value;
        }
        return value;
    }

    private static SharedPreferences preferences() {
        Context context = app;
        return context == null ? null : context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }
}
