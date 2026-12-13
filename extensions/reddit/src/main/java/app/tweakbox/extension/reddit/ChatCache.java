package app.tweakbox.extension.reddit;

import android.database.Cursor;
import android.text.TextUtils;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Read-only snapshot of the current Matrix session. Raw events never leave the worker. */
final class ChatCache {
    private static final String ALLOWED = "r.membershipStr='JOIN' AND r.isHiddenFromUser=0 "
            + "AND (r.isDirect=1 OR r.roomType IN ('direct','reddit_titled_direct','private_group'))";
    private static final String CHATS = "SELECT r.roomId,r.displayName,r.avatarUrl FROM room_summary r WHERE "
            + ALLOWED + " ORDER BY r.lastActivityTime DESC";
    private static final String EVENTS = "SELECT e.roomId,e.eventId,e.originServerTs,t.senderName,t.senderAvatar,"
            + "e.content,e.type,t.hasAggregation,e.unsignedData FROM event e "
            + "JOIN timeline_event t ON t.roomId=e.roomId AND t.eventId=e.eventId "
            + "JOIN room_summary r ON r.roomId=e.roomId WHERE " + ALLOWED
            + " AND e.type IN ('m.room.message','m.sticker') AND e.isUseless=0 AND e.isEdit=0 "
            + "AND e.content IS NOT NULL AND e.redacts IS NULL AND e.stateKey IS NULL "
            + "ORDER BY e.originServerTs DESC";
    private static final String EDITS = "SELECT d.roomId,d.parentEventId,d.content FROM edition_of_event d "
            + "JOIN room_summary r ON r.roomId=d.roomId WHERE " + ALLOWED
            + " AND d.isLocalEcho=0 ORDER BY d.timestamp DESC";
    private static final int MAX_MESSAGES = 20000;
    private static final int MAX_CHARS = 4000000;

    final List<ChatPeople.Member> rooms = new ArrayList<>();
    final ChatSearchIndex index;
    final boolean limited;

    ChatCache(Object session) throws InterruptedException {
        Map<String, String> titles = new HashMap<>();
        try (Cursor cursor = query(session, CHATS)) {
            while (cursor.moveToNext()) {
                if (Thread.interrupted()) throw new InterruptedException();
                String name = cursor.getString(1);
                if (TextUtils.isEmpty(name)) continue;
                String id = cursor.getString(0);
                titles.put(id, name);
                rooms.add(new ChatPeople.Member(id, name, cursor.getString(2), 0, true));
            }
        }
        Map<String, String> edits = new HashMap<>();
        try (Cursor cursor = query(session, EDITS)) {
            while (cursor.moveToNext()) {
                if (Thread.interrupted()) throw new InterruptedException();
                String key = cursor.getString(0) + "/" + cursor.getString(1);
                edits.putIfAbsent(key, cursor.isNull(2) ? "" : cursor.getString(2));
            }
        }
        List<ChatSearchIndex.Match> messages = new ArrayList<>();
        int chars = 0;
        boolean truncated = false;
        try (Cursor cursor = query(session, EVENTS)) {
            while (cursor.moveToNext()) {
                if (Thread.interrupted()) throw new InterruptedException();
                if (messages.size() >= MAX_MESSAGES || chars >= MAX_CHARS) {
                    truncated = true;
                    break;
                }
                String room = cursor.getString(0);
                String id = cursor.getString(1);
                String title = titles.get(room);
                if (title == null || id == null) continue;
                String metadata = cursor.getString(8);
                if (metadata != null && metadata.contains("redacted_because")) continue;
                String raw = cursor.getString(5);
                if (cursor.getInt(7) != 0) raw = edits.getOrDefault(room + "/" + id, raw);
                try {
                    JSONObject content = new JSONObject(raw);
                    if (content.has("m.new_content")) content = content.getJSONObject("m.new_content");
                    if (content.optBoolean("removed") || content.optBoolean("redacted")
                            || content.has("moderation_status")) continue;
                    String body = content.optString("body", "");
                    if (body.isEmpty() || body.equals("[removed]") || body.equals("[deleted]")) continue;
                    String type = content.optString("msgtype");
                    String media = "";
                    switch (type) {
                        case "m.image":
                            JSONObject info = content.optJSONObject("info");
                            media = info != null && "image/gif".equals(info.optString("mimetype")) ? "gif" : "image";
                            break;
                        case "m.video": case "m.audio": case "m.file": case "m.gif":
                            media = type.substring(2);
                            break;
                        case "m.text": case "m.emote": break;
                        default:
                            if (!"m.sticker".equals(cursor.getString(6))) continue;
                            media = "image";
                    }
                    if (body.length() > MAX_CHARS - chars) {
                        truncated = true;
                        break;
                    }
                    chars += body.length();
                    ChatSearchIndex.Message message = new ChatSearchIndex.Message(id, cursor.getString(3),
                            cursor.getLong(2), body, cursor.getString(4), room, title, media);
                    messages.add(new ChatSearchIndex.Match(message, 0));
                } catch (JSONException invalid) {
                    // Skip incomplete events rather than displaying their raw payload.
                }
            }
        }
        limited = truncated;
        index = new ChatSearchIndex(messages);
    }

    private static Cursor query(Object session, String sql) { throw new IllegalStateException(); }
}
