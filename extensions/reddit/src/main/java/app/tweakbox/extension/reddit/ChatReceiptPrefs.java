package app.tweakbox.extension.reddit;

import android.content.Context;
import android.content.SharedPreferences;

/** Preferences for Reddit chat read receipts. */
final class ChatReceiptPrefs {
    enum Style {
        EYE("eye"),
        TICK("tick"),
        TEXT("text");

        final String key;

        Style(String key) {
            this.key = key;
        }

        static Style fromKey(String key) {
            if (TICK.key.equals(key)) return TICK;
            if (TEXT.key.equals(key)) return TEXT;
            return EYE;
        }
    }

    private static final String PREFS = "tweakbox_chat_receipt_prefs";
    private static final String KEY_STYLE = "style";
    private static final String KEY_SHOW_TIME = "show_time";
    private static final String KEY_SAVE_HISTORY = "save_history";
    private static final String KEY_SAVE_ENABLED_AT = "save_enabled_at";

    private ChatReceiptPrefs() {}

    private static SharedPreferences prefs(Context context) {
        return context == null ? null : context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static Style style(Context context) {
        SharedPreferences p = prefs(context);
        return p == null ? Style.EYE : Style.fromKey(p.getString(KEY_STYLE, Style.EYE.key));
    }

    static void style(Context context, Style value) {
        SharedPreferences p = prefs(context);
        if (p == null) return;
        Style safe = value == null ? Style.EYE : value;
        p.edit().putString(KEY_STYLE, safe.key).apply();
        ChatReadActions.notifyPreferencesChanged();
    }

    static boolean showTime(Context context) {
        SharedPreferences p = prefs(context);
        return p != null && p.getBoolean(KEY_SHOW_TIME, false);
    }

    static void showTime(Context context, boolean value) {
        SharedPreferences p = prefs(context);
        if (p == null) return;
        p.edit().putBoolean(KEY_SHOW_TIME, value).apply();
        ChatReadActions.notifyPreferencesChanged();
    }

    static boolean saveHistory(Context context) {
        SharedPreferences p = prefs(context);
        return p != null && p.getBoolean(KEY_SAVE_HISTORY, false);
    }

    static void saveHistory(Context context, boolean value) {
        SharedPreferences p = prefs(context);
        if (p == null) return;
        SharedPreferences.Editor editor = p.edit().putBoolean(KEY_SAVE_HISTORY, value);
        if (value && p.getLong(KEY_SAVE_ENABLED_AT, 0L) == 0L) {
            editor.putLong(KEY_SAVE_ENABLED_AT, System.currentTimeMillis());
        }
        editor.apply();
        ChatReadActions.notifyPreferencesChanged();
    }

    static long saveEnabledAt(Context context) {
        SharedPreferences p = prefs(context);
        return p == null ? 0L : p.getLong(KEY_SAVE_ENABLED_AT, 0L);
    }

    static void resetTrackingStart(Context context) {
        SharedPreferences p = prefs(context);
        if (p == null) return;
        long next = p.getBoolean(KEY_SAVE_HISTORY, false) ? System.currentTimeMillis() : 0L;
        p.edit().putLong(KEY_SAVE_ENABLED_AT, next).apply();
    }
}
