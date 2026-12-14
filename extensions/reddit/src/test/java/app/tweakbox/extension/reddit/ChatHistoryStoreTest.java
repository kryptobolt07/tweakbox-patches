package app.tweakbox.extension.reddit;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.Collections;

import static app.tweakbox.extension.reddit.ChatHistoryTest.*;
import static org.junit.Assert.*;

public class ChatHistoryStoreTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    private File file(String owner) { return new File(folder.getRoot(), ChatHistoryStore.filename(owner)); }

    private static ChatCatalog catalog(int head) throws Exception {
        ChatCatalog catalog = new ChatCatalog(empty("me"));
        catalog.add(room("one").put("last_seq_id", head));
        return catalog;
    }

    private static void page(ChatHistory room, int... seq) throws Exception {
        JSONArray events = new JSONArray();
        for (int n : seq) events.put(message(n));
        room.ingest(events, room.pending());
    }

    @Test public void restartResumesAtHoleAndNewHeadSkipsSavedPrefix() throws Exception {
        try (HistoryTestDatabase db = new HistoryTestDatabase(file("me"))) {
            ChatHistoryStore store = new ChatHistoryStore(db);
            ChatCatalog catalog = catalog(8);
            ChatHistory room = catalog.histories.get("one");
            page(room, 8, 7, 6);
            store.savePage(room);
            store.savePage(room);
            assertEquals(3, db.count("message"));
            store.reconcile(catalog, true, 1000);
        }
        try (HistoryTestDatabase db = new HistoryTestDatabase(file("me"))) {
            ChatHistoryStore store = new ChatHistoryStore(db);
            ChatCatalog catalog = catalog(8);
            store.restore(catalog);
            assertTrue(store.fresh(2000, Collections.singleton("one")));
            assertFalse(store.fresh(2000, Collections.emptySet()));
            assertFalse(store.fresh(700000, Collections.singleton("one")));
            ChatHistory room = catalog.histories.get("one");
            assertTrue(room.pending().parameters().endsWith("seq=5"));
            assertEquals(3, catalog.snapshot().index.totalMessages());
            page(room, 5, 4, 3, 2, 1, 0);
            store.savePage(room);
        }
        try (HistoryTestDatabase db = new HistoryTestDatabase(file("me"))) {
            ChatHistoryStore store = new ChatHistoryStore(db);
            ChatCatalog same = catalog(8);
            store.restore(same);
            assertNull(same.histories.get("one").pending());
            assertEquals(9, same.snapshot().index.totalMessages());
            ChatCatalog newer = catalog(10);
            store.restore(newer);
            ChatHistory room = newer.histories.get("one");
            assertTrue(room.pending().parameters().endsWith("before=2&seq=10"));
            page(room, 10, 9);
            assertNull(room.pending());
        }
    }

    @Test public void failedCoverageWriteRollsBackMessagesAndSdkEvictionReopensGap() throws Exception {
        try (HistoryTestDatabase db = new HistoryTestDatabase(file("me"))) {
            ChatHistoryStore store = new ChatHistoryStore(db);
            ChatHistory room = catalog(4).histories.get("one");
            room.main.observe(4);
            page(room, 3, 2);
            store.savePage(room);
            db.failStream = true;
            page(room, 1, 0);
            assertThrows(IllegalStateException.class, () -> store.savePage(room));
        }
        try (HistoryTestDatabase db = new HistoryTestDatabase(file("me"))) {
            ChatCatalog catalog = catalog(4);
            new ChatHistoryStore(db).restore(catalog);
            assertEquals(2, db.count("message"));
            ChatHistory room = catalog.histories.get("one");
            assertTrue(room.pending().parameters().endsWith("before=1&seq=4"));
            room.main.observe(4);
            assertTrue(room.pending().parameters().endsWith("seq=1"));
        }
    }

    @Test public void tenThousandMessagesUseOneStreamAndNoReplayedPages() throws Exception {
        final int size = 10000;
        File path = file("me");
        try (HistoryTestDatabase db = new HistoryTestDatabase(path)) {
            ChatHistoryStore store = new ChatHistoryStore(db);
            ChatHistory room = catalog(size - 1).histories.get("one");
            for (int top = size - 1; top >= 0; top -= 100) {
                JSONArray events = new JSONArray();
                for (int i = top; i > top - 100; i--) events.put(message(i));
                room.ingest(events, room.pending());
                store.savePage(room);
            }
            assertEquals(size, db.count("message"));
            assertEquals(1, db.count("stream"));
            db.read("SELECT positions FROM stream", row -> assertEquals("0:9999", row.text(0)));
        }
        try (HistoryTestDatabase db = new HistoryTestDatabase(path)) {
            ChatCatalog catalog = catalog(size - 1);
            long start = System.nanoTime();
            new ChatHistoryStore(db).restore(catalog);
            ChatCache restored = catalog.snapshot();
            long elapsed = (System.nanoTime() - start) / 1000000;
            assertNull(catalog.histories.get("one").pending());
            assertEquals(size, restored.index.totalMessages());
            assertEquals(1, restored.index.search(new ChatQuery("message 9999")).size());
            System.out.println("Synthetic short messages: " + path.length() + " bytes, restore and index "
                    + elapsed + " ms");
        }
    }

    @Test public void deletionRevocationAndAccountSeparation() throws Exception {
        assertFalse(file("secret-owner").getName().contains("secret-owner"));
        try (HistoryTestDatabase db = new HistoryTestDatabase(file("me"))) {
            ChatHistoryStore store = new ChatHistoryStore(db);
            ChatCatalog catalog = catalog(1);
            page(catalog.histories.get("one"), 1, 0);
            store.saveAll(catalog);
            store.clearRoom("one");
            assertEquals(0, db.count("message"));
            assertEquals(0, db.count("stream"));
            store.saveAll(catalog);
            assertEquals(0, db.count("message"));
            ChatHistory room = catalog(1).histories.get("one");
            page(room, 1, 0);
            store.savePage(room);
            assertEquals(2, db.count("message"));
            catalog.histories.get("one").inaccessible = true;
            store.reconcile(catalog, false, 0);
            assertEquals(0, db.count("message"));
            assertEquals(0, db.count("stream"));
        }
        try (HistoryTestDatabase db = new HistoryTestDatabase(file("other"))) {
            new ChatHistoryStore(db);
            assertEquals(0, db.count("room"));
        }
    }

    @Test public void redactionsEditsAndThreadCursorsSurviveRestart() throws Exception {
        try (HistoryTestDatabase db = new HistoryTestDatabase(file("me"))) {
            ChatHistoryStore store = new ChatHistoryStore(db);
            ChatHistory history = catalog(3).histories.get("one");
            JSONObject edit = message(3);
            edit.getJSONObject("content").put("m.new_content", new JSONObject().put("msgtype", "m.text")
                    .put("body", "new version")).put("m.relates_to", new JSONObject()
                    .put("event_id", "$2").put("rel_type", "m.replace"));
            JSONObject thread = message(2).put("unsigned", new JSONObject().put("m.relations",
                    new JSONObject().put("m.thread", new JSONObject().put("count", 1))));
            history.ingest(new JSONArray().put(edit).put(thread).put(message(1)).put(message(0)), history.pending());
            store.savePage(history);
            history.suppress("$1");
            history.ingest(new JSONArray(), history.pending());
            store.savePage(history);
            db.read("SELECT body FROM message WHERE event='$1'", row -> assertNull(row.text(0)));
            db.read("SELECT body FROM message WHERE event='$2'", row -> assertEquals("new version", row.text(0)));
        }
        try (HistoryTestDatabase db = new HistoryTestDatabase(file("me"))) {
            ChatCatalog catalog = catalog(3);
            new ChatHistoryStore(db).restore(catalog);
            assertNull(catalog.histories.get("one").pending());
            ChatCache cache = catalog.snapshot();
            assertFalse(cache.index.ids.contains("$1"));
            assertEquals(1, cache.index.search(new ChatQuery("new version")).size());
            assertEquals(1, cache.index.search(new ChatQuery("has:thread")).size());
        }
    }
}
