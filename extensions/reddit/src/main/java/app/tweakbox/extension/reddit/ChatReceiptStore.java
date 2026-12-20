package app.tweakbox.extension.reddit;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Per-account SQLite store for confirmed chat read times. */
final class ChatReceiptStore {
    static final class Stats {
        final long messages;
        final long rooms;
        final long bytes;

        Stats(long messages, long rooms, long bytes) {
            this.messages = messages;
            this.rooms = rooms;
            this.bytes = bytes;
        }
    }

    private static final String PREFIX = "chat-receipts-";
    private static final String SUFFIX = ".db";
    private static final String INSERT_RECEIPT =
            "INSERT OR IGNORE INTO receipt(room, stream, event, reader, seen) VALUES(?,?,?,?,?)";
    private static final String SELECT_WATERMARK =
            "SELECT sent, seen FROM watermark WHERE room=? AND stream=? AND reader=?";
    private static final String UPSERT_WATERMARK =
            "INSERT OR REPLACE INTO watermark(room, stream, reader, sent, seen) VALUES(?,?,?,?,?)";

    private final ChatHistoryStore.Database database;

    ChatReceiptStore(ChatHistoryStore.Database database) {
        this(database, false);
    }

    ChatReceiptStore(ChatHistoryStore.Database database, boolean readOnly) {
        this.database = database;
        if (readOnly) return;
        database.transaction(() -> {
            database.write("CREATE TABLE IF NOT EXISTS receipt ("
                    + "room TEXT NOT NULL, "
                    + "stream TEXT NOT NULL, "
                    + "event TEXT NOT NULL, "
                    + "reader TEXT NOT NULL, "
                    + "seen INTEGER NOT NULL, "
                    + "PRIMARY KEY (room, stream, event, reader))");
            database.write("CREATE INDEX IF NOT EXISTS receipt_room ON receipt (room)");
            database.write("CREATE TABLE IF NOT EXISTS watermark ("
                    + "room TEXT NOT NULL, "
                    + "stream TEXT NOT NULL, "
                    + "reader TEXT NOT NULL, "
                    + "sent INTEGER NOT NULL, "
                    + "seen INTEGER NOT NULL, "
                    + "PRIMARY KEY (room, stream, reader))");
        });
    }

    static String filename(String me) {
        if (me == null || me.isEmpty()) return null;
        String digest = ArchiveStore.digest(me);
        if (digest == null || digest.isEmpty()) return null;
        return PREFIX + digest + SUFFIX;
    }

    static File file(Context context, String me) {
        if (context == null) return null;
        String name = filename(me);
        if (name == null) return null;
        File dir = context.getNoBackupFilesDir();
        return dir == null ? null : new File(dir, name);
    }

    static File[] files(Context context) {
        if (context == null) return new File[0];
        File dir = context.getNoBackupFilesDir();
        if (dir == null || !dir.isDirectory()) return new File[0];
        File[] list = dir.listFiles((unused, name) -> name != null && name.startsWith(PREFIX) && name.endsWith(SUFFIX));
        return list == null ? new File[0] : list;
    }

    static boolean hasFiles(Context context) {
        return files(context).length > 0;
    }

    static Stats stats(Context context) {
        long messages = 0L;
        long rooms = 0L;
        long bytes = 0L;
        for (File file : files(context)) {
            bytes += fileSize(file);
            bytes += fileSize(new File(file.getPath() + "-journal"));
            bytes += fileSize(new File(file.getPath() + "-wal"));
            try (ChatHistoryDatabase db = new ChatHistoryDatabase(file, true)) {
                long[] pair = new ChatReceiptStore(db, true).totals();
                messages += pair[0];
                rooms += pair[1];
            } catch (RuntimeException failure) {
                ChatSearch.logFailure("Could not read saved receipt stats", failure);
            }
        }
        return new Stats(messages, rooms, bytes);
    }

    static boolean deleteAll(Context context) {
        boolean ok = true;
        for (File file : files(context)) {
            if (!SQLiteDatabase.deleteDatabase(file)) {
                ok = false;
            }
        }
        return ok;
    }

    private static long fileSize(File file) {
        return file != null && file.isFile() ? file.length() : 0L;
    }

    void record(String room, String stream, String reader, long targetSent, long seenTs, List<String> eventIds) {
        if (room == null || room.isEmpty() || stream == null || stream.isEmpty()
                || reader == null || reader.isEmpty() || targetSent <= 0L || seenTs <= 0L) {
            return;
        }
        database.transaction(() -> {
            if (eventIds != null) {
                for (String eventId : eventIds) {
                    if (eventId != null && !eventId.isEmpty()) {
                        database.write(INSERT_RECEIPT, room, stream, eventId, reader, seenTs);
                    }
                }
            }
            boolean[] found = {false};
            long[] old = {0L, 0L};
            database.read(SELECT_WATERMARK, row -> {
                found[0] = true;
                old[0] = row.number(0);
                old[1] = row.number(1);
                return false;
            }, room, stream, reader);
            if (!found[0] || targetSent > old[0] || (targetSent == old[0] && seenTs > old[1])) {
                database.write(UPSERT_WATERMARK, room, stream, reader, targetSent, seenTs);
            }
        });
    }

    Map<String, ChatReceipts.Readers> loadRoom(String room) {
        Map<String, ChatReceipts.Readers> result = new HashMap<>();
        if (room == null || room.isEmpty()) return result;
        database.read("SELECT event, reader, seen FROM receipt WHERE room=?", row -> {
            String event = row.text(0);
            String reader = row.text(1);
            long seen = row.number(2);
            if (event != null && !event.isEmpty() && reader != null && !reader.isEmpty() && seen > 0L) {
                result.computeIfAbsent(event, unused -> new ChatReceipts.Readers()).add(reader, seen);
            }
            return true;
        }, room);
        return result;
    }

    Map<String, Long> watermarks(String room) {
        Map<String, Long> result = new HashMap<>();
        if (room == null || room.isEmpty()) return result;
        database.read("SELECT stream, reader, sent FROM watermark WHERE room=?", row -> {
            String stream = row.text(0);
            String reader = row.text(1);
            long sent = row.number(2);
            if (stream != null && !stream.isEmpty() && reader != null && !reader.isEmpty()) {
                result.put(stream + "\0" + reader, sent);
            }
            return true;
        }, room);
        return result;
    }

    long[] totals() {
        long[] result = {0L, 0L};
        database.read("SELECT count(*), count(DISTINCT room) FROM (SELECT DISTINCT room, event FROM receipt)", row -> {
            result[0] = row.number(0);
            result[1] = row.number(1);
            return false;
        });
        return result;
    }
}
