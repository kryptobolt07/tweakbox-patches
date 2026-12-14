package app.tweakbox.extension.reddit;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

import java.io.File;

/** Account lifetime and opt-in. No disk work on the UI thread, including size reporting. */
final class ChatStorage {
    private File file;
    private ChatHistoryDatabase database;
    private ChatHistoryStore store;
    private boolean restored;
    private boolean listed;
    volatile boolean enabled;
    volatile boolean decided;
    volatile boolean error;
    volatile long bytes;

    void open(Context context, String me) {
        File target = new File(context.getNoBackupFilesDir(), ChatHistoryStore.filename(me));
        if (file != null && !file.equals(target)) throw new IllegalStateException();
        file = target;
        if (file.exists() && store == null) connect();
    }

    private void connect() {
        database = new ChatHistoryDatabase(file);
        store = new ChatHistoryStore(database);
        enabled = decided = true;
        bytes = file.length();
        error = false;
    }

    /** Once per opened file, before this session's live sources are applied. */
    void directory(ChatCatalog catalog, ChatRoomPages pages) {
        if (store == null || listed) return;
        store.directory(catalog.rooms, pages, System.currentTimeMillis());
        listed = true;
    }

    void preload(ChatCatalog catalog) {
        if (restored || store == null) return;
        catalog.seedRooms();
        store.restore(catalog);
        catalog.suppressLocalRemovals();
    }

    /** Save the rooms changed so far and where the traversal continues. */
    void saveDirectory(ChatCatalog catalog, ChatRoomPages pages) {
        if (store == null) return;
        store.saveDirectory(catalog.rooms, pages);
        bytes = file.length();
    }

    void sync(ChatCatalog catalog, ChatRoomPages pages) {
        if (store == null) return;
        store.reconcile(catalog);
        if (!restored) {
            store.restore(catalog);
            restored = pages.resting();
        }
        catalog.suppressLocalRemovals();
        store.saveAll(catalog);
        saveDirectory(catalog, pages);
    }

    void enable(ChatCatalog catalog, ChatRoomPages pages) {
        if (store == null) connect();
        // The file can be new or older than this session. Write every room once.
        listed = true;
        catalog.rooms.rewrite();
        sync(catalog, pages);
    }

    void savePage(ChatHistory history) {
        if (store == null) return;
        store.savePage(history);
        bytes = file.length();
    }

    void purge(ChatCatalog catalog, ChatRoomPages pages) {
        if (store == null) return;
        store.reconcile(catalog);
        saveDirectory(catalog, pages);
    }

    void clear(String room) {
        if (room == null) {
            close();
            if (file != null && file.exists() && !SQLiteDatabase.deleteDatabase(file)) throw new IllegalStateException();
            bytes = 0;
            enabled = false;
            decided = true;
        } else {
            if (store == null) throw new IllegalStateException();
            store.clearRoom(room);
            bytes = file.length();
        }
        error = false;
    }

    void failure() {
        error = true;
        ChatSearch.logFailure("Chat history storage unavailable", null);
        close();
    }

    void close() {
        store = null;
        restored = listed = false;
        if (database != null) {
            database.close();
            database = null;
        }
    }
}
