package app.tweakbox.extension.reddit;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class ChatHistoryTest {
    static ChatCache empty(String owner) {
        return new ChatCache(Collections.emptyList(), Collections.emptyMap(),
                new ChatSearchIndex(Collections.emptyList(), owner), Collections.emptySet(),
                Collections.emptyList(), Collections.emptyMap(), false, true, owner, Collections.emptySet());
    }

    static JSONObject room(String id) throws Exception {
        JSONArray state = new JSONArray()
                .put(new JSONObject().put("type", "com.reddit.chat.type")
                        .put("content", new JSONObject().put("type", "direct")))
                .put(new JSONObject().put("type", "m.room.member").put("state_key", "peer")
                        .put("content", new JSONObject().put("membership", "join").put("displayname", id)
                                .put("avatar_url", "mxc://chat/" + id)));
        return new JSONObject().put("room_id", id).put("membership", "join").put("state", state);
    }

    static JSONObject message(int seq) throws Exception {
        return new JSONObject().put("event_id", "$" + seq).put("type", "m.room.message")
                .put("seq_id", "r.s" + seq).put("sender", "peer").put("origin_server_ts", 1000 + seq)
                .put("content", new JSONObject().put("msgtype", "m.text").put("body", "message " + seq));
    }

    @Test public void traverseOnceResumeAtFailedPageAndPinOnlyVisibleRooms() throws Exception {
        ChatCatalog catalog = new ChatCatalog(empty("me"));
        ChatRoomPages pages = new ChatRoomPages();
        JSONObject first = new JSONObject().put("rooms", new JSONArray().put(room("a"))
                .put(room("hidden").put("hidden", true))).put("next_batch", "after-a");
        JSONObject last = new JSONObject().put("rooms", new JSONArray().put(room("a")).put(room("b"))
                .put(room("invite").put("membership", "invite")));
        List<String> calls = new ArrayList<>();
        ChatRoomPages.Source source = cursor -> {
            calls.add(cursor);
            if (calls.size() == 2) throw new IOException();
            return cursor == null ? first : last;
        };
        assertThrows(IOException.class, () -> pages.collect(catalog, source));
        pages.collect(catalog, source);
        pages.collect(catalog, source);
        assertEquals(Arrays.asList(null, "after-a", "after-a"), calls);
        catalog.pins(new JSONObject().put("rooms", new JSONArray().put("hidden").put("b").put("b")), true);
        ChatCache snapshot = catalog.snapshot();
        assertEquals(2, snapshot.rooms.size());
        assertEquals("b", snapshot.rooms.get(0).id);
        assertTrue(snapshot.rooms.get(0).pinned);
        assertFalse(snapshot.rooms.get(1).pinned);
        assertEquals("mxc://chat/b", snapshot.rooms.get(0).avatar);
    }

    @Test public void requestOnlyMissingJoinedRoomStateOnce() throws Exception {
        ChatCatalog catalog = new ChatCatalog(empty("me"));
        catalog.add(room("known"));
        catalog.add(room("other").put("membership", "leave"));
        catalog.add(room("missing").put("state", new JSONArray()));
        JSONObject response = room("missing");
        List<String> requests = new ArrayList<>();
        ChatRoomPages.Source source = id -> { requests.add(id); return response; };
        catalog.resolveMissing(source);
        catalog.resolveMissing(source);
        assertEquals(Collections.singletonList("missing"), requests);
        assertEquals(2, catalog.snapshot().rooms.size());
    }

    @Test public void cyclicRoomCursorDoesNotLoopOrRetryCompletedPages() throws Exception {
        ChatRoomPages pages = new ChatRoomPages();
        ChatCatalog catalog = new ChatCatalog(empty("me"));
        JSONObject same = new JSONObject().put("rooms", new JSONArray()).put("next_batch", "same");
        List<String> calls = new ArrayList<>();
        ChatRoomPages.Source source = cursor -> { calls.add(cursor); return same; };
        assertThrows(IOException.class, () -> pages.collect(catalog, source));
        assertThrows(IOException.class, () -> pages.collect(catalog, source));
        assertEquals(Arrays.asList(null, "same"), calls);
    }

    @Test public void boundedRequestsSkipSeparateKnownSpansAndStopAtEnd() throws Exception {
        ChatHistoryCursor cursor = new ChatHistoryCursor(null);
        cursor.head(100);
        for (int i = 0; i <= 100; i++) if (i <= 60 || i == 70 || i >= 81) cursor.observe(i);
        assertTrue(cursor.parameters().endsWith("before=10&seq=80"));
        for (int i = 76; i <= 80; i++) cursor.observe(i);
        assertTrue(cursor.parameters().endsWith("before=5&seq=75"));
        JSONArray events = new JSONArray();
        for (int i = 75; i >= 71; i--) events.put(message(i));
        cursor.advance(events);
        assertTrue(cursor.parameters().endsWith("before=9&seq=69"));
        assertThrows(IOException.class, () -> cursor.advance(events));
        assertTrue(cursor.parameters().endsWith("before=9&seq=69"));
        cursor.advance(new JSONArray().put(message(61)));
        assertTrue(cursor.done());
        assertThrows(IOException.class, cursor::parameters);
    }

    @Test public void sharedResultsPreservePinsRedactionsEditsAndThreadStreams() throws Exception {
        ChatCatalog catalog = new ChatCatalog(empty("me"));
        JSONObject raw = room("one");
        raw.getJSONArray("state").put(new JSONObject().put("type", "m.room.pinned_events")
                .put("content", new JSONObject().put("pinned", new JSONArray().put("$9"))));
        JSONObject root = message(9).put("unsigned", new JSONObject().put("m.relations",
                new JSONObject().put("m.thread", new JSONObject().put("count", 1))));
        catalog.add(raw.put("chunk", new JSONArray().put(root).put(message(10))));
        ChatHistory history = catalog.histories.get("one");
        assertTrue(history.pending().parameters().endsWith("seq=8"));
        JSONObject edit = message(8);
        edit.getJSONObject("content").put("m.new_content", new JSONObject().put("msgtype", "m.text")
                .put("body", "replacement")).put("m.relates_to", new JSONObject()
                .put("event_id", "$7").put("rel_type", "m.replace"));
        JSONObject deletion = new JSONObject().put("type", "m.room.redaction").put("redacts", "$6").put("seq_id", 5);
        history.ingest(new JSONArray().put(edit).put(message(7)).put(deletion).put(message(6))
                .put(message(6)).put(message(0)), history.pending());
        assertTrue(history.pending().parameters().endsWith("parent=r.s9"));
        history.ingest(new JSONArray(), history.pending());
        assertNull(history.pending());
        ChatCache shared = catalog.snapshot();
        shared.prepareBrowse();
        assertEquals(4, shared.browse.messages.size());
        assertEquals(1, shared.browse.pins.size());
        assertTrue(shared.browse.pins.get(0).message.threadRoot);
        ChatCache local = empty("me");
        ChatCache merged = ChatCatalog.overlay(local, shared, "one");
        assertEquals(shared.index.ids, merged.index.ids);
        assertEquals(1, merged.index.search(new ChatQuery("replacement")).size());
        assertFalse(merged.index.ids.contains("$6"));
        assertEquals(0, ChatCatalog.overlay(empty("other"), shared, "one").index.totalMessages());
    }

    @Test public void rejectsWrongRoomAndInvalidCursorWithoutAdvancing() throws Exception {
        ChatHistory history = new ChatHistory(ChatRoomState.read(room("one"), "me", null));
        history.main.head(40);
        JSONArray wrong = new JSONArray().put(message(38).put("room_id", "two"));
        assertThrows(IOException.class, () -> history.ingest(wrong, history.main));
        assertTrue(history.main.parameters().endsWith("seq=40"));
        assertEquals(-1, ChatHistoryCursor.sequence("broken"));
        assertEquals(42, ChatHistoryCursor.sequence("x.t3.s42"));
    }
}
