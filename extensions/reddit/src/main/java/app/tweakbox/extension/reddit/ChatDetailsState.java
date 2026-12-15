package app.tweakbox.extension.reddit;

import java.util.HashMap;
import java.util.Map;

/**
 * What Reddit's chat settings page knows, read from the printed form of its state objects. Reddit's state classes are
 * Kotlin data classes, whose printed form names every field ({@code Name(field=value, ...)}), while the fields
 * themselves have no stable names.
 */
final class ChatDetailsState {
    /** Direct chats: the other person. */
    final String name, avatar, snoovatar;
    final long karma;
    /** Account creation time in seconds, or zero. */
    final long cakeday;
    final boolean blocked;
    /** Groups. */
    final String label;
    final int joined;
    final boolean canInvite, canSeeMembers, canRename;
    /** Both. */
    final boolean canPin, canUnpin;
    /** Null while Reddit is still loading the setting. */
    final Boolean muted;
    final Persistent persistent;

    enum Persistent { HIDDEN, LOADING, ON, OFF, ON_LOCKED, OFF_LOCKED, OTHER }

    private ChatDetailsState(Map<String, String> chat, Map<String, String> user, Boolean notifications,
                             Persistent persistent) {
        name = text(user, "name");
        avatar = text(user, "profileIconUrl");
        snoovatar = text(user, "snoovatarIconUrl");
        karma = number(user, "totalKarma");
        cakeday = number(user, "cakeday");
        blocked = flag(user, "isBlocked");
        label = text(chat, "label");
        Map<String, String> count = object(chat.get("members"));
        joined = (int) number(count, "joined");
        canInvite = flag(chat, "canSeeInviteButton");
        canSeeMembers = flag(chat, "canSeeMembersListButton");
        canRename = flag(chat, "canSeeRenameButton");
        canPin = flag(chat, "canSeePinChatButton");
        canUnpin = flag(chat, "canSeeUnpinChatButton");
        muted = notifications == null ? null : !notifications;
        this.persistent = persistent;
    }

    static ChatDetailsState direct(Object settings, Boolean notifications, Object persistent) {
        Map<String, String> chat = object(String.valueOf(settings));
        return new ChatDetailsState(chat, object(chat.get("redditUser")), notifications, persistent(persistent));
    }

    static ChatDetailsState group(Object settings, Boolean notifications) {
        Map<String, String> chat = object(String.valueOf(settings));
        return new ChatDetailsState(chat, new HashMap<>(), notifications, Persistent.HIDDEN);
    }

    static Persistent persistent(Object state) {
        if (state == null) return Persistent.HIDDEN;
        String text = String.valueOf(state);
        if (text.startsWith("Loading")) return Persistent.LOADING;
        if (text.startsWith("OtherUserOwned")) return Persistent.OTHER;
        if (!text.startsWith("Available(")) return Persistent.HIDDEN;
        Map<String, String> fields = object(text);
        boolean on = flag(fields, "enabled"), editable = flag(fields, "editable");
        return editable ? on ? Persistent.ON : Persistent.OFF : on ? Persistent.ON_LOCKED : Persistent.OFF_LOCKED;
    }

    /** {@code Name(a=1, b=Other(c=2), d=x)} to {a=1, b=Other(c=2), d=x}. Values keep nested objects whole. */
    static Map<String, String> object(String text) {
        Map<String, String> out = new HashMap<>();
        if (text == null) return out;
        int open = text.indexOf('(');
        if (open < 0 || !text.endsWith(")")) return out;
        String body = text.substring(open + 1, text.length() - 1);
        int depth = 0, start = 0;
        for (int i = 0; i <= body.length(); i++) {
            char c = i < body.length() ? body.charAt(i) : ',';
            if (c == '(') depth++;
            else if (c == ')') depth--;
            // A field ends at a comma outside any nested object that is followed by the next field's name.
            // A stray bracket in a name must not hide the fields after it.
            if (c == ',' && depth <= 0 && (i == body.length() || nextField(body, i + 1))) {
                String part = body.substring(start, i).trim();
                int equals = part.indexOf('=');
                if (equals > 0) out.put(part.substring(0, equals), part.substring(equals + 1));
                start = i + 1;
            }
        }
        return out;
    }

    private static boolean nextField(String body, int from) {
        int i = from;
        while (i < body.length() && body.charAt(i) == ' ') i++;
        int name = i;
        while (i < body.length() && Character.isJavaIdentifierPart(body.charAt(i))) i++;
        return i > name && i < body.length() && body.charAt(i) == '=';
    }

    private static String text(Map<String, String> fields, String key) {
        String value = fields.get(key);
        return value == null || value.equals("null") ? "" : value;
    }

    private static long number(Map<String, String> fields, String key) {
        try {
            return Long.parseLong(text(fields, key));
        } catch (NumberFormatException missing) {
            return 0;
        }
    }

    private static boolean flag(Map<String, String> fields, String key) { return "true".equals(fields.get(key)); }
}
