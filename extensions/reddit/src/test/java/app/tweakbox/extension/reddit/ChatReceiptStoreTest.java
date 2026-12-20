package app.tweakbox.extension.reddit;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

import static org.junit.Assert.*;

public class ChatReceiptStoreTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    private File file(String owner) {
        String name = ChatReceiptStore.filename(owner);
        assertNotNull(name);
        return new File(folder.getRoot(), name);
    }

    @Test public void recordAndReloadPreservesEarliestSeenTime() throws Exception {
        File path = file("me");
        try (HistoryTestDatabase db = new HistoryTestDatabase(path)) {
            ChatReceiptStore store = new ChatReceiptStore(db);
            store.record("room1", "room1", "alice", 200L, 500L, Arrays.asList("e1", "e2"));
            // Later receipt for the same event/reader must NOT overwrite earlier seen time.
            store.record("room1", "room1", "alice", 300L, 900L, Arrays.asList("e2", "e3"));
        }
        try (HistoryTestDatabase db = new HistoryTestDatabase(path)) {
            ChatReceiptStore store = new ChatReceiptStore(db);
            Map<String, ChatReceipts.Readers> loaded = store.loadRoom("room1");
            assertEquals(3, loaded.size());
            assertEquals(Long.valueOf(500L), loaded.get("e1").times.get("alice"));
            assertEquals(Long.valueOf(500L), loaded.get("e2").times.get("alice"));
            assertEquals(Long.valueOf(900L), loaded.get("e3").times.get("alice"));
            assertEquals(500L, loaded.get("e2").time);
            assertArrayEquals(new long[]{3L, 1L}, store.totals());
        }
    }

    @Test public void watermarkAdvancesMonotonically() throws Exception {
        File path = file("me");
        try (HistoryTestDatabase db = new HistoryTestDatabase(path)) {
            ChatReceiptStore store = new ChatReceiptStore(db);
            store.record("room1", "room1", "alice", 200L, 500L, Collections.singletonList("e1"));
            // Older targetSent must not rewind watermark.
            store.record("room1", "room1", "alice", 150L, 999L, Collections.emptyList());
            assertEquals(Long.valueOf(200L), store.watermarks("room1").get("room1\0alice"));

            // Same targetSent with newer seen advances seen without moving sent backwards.
            store.record("room1", "room1", "alice", 200L, 700L, Collections.emptyList());
            long[] stored = {0L, 0L};
            db.read("SELECT sent, seen FROM watermark WHERE room='room1' AND stream='room1' AND reader='alice'", row -> {
                stored[0] = row.number(0);
                stored[1] = row.number(1);
                return false;
            });
            assertArrayEquals(new long[]{200L, 700L}, stored);

            // Newer targetSent advances watermark.
            store.record("room1", "room1", "alice", 350L, 800L, Collections.singletonList("e2"));
            assertEquals(Long.valueOf(350L), store.watermarks("room1").get("room1\0alice"));
        }
    }

    @Test public void groupChatMultipleReadersAndTotalsCountDistinctEventsAndRooms() throws Exception {
        File path = file("me");
        try (HistoryTestDatabase db = new HistoryTestDatabase(path)) {
            ChatReceiptStore store = new ChatReceiptStore(db);
            store.record("group1", "group1", "alice", 200L, 400L, Collections.singletonList("e1"));
            store.record("group1", "group1", "bob", 200L, 650L, Collections.singletonList("e1"));
            store.record("group1", "group1|root", "bob", 300L, 700L, Collections.singletonList("t1"));
            store.record("dm2", "dm2", "carol", 100L, 200L, Collections.singletonList("d1"));

            Map<String, ChatReceipts.Readers> group = store.loadRoom("group1");
            assertEquals(2, group.size());
            ChatReceipts.Readers e1 = group.get("e1");
            assertEquals(2, e1.people.size());
            assertEquals(Long.valueOf(400L), e1.times.get("alice"));
            assertEquals(Long.valueOf(650L), e1.times.get("bob"));
            assertEquals(650L, e1.time);

            Map<String, Long> watermarks = store.watermarks("group1");
            assertEquals(Long.valueOf(200L), watermarks.get("group1\0alice"));
            assertEquals(Long.valueOf(200L), watermarks.get("group1\0bob"));
            assertEquals(Long.valueOf(300L), watermarks.get("group1|root\0bob"));

            // 3 distinct events (e1 counted once despite 2 readers, t1, d1) across 2 rooms.
            assertArrayEquals(new long[]{3L, 2L}, store.totals());
        }
    }

    @Test public void filenameHashesAccountIdAndRejectsEmpty() {
        assertNull(ChatReceiptStore.filename(null));
        assertNull(ChatReceiptStore.filename(""));
        String name = ChatReceiptStore.filename("@secret_user:matrix.redditspace.com");
        assertNotNull(name);
        assertTrue(name.startsWith("chat-receipts-"));
        assertTrue(name.endsWith(".db"));
        assertFalse(name.contains("secret_user"));
    }
}
