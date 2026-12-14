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

    boolean preload(ChatCatalog catalog) {
        if (restored || store == null) return false;
        catalog.seedRooms();
        store.restore(catalog);
        catalog.suppressLocalRemovals();
        return true;
    }

    boolean fresh(ChatCache cache) {
        return store != null && store.fresh(System.currentTimeMillis(), cache.roomById.keySet());
    }

    void sync(ChatCatalog catalog, boolean complete, long refreshed) {
        if (store == null) return;
        store.reconcile(catalog, complete, 0);
        if (!restored) {
            store.restore(catalog);
            restored = complete;
        }
        catalog.suppressLocalRemovals();
        store.saveAll(catalog);
        // Only trust discovery freshness after all corresponding rows are durable.
        if (refreshed > 0) store.reconcile(catalog, complete, refreshed);
        bytes = file.length();
    }

    void enable(ChatCatalog catalog, long refreshed) {
        if (store == null) connect();
        sync(catalog, refreshed > 0, refreshed);
    }

    void savePage(ChatHistory history, ChatCatalog catalog) {
        if (store == null) return;
        if (history.inaccessible) store.reconcile(catalog, false, 0);
        else store.savePage(history);
        bytes = file.length();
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
        restored = false;
        if (database != null) {
            database.close();
            database = null;
        }
    }
}
