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

/** Session writer's room directory and searchable history. Never modify a published index. */
final class ChatCatalog {
    final ChatRooms rooms = new ChatRooms();
    /** Readable rooms only. A room can be in the directory without one. */
    final Map<String, ChatHistory> histories = new LinkedHashMap<>();
    private ChatCache base;
    private String syncedPins;
    long weight;

    ChatCatalog() {}
    ChatCatalog(ChatCache cache) { base = cache; }

    void local(Object session, ChatCache cache) {
        base = cache;
        rooms.sdk(cache.local);
        try (Cursor c = ChatCache.readSession(session, "SELECT type,contentStr FROM user_account_data "
                + "WHERE type IN ('com.reddit.pinned_rooms','m.direct')")) {
            while (c != null && c.moveToNext()) {
                String content = c.getString(1);
                if (content == null) continue;
                if ("m.direct".equals(c.getString(0))) rooms.mapped(new JSONObject(content));
                else syncedPins(content);
            }
        } catch (JSONException | RuntimeException ignored) {
            ChatSearch.logFailure("Local chat account data unavailable", null);
        }
        rooms.people(cache.userNames, cache.userAvatars);
        prune();
    }

    /** Reapply synced pins only when they change, so they cannot undo a newer server answer. */
    void syncedPins(String content) throws JSONException {
        if (content.equals(syncedPins)) return;
        pins(new JSONObject(content));
        syncedPins = content;
    }

    boolean hasSyncedPins() { return syncedPins != null; }
    void pins(JSONObject content) throws JSONException { rooms.pins(content); }

    /** Register the room first, whatever it is. Only then decide whether its messages may be used. */
    boolean add(JSONObject raw) throws IOException {
        ChatRoomState state = read(raw);
        boolean first = rooms.listed(state);
        project(raw, state, first);
        return first;
    }

    /** Answer to a single metadata request, outside any traversal. */
    void resolve(String id, JSONObject raw) throws IOException, JSONException {
        rooms.checked(id);
        if (!id.equals(raw.optString("room_id", id))) throw new IOException();
        ChatRoomState state = read(raw.put("room_id", id));
        rooms.merge(state);
        project(raw, state, true);
    }

    private ChatRoomState read(JSONObject raw) throws IOException {
        ChatRoomState state = ChatRoomState.read(raw, base.currentUserId);
        if (state.id.isEmpty()) throw new IOException();
        return state;
    }

    private void project(JSONObject raw, ChatRoomState state, boolean first) throws IOException {
        ChatRooms.Room room = rooms.get(state.id);
        if (!room.readable()) {
            if (room.lost()) drop(room.id);
            return;
        }
        ChatHistory prior = histories.get(room.id);
        if (prior != null && !first) return;
        state.room = room.member();
        if (prior != null) weight -= prior.weight;
        ChatHistory history = prior == null ? new ChatHistory(state) : prior;
        if (prior != null) history.refresh(state);
        history.main.head(ChatHistoryCursor.sequence(raw.optString("last_seq_id")));
        JSONArray events = ChatRoomState.timeline(raw);
        if (events != null) history.ingest(events, null);
        histories.put(room.id, history);
        weight += history.weight;
    }

    void deny(String id) {
        rooms.deny(id);
        drop(id);
    }

    private void drop(String id) {
        ChatHistory history = histories.remove(id);
        if (history != null) weight = Math.max(0, weight - history.weight);
    }

    private void prune() {
        for (String id : new ArrayList<>(histories.keySet())) if (rooms.lost(id)) drop(id);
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
            clean.main.head(previous.main.ceiling());
            entry.setValue(clean);
        }
        weight = Math.max(0, weight);
    }

    void seedRooms() {
        for (ChatRooms.Room room : rooms.all()) {
            if (room.readable()) histories.computeIfAbsent(room.id, id -> new ChatHistory(ChatRoomState.of(room)));
        }
    }

    void seed(Object session) {
        rooms.people(base.userNames, base.userAvatars);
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

    /**
     * Rooms with unread history, pins and recent first. Community rooms can be enormous and public, so they need an
     * explicit selection.
     */
    List<ChatHistory> pending(Set<String> selected) {
        List<ChatHistory> result = new ArrayList<>();
        for (ChatPeople.Member room : rooms.members()) {
            if (!room.readable || (selected.isEmpty() ? room.type == ChatRooms.Type.COMMUNITY
                    : !selected.contains(room.id))) continue;
            ChatHistory history = histories.get(room.id);
            if (history != null && history.pending() != null) result.add(history);
        }
        return result;
    }

    /** Rooms known only by ID. One bounded state read each, ever, and only during a requested history search. */
    List<String> unresolved(Set<String> selected, int limit) {
        List<String> result = new ArrayList<>();
        for (ChatRooms.Room room : rooms.all()) {
            if (result.size() >= limit) break;
            if (room.unresolved() && (selected.isEmpty() || selected.contains(room.id))) result.add(room.id);
        }
        return result;
    }

    ChatCache snapshot() {
        List<ChatPeople.Member> ordered = rooms.members();
        Map<String, ChatPeople.Member> byId = new LinkedHashMap<>(ordered.size() * 2);
        for (ChatPeople.Member room : ordered) byId.put(room.id, room);
        Set<String> keys = new LinkedHashSet<>();
        for (String key : base.pinnedKeys) {
            String room = key.substring(0, key.indexOf('\0'));
            ChatHistory history = histories.get(room);
            if (rooms.readable(room) && (history == null || !history.pinState)) keys.add(key);
        }
        Map<String, ChatSearchIndex.Message> messages = new HashMap<>();
        for (ChatSearchIndex.Message row : base.index.messages) {
            if (!rooms.readable(row.roomId)) continue;
            String key = ChatCache.eventKey(row.roomId, row.id);
            messages.put(key, row.pinned && !keys.contains(key)
                    ? ChatHistory.project(row, null, false, row.threadRoot, row.avatar) : row);
        }
        Set<String> hidden = new HashSet<>(base.blocked);
        for (ChatHistory history : histories.values()) {
            if (rooms.readable(history.state.room.id)) history.merge(messages, keys, hidden, base.userAvatars);
        }
        return new ChatCache(ordered, byId, new ChatSearchIndex(new ArrayList<>(messages.values()), base.currentUserId),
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
