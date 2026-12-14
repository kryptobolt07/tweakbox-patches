package app.tweakbox.extension.reddit;

import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** One state-only room traversal per Matrix session. No timelines, queries or persistent storage. */
final class ChatDirectory {
    private final Map<String, ChatPeople.Member> rooms = new LinkedHashMap<>();
    private final Set<String> cursors = new HashSet<>();
    private String next;
    private boolean complete;
    private volatile boolean revoked;
    private long retryAt;
    private Runnable listener;
    private Thread task;

    synchronized void watch(Object session, Runnable ready) {
        listener = ready;
        if (revoked || task != null) return;
        if (complete || SystemClock.elapsedRealtime() < retryAt) {
            ready.run();
            return;
        }
        task = new Thread(() -> fetch(session), "Chat directory");
        task.start();
    }

    synchronized void unwatch(Runnable ready) {
        if (listener == ready) listener = null;
    }

    synchronized void revoke() {
        revoked = true;
        listener = null;
        rooms.clear();
        cursors.clear();
        if (task != null) task.interrupt();
    }

    synchronized List<ChatPeople.Member> snapshot() {
        return new ArrayList<>(rooms.values());
    }

    private void fetch(Object session) {
        try {
            String me = ChatCache.safeCurrentUserId(session);
            if (me == null || me.isEmpty()) return;
            while (!revoked) {
                JSONObject page = ChatDirectoryClient.read(session, next);
                JSONArray batch = page.getJSONArray("rooms");
                String cursor = page.isNull("next_batch") ? "" : page.getString("next_batch");
                List<ChatPeople.Member> additions = new ArrayList<>();
                for (int i = 0; i < batch.length(); i++) {
                    ChatPeople.Member room = parse(batch.getJSONObject(i), me);
                    if (room != null) additions.add(room);
                }
                synchronized (this) {
                    if (revoked) return;
                    for (ChatPeople.Member room : additions) rooms.put(room.id, room);
                    if (cursor.isEmpty()) {
                        complete = true;
                        cursors.clear();
                        return;
                    }
                    if (batch.length() == 0 || !cursors.add(cursor)) throw new IOException();
                    next = cursor;
                }
            }
        } catch (IOException | JSONException | RuntimeException error) {
            // Never log transport exception messages, cursor values or room data.
            if (!revoked) ChatSearch.logFailure("Room directory incomplete", null);
        } finally {
            synchronized (this) {
                task = null;
                if (!complete) retryAt = SystemClock.elapsedRealtime() + 300000L;
                if (listener != null) listener.run();
            }
        }
    }

    static ChatPeople.Member parse(JSONObject room, String me) throws JSONException {
        String id = room.optString("room_id");
        JSONArray state = room.optJSONArray("state");
        if (id.isEmpty() || state == null || room.optBoolean("hidden")) return null;
        String membership = room.optString("membership");
        String kind = "", name = "", partner = "", avatar = "", partnerAvatar = "";
        for (int i = 0; i < state.length(); i++) {
            JSONObject event = state.getJSONObject(i);
            JSONObject content = event.optJSONObject("content");
            if (content == null) continue;
            switch (event.optString("type")) {
                case "com.reddit.chat.type": kind = content.optString("type"); break;
                case "com.reddit.hidden_chat": if (content.optBoolean("hidden")) return null; break;
                case "m.room.name": name = content.optString("name"); break;
                case "m.room.avatar": avatar = content.optString("url"); break;
                case "m.room.member":
                    if (me.equals(event.optString("state_key"))) {
                        membership = content.optString("membership");
                    } else if ("join".equals(content.optString("membership"))) {
                        partner = content.optString("displayname");
                        partnerAvatar = content.optString("avatar_url");
                    }
                    break;
            }
        }
        boolean group = "private_group".equals(kind);
        if (!"join".equalsIgnoreCase(membership)
                || !(group || "direct".equals(kind) || "reddit_titled_direct".equals(kind))) return null;
        if (!group && name.isEmpty()) name = partner;
        if (!group && avatar.isEmpty()) avatar = partnerAvatar;
        if (name.isEmpty()) return null;
        if (!(avatar.startsWith("mxc://") || avatar.startsWith("https://i.redd.it/")
                || avatar.startsWith("https://styles.redditmedia.com/")
                || avatar.startsWith("https://www.redditstatic.com/"))) avatar = null;
        return new ChatPeople.Member(id, name, avatar, 0, true, group);
    }
}
