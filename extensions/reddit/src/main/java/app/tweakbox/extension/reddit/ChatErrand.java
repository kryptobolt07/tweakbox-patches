package app.tweakbox.extension.reddit;

import android.os.SystemClock;

/** Something to do in a chat as soon as it is on screen again: open its search, or show one message. */
final class ChatErrand {
    /** Past this the user has gone somewhere else. */
    private static final long VALID_MS = 4000;
    static ChatErrand next;

    final String room;
    /** Section of the search to open, or null for a plain search. */
    final String section;
    final String event;
    final int newer;
    private final long until = SystemClock.uptimeMillis() + VALID_MS;

    private ChatErrand(String room, String section, String event, int newer) {
        this.room = room;
        this.section = section;
        this.event = event;
        this.newer = newer;
    }

    static ChatErrand search(String room, String section) { return new ChatErrand(room, section, null, 0); }

    /** {@code newer} is the number of later messages that search knows. */
    static ChatErrand show(String room, String event, int newer) { return new ChatErrand(room, null, event, newer); }

    /** The errand for this chat, once. */
    static ChatErrand take(String room) {
        ChatErrand errand = next;
        if (errand == null) return null;
        if (SystemClock.uptimeMillis() > errand.until) {
            next = null;
            return null;
        }
        if (!errand.room.equals(room)) return null;
        next = null;
        return errand;
    }
}
