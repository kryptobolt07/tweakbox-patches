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
    static final String REDDIT_SLIDE = "reddit_slide";
    /** Content recovery (ADR 0019). The archive is a third-party service, so it starts off. */
    static final String ARCHIVE = "archive";
    static final String RECOVER_THREADS = "recover_threads";
    static final String RECOVER_PROFILES = "recover_profiles";
    static final String COMMUNITIES = "recover_communities";
    static final String SHAPES = "recovery_shapes";
    /** Keeps Google Play's update page closed. */
    static final String HIDE_UPDATE_PROMPT = "hide_update_prompt";

    /** Opens profiles the viewer blocked without Reddit's "You have blocked" screen. Starts off. */
    static final String OPEN_BLOCKED = "open_blocked_profiles";

    /** Lays out the bottom navigation bar as saved. Starts off. */
    static final String DOCK = "custom_dock";

    private static volatile Context app;
    private static final java.util.Map<String, Boolean> KNOWN = new java.util.concurrent.ConcurrentHashMap<>();

    private ExtraFeatures() {}

    static void bind(Context context) {
        if (app == null && context != null) app = context.getApplicationContext();
    }

    static boolean search() { return read(SEARCH); }

    /** The archive may be asked: its own switch is on. */
    static boolean archive() { return read(ARCHIVE); }

    static boolean enabled(Context context, String key) {
        bind(context);
        return read(key);
    }

    static void set(Context context, String key, boolean value) {
        bind(context);
        KNOWN.put(key, value);
        if (!value && (ARCHIVE.equals(key) || RECOVER_PROFILES.equals(key) || COMMUNITIES.equals(key))) Archive.clear();
        SharedPreferences preferences = preferences();
        if (preferences != null) preferences.edit().putBoolean(key, value).apply();
    }

    static boolean read(String key) {
        Boolean known = KNOWN.get(key);
        if (known != null) return known;
        SharedPreferences preferences = preferences();
        boolean fallback = startsOn(key);
        if (preferences == null) return fallback;
        boolean value = preferences.getBoolean(key, fallback);
        Boolean concurrent = KNOWN.putIfAbsent(key, value);
        return concurrent == null ? value : concurrent;
    }

    /** Applying a patch is the user's choice to have it, so features start on. The archive waits for consent. */
    static boolean startsOn(String key) {
        return !ChatSpeed.LOG.equals(key) && !COMMUNITIES.equals(key) && !ARCHIVE.equals(key) && !REDDIT_SLIDE.equals(key) && !SHAPES.equals(key)
                && !OPEN_BLOCKED.equals(key) && !DOCK.equals(key);
    }

    private static SharedPreferences preferences() {
        Context context = app;
        if (context == null) context = app = AppContext.get();
        return context == null ? null : context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }
}
