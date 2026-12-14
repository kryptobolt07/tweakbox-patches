package app.tweakbox.extension.reddit;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;

/** Directory metadata, scoped to one joined conversation. */
final class ChatRoomState {
    final Map<String, String> names = new HashMap<>();
    final Map<String, String> portraits = new HashMap<>();
    ChatPeople.Member room;
    JSONObject pins;
    boolean excluded;
    String partner;

    static JSONArray events(JSONObject object, String key) {
        JSONArray array = object.optJSONArray(key);
        if (array != null) return array;
        JSONObject nested = object.optJSONObject(key);
        return nested == null ? null : nested.optJSONArray("events");
    }

    static String image(String url) {
        if (url == null) return null;
        return url.startsWith("mxc://") || url.startsWith("https://i.redd.it/")
                || url.startsWith("https://styles.redditmedia.com/")
                || url.startsWith("https://www.redditstatic.com/") ? url.replace("&amp;", "&") : null;
    }

    static ChatRoomState read(JSONObject raw, String me, ChatPeople.Member local) {
        ChatRoomState result = new ChatRoomState();
        String id = raw.optString("room_id");
        String membership = raw.optString("membership", "");
        String kind = "", name = "", avatar = null;
        JSONArray state = events(raw, "state");
        JSONArray account = events(raw, "account_data");
        result.excluded = raw.optBoolean("hidden");
        for (JSONArray batch : new JSONArray[]{state, account}) {
            for (int i = 0; batch != null && i < batch.length(); i++) {
                JSONObject event = batch.optJSONObject(i);
                JSONObject content = event == null ? null : event.optJSONObject("content");
                if (content == null) continue;
                switch (event.optString("type")) {
                    case "com.reddit.chat.type":
                        kind = content.optString("type");
                        JSONArray participants = content.optJSONArray("participants");
                        for (int p = 0; participants != null && p < participants.length(); p++) {
                            String uid = participants.optString(p);
                            if (!me.equals(uid)) result.partner = uid;
                        }
                        break;
                    case "com.reddit.hidden_chat": result.excluded |= content.optBoolean("hidden"); break;
                    case "m.room.name": name = content.optString("name", ""); break;
                    case "m.room.avatar": avatar = image(content.optString("url")); break;
                    case "m.room.pinned_events": result.pins = event; break;
                    case "m.room.member":
                        String user = event.optString("state_key");
                        if (me.equals(user)) membership = content.optString("membership");
                        else if ("join".equals(content.optString("membership"))) result.partner = user;
                        String display = content.optString("displayname", "");
                        if (!display.isEmpty()) result.names.put(user, display);
                        String url = image(content.optString("avatar_url"));
                        if (url != null) result.portraits.put(user, url);
                        break;
                }
            }
        }
        boolean group = kind.isEmpty() && local != null ? local.group : "private_group".equals(kind);
        boolean direct = "direct".equals(kind) || "reddit_titled_direct".equals(kind);
        result.excluded |= (!membership.isEmpty() && !"join".equalsIgnoreCase(membership))
                || (!kind.isEmpty() && !group && !direct);
        if (id.isEmpty() || result.excluded || (local == null && (membership.isEmpty() || kind.isEmpty()))) return result;
        if (!group) {
            if (name.isEmpty()) name = result.names.getOrDefault(result.partner, "");
            avatar = result.portraits.getOrDefault(result.partner, avatar);
        }
        if (local != null) {
            if (name.isEmpty()) name = local.name;
            if (avatar == null) avatar = local.avatar;
        }
        if (name.isEmpty() && group) {
            StringBuilder members = new StringBuilder();
            for (Map.Entry<String, String> entry : result.names.entrySet()) {
                if (me.equals(entry.getKey())) continue;
                if (members.length() > 0) members.append(", ");
                members.append(entry.getValue());
                if (members.length() >= 64) break;
            }
            name = members.toString();
        }
        result.room = new ChatPeople.Member(id, name.isEmpty() ? (group ? "Group chat" : "Direct chat") : name,
                avatar, 0, true, group);
        return result;
    }
}
