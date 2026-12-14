package app.tweakbox.extension.reddit;

import android.content.Context;

/** Device-wide choices for chat search. Set in Tweakbox settings only. */
final class ChatPreferences {
    /** Ordinals are stored. Append only. */
    enum Keep {
        /** Save downloaded history and the chat list on this device. */
        SAVED,
        /** Download, but keep everything in memory until Reddit closes. */
        SESSION,
        /** Search only what Reddit already has. Request and save nothing. */
        OFF
    }

    private static final String FILE = "tweakbox_chat_search_prefs";
    private static final String KEEP = "keep_history";

    private ChatPreferences() {}

    static Keep keep(Context context) {
        int value = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getInt(KEEP, 0);
        return value >= 0 && value < Keep.values().length ? Keep.values()[value] : Keep.SAVED;
    }

    static void keep(Context context, Keep value) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putInt(KEEP, value.ordinal()).apply();
    }
}
