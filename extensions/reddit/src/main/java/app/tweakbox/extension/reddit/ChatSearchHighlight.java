package app.tweakbox.extension.reddit;

import android.content.Context;
import android.graphics.Color;

/** Search state shared with the message bubbles. Null query means search mode is closed. */
final class ChatSearchHighlight {
    private static volatile String query;
    private static volatile String currentEventId;

    private ChatSearchHighlight() {}

    static void setQuery(String next) {
        query = next;
    }

    static void setCurrent(String eventId) {
        currentEventId = eventId;
    }

    static void clear() {
        query = null;
        currentEventId = null;
    }

    static String query() {
        return query;
    }

    static String currentEventId() {
        return currentEventId;
    }

    /** The app's primary colour as a translucent highlight; stronger for the current match. */
    static int color(Context context, boolean strong) {
        int primary = ChatSearchUi.color(context, "rdt_ds_color_primary");
        return Color.argb(strong ? 0x80 : 0x40, Color.red(primary), Color.green(primary), Color.blue(primary));
    }
}
