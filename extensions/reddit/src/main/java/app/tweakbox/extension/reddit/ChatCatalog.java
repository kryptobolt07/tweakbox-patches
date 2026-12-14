package app.tweakbox.extension.reddit;

import android.database.Cursor;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Session writer's local visibility boundaries and room projections. Never modify a published index. */
final class ChatCatalog {
    final Map<String, ChatHistory> histories = new LinkedHashMap<>();
    private final Set<String> seeded = new HashSet<>();
    private final Set<String> missingState = new LinkedHashSet<>();
    private final Set<String> denied = new HashSet<>();
    private final Set<String> localDenied = new HashSet<>();
    private final Set<String> pinned = new LinkedHashSet<>();
    private ChatCache base;
    private boolean remotePins;
    long weight;

    ChatCatalog() {}
    ChatCatalog(ChatCache cache) { base = cache; }

    void local(Object session, ChatCache cache) {
        Set<String> excluded = new HashSet<>();
        try (Cursor c = ChatCache.readSession(session, "SELECT roomId FROM room_summary r WHERE NOT ("
                + ChatCache.ALLOWED + ") OR r.membershipStr IS NULL OR r.isHiddenFromUser IS NULL")) {
            if (c == null) throw new IllegalStateException();
            while (c.moveToNext()) excluded.add(c.getString(0));
        }
        base = cache;
        localDenied.clear();
        localDenied.addAll(excluded);
        if (!remotePins) {
            try (Cursor c = ChatCache.readSession(session,
                    "SELECT contentStr FROM user_account_data WHERE type='com.reddit.pinned_rooms'")) {
                if (c != null && c.moveToFirst()) pins(new JSONObject(c.getString(0)), false);
            } catch (JSONException | RuntimeException ignored) {
                ChatSearch.logFailure("Local chat pins unavailable", null);
            }
        }
    }

    void pins(JSONObject content, boolean remote) throws JSONException {
        JSONArray ids = content.getJSONArray("rooms");
        pinned.clear();
        for (int i = 0; i < ids.length(); i++) pinned.add(ids.optString(i));
        remotePins = remote;
    }

    void add(JSONObject raw) throws IOException {
        String id = raw.optString("room_id", "");
        if (id.isEmpty()) throw new IOException();
        if (localDenied.contains(id) || denied.contains(id)) return;
        ChatRoomState state = ChatRoomState.read(raw, base.currentUserId, base.roomById.get(id));
        if (state.excluded) {
            denied.add(id);
            histories.remove(id);
            return;
        }
        if (state.room == null) {
            if ("join".equalsIgnoreCase(raw.optString("membership"))) missingState.add(id);
            return;
        }
        missingState.remove(id);
        if (histories.containsKey(id) && !seeded.remove(id)) return;
        ChatHistory prior = histories.get(id);
        if (prior != null) weight -= prior.weight;
        ChatHistory history = prior == null ? new ChatHistory(state) : prior;
        if (prior != null) history.refresh(state);
        history.main.head(ChatHistoryCursor.sequence(raw.optString("last_seq_id")));
        JSONArray events = ChatRoomState.events(raw, "chunk");
        if (events == null) events = ChatRoomState.events(raw, "timeline");
        if (events == null) events = raw.optJSONArray("events");
        if (events != null) history.ingest(events, null);
        histories.put(id, history);
        weight += history.weight;
    }

    // A missing state block gets one targeted read after the last directory page.
    // Never request metadata just because a title, avatar or timeline is empty.
    void resolveMissing(ChatRoomPages.Source source) throws IOException, JSONException, InterruptedException {
        for (String id : new ArrayList<>(missingState)) {
            if (!excluded(id) && !histories.containsKey(id)) {
                try {
                    JSONObject raw = source.read(id);
                    if (!id.equals(raw.optString("room_id", id))) throw new IOException();
                    add(raw.put("room_id", id).put("membership", "join"));
                } catch (ChatDirectoryClient.Failure error) {
                    if (error.code != 403 && error.code != 404) throw error;
                    denied.add(id);
                }
            }
            missingState.remove(id);
        }
    }

    void suppressLocalRemovals() {
        for (String key : base.blocked) {
            int split = key.indexOf('\0');
            if (split < 0) continue;
            ChatHistory history = histories.get(key.substring(0, split));
            if (history != null) history.suppress(key.substring(split + 1));
        }
    }

    void clearHistory(String room) {
        for (Map.Entry<String, ChatHistory> entry : histories.entrySet()) {
            if (room != null && !entry.getKey().equals(room)) continue;
            ChatHistory previous = entry.getValue();
            weight -= previous.weight;
            ChatHistory clean = new ChatHistory(previous.state);
            clean.pins.addAll(previous.pins);
            clean.pinState = previous.pinState;
            clean.inaccessible = previous.inaccessible;
            clean.main.head(previous.main.ceiling());
            entry.setValue(clean);
        }
        weight = Math.max(0, weight);
    }

    void seedRooms() {
        for (ChatPeople.Member room : base.rooms) {
            if (excluded(room.id) || histories.containsKey(room.id)) continue;
            ChatRoomState state = new ChatRoomState();
            state.room = room;
            histories.put(room.id, new ChatHistory(state));
            seeded.add(room.id);
        }
    }

    void seed(Object session) {
        seedRooms();
        try (Cursor c = ChatCache.readSession(session, "SELECT roomId,eventId,completeSeqId,seqId FROM event "
                + "WHERE (parentId IS NULL OR parentId='') AND seqId IS NOT NULL")) {
            while (c != null && c.moveToNext()) {
                ChatHistory history = histories.get(c.getString(0));
                if (history == null || !base.index.ids.contains(c.getString(1))) continue;
                String seq = c.getString(2);
                if (seq == null || seq.isEmpty()) seq = c.getString(3);
                long position = ChatHistoryCursor.sequence(seq);
                history.main.observe(position);
                if (history.main.ceiling() >= 0) history.main.head(position);
            }
        }
    }

    boolean excluded(String id) {
        ChatHistory history = histories.get(id);
        return denied.contains(id) || localDenied.contains(id) || (history != null && history.inaccessible);
    }

    ChatCache snapshot() {
        Map<String, ChatPeople.Member> rooms = new LinkedHashMap<>();
        for (ChatPeople.Member room : base.rooms) if (!excluded(room.id)) rooms.put(room.id, room);
        for (ChatHistory history : histories.values()) {
            ChatPeople.Member room = history.state.room;
            if (!excluded(room.id)) rooms.put(room.id, room);
        }
        List<ChatPeople.Member> ordered = new ArrayList<>();
        for (String id : pinned) {
            ChatPeople.Member room = rooms.get(id);
            if (room == null) continue;
            ChatPeople.Member pin = new ChatPeople.Member(id, room.name, room.avatar, 0, true, room.group, true);
            rooms.put(id, pin);
            ordered.add(pin);
        }
        for (ChatPeople.Member room : rooms.values()) if (!room.pinned) ordered.add(room);
        Set<String> keys = new LinkedHashSet<>();
        for (String key : base.pinnedKeys) {
            String room = key.substring(0, key.indexOf('\0'));
            ChatHistory history = histories.get(room);
            if (rooms.containsKey(room) && (history == null || !history.pinState)) keys.add(key);
        }
        Map<String, ChatSearchIndex.Message> messages = new HashMap<>();
        for (ChatSearchIndex.Message row : base.index.messages) {
            if (!rooms.containsKey(row.roomId)) continue;
            String key = ChatCache.eventKey(row.roomId, row.id);
            messages.put(key, row.pinned && !keys.contains(key)
                    ? ChatHistory.project(row, null, false, row.threadRoot, row.avatar) : row);
        }
        Set<String> hidden = new HashSet<>(base.blocked);
        for (ChatHistory history : histories.values()) {
            if (!rooms.containsKey(history.state.room.id)) continue;
            history.merge(messages, keys, hidden, base.userAvatars);
        }
        return new ChatCache(ordered, rooms, new ChatSearchIndex(new ArrayList<>(messages.values()), base.currentUserId),
                keys, Collections.emptyList(), base.userAvatars, !keys.isEmpty(), true, base.currentUserId, hidden);
    }

    static ChatCache overlay(ChatCache local, ChatCache shared, String room) {
        if (shared == null || !shared.roomById.containsKey(room) || shared.currentUserId == null
                || !shared.currentUserId.equals(local.currentUserId)) return local;
        Set<String> keys = new LinkedHashSet<>();
        String prefix = room + "\0";
        for (String key : shared.pinnedKeys) if (key.startsWith(prefix)) keys.add(key);
        if (!shared.pinsSupported) keys.addAll(local.pinnedKeys);
        Map<String, ChatSearchIndex.Message> rows = new HashMap<>();
        for (ChatSearchIndex.Message row : shared.index.byRoom.getOrDefault(room, Collections.emptyList())) {
            if (!local.blocked.contains(prefix + row.id)) rows.put(row.id, row);
        }
        for (ChatSearchIndex.Message row : local.index.messages) {
            if (shared.blocked.contains(prefix + row.id)) continue;
            ChatSearchIndex.Message prior = rows.get(row.id);
            boolean pin = keys.contains(prefix + row.id);
            boolean thread = row.threadRoot || (prior != null && prior.threadRoot);
            String portrait = prior != null && prior.avatar != null ? prior.avatar : row.avatar;
            rows.put(row.id, pin == row.pinned && thread == row.threadRoot
                    && java.util.Objects.equals(portrait, row.avatar) ? row
                    : ChatHistory.project(row, null, pin, thread, portrait));
        }
        List<String> unresolved = new ArrayList<>();
        for (String key : keys) {
            String id = key.substring(prefix.length());
            if (!rows.containsKey(id)) unresolved.add(id);
        }
        return new ChatCache(local.rooms, local.roomById, new ChatSearchIndex(new ArrayList<>(rows.values()),
                local.currentUserId), keys, unresolved, local.userAvatars, local.pinsSupported || !keys.isEmpty(),
                local.cacheAvailable, local.currentUserId, local.blocked);
    }
}
