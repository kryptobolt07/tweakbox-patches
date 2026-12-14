package app.tweakbox.extension.reddit;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** One private SQLite file per Matrix account. All methods run on the directory writer. */
final class ChatHistoryStore {
    interface Row {
        String text(int index);
        long number(int index);
    }
    interface Reader { void accept(Row row); }
    interface Database extends AutoCloseable {
        void write(String sql, Object... values);
        void read(String sql, Reader reader, String... values);
        void transaction(Runnable work);
        @Override void close();
    }

    private static final long FRESH_MS = 10 * 60_000L;
    private static final String MESSAGE = "INSERT OR REPLACE INTO message VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
    private static final String STREAM = "INSERT OR REPLACE INTO stream VALUES(?,?,?,?)";
    private final Database db;
    private final Map<String, Long> ids = new HashMap<>();
    private final Set<String> excluded = new HashSet<>();
    private final Map<Long, ChatHistory> loaded = new HashMap<>();
    private long lastSync;
    private long nextId;

    static String filename(String me) {
        if (me == null || me.isEmpty()) throw new IllegalArgumentException();
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(
                    ("matrix.redditspace.com\0" + me).getBytes(StandardCharsets.UTF_8));
            StringBuilder name = new StringBuilder("chat-search-");
            for (byte b : hash) name.append(Integer.toHexString(256 + (b & 255)).substring(1));
            return name.append(".db").toString();
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    ChatHistoryStore(Database db) {
        this.db = db;
        db.transaction(() -> {
            db.write("CREATE TABLE IF NOT EXISTS metadata(version INTEGER PRIMARY KEY, refreshed INTEGER)");
            db.write("INSERT OR IGNORE INTO metadata VALUES(1,0)");
            db.write("CREATE TABLE IF NOT EXISTS room(id INTEGER PRIMARY KEY, name TEXT UNIQUE, disabled INTEGER)");
            db.write("CREATE TABLE IF NOT EXISTS message(r INTEGER, event TEXT, sender TEXT, sent INTEGER,"
                    + "body TEXT, media TEXT, url TEXT, w INTEGER, h INTEGER, root INTEGER, deleted INTEGER,"
                    + "edit TEXT, edited INTEGER, display TEXT, PRIMARY KEY(r,event)) WITHOUT ROWID");
            db.write("CREATE TABLE IF NOT EXISTS stream(r INTEGER, parent TEXT, head INTEGER, positions TEXT,"
                    + "PRIMARY KEY(r,parent)) WITHOUT ROWID");
        });
        db.read("SELECT refreshed FROM metadata WHERE version=1", row -> lastSync = row.number(0));
        db.read("SELECT id,name,disabled FROM room", row -> {
            ids.put(row.text(1), row.number(0));
            nextId = Math.max(nextId, row.number(0));
            if (row.number(2) != 0) excluded.add(row.text(1));
        });
    }

    boolean fresh(long now, Set<String> visible) {
        return lastSync > 0 && now >= lastSync && now - lastSync < FRESH_MS
                && !ids.isEmpty() && visible.containsAll(ids.keySet());
    }

    void clearRoom(String room) {
        db.transaction(() -> {
            long id = identify(room);
            removeRows(id);
            db.write("UPDATE room SET disabled=1 WHERE id=?", id);
        });
        excluded.add(room);
        loaded.remove(ids.get(room));
    }

    private void removeRows(long id) {
        db.write("DELETE FROM message WHERE r=?", id);
        db.write("DELETE FROM stream WHERE r=?", id);
    }

    private long identify(String room) {
        Long id = ids.get(room);
        if (id == null) {
            id = ++nextId;
            db.write("INSERT INTO room VALUES(?,?,0)", id, room);
            ids.put(room, id);
        }
        return id;
    }

    /** Drop revoked rooms, including their coverage. Absence on a partial directory is not revocation. */
    void reconcile(ChatCatalog catalog, boolean complete, long refreshed) {
        Set<String> purge = new HashSet<>();
        for (String room : ids.keySet()) {
            if (catalog.excluded(room) || (complete && !catalog.histories.containsKey(room))) purge.add(room);
        }
        db.transaction(() -> {
            for (String room : purge) {
                long id = ids.get(room);
                removeRows(id);
                db.write("DELETE FROM room WHERE id=?", id);
            }
            if (refreshed > 0) db.write("UPDATE metadata SET refreshed=? WHERE version=1", refreshed);
        });
        for (String room : purge) {
            loaded.remove(ids.remove(room));
            excluded.remove(room);
        }
        if (refreshed > 0) lastSync = refreshed;
    }

    void restore(ChatCatalog catalog) {
        Map<Long, ChatHistory> rooms = new HashMap<>();
        for (Map.Entry<String, Long> entry : ids.entrySet()) {
            String id = entry.getKey();
            ChatHistory history = catalog.histories.get(id);
            if (history == null || loaded.get(entry.getValue()) == history || catalog.excluded(id) || excluded.contains(id)) continue;
            rooms.put(entry.getValue(), history);
        }
        if (rooms.isEmpty()) return;
        db.read("SELECT r,parent,head,positions FROM stream", row -> {
            ChatHistory history = rooms.get(row.number(0));
            if (history == null) return;
            String parent = row.text(1);
            ChatHistoryCursor cursor = parent.isEmpty() ? history.main
                    : history.threads.computeIfAbsent(parent, ChatHistoryCursor::new);
            cursor.restore(row.number(2), row.text(3));
        });
        db.read("SELECT r,event,sender,sent,body,media,url,w,h,root,deleted,edit,edited,display FROM message", row -> {
            ChatHistory history = rooms.get(row.number(0));
            if (history == null) return;
            String id = row.text(1);
            if (row.number(10) != 0) {
                history.suppress(id);
                history.dirty.remove(id);
                return;
            }
            String edit = row.text(11);
            long before = history.weight;
            history.restore(id, row.number(3) > 0 ? message(history, row, id, row.number(3)) : null,
                    edit == null ? null : message(history, row, edit, row.number(12)), row.number(9) != 0);
            catalog.weight += history.weight - before;
        });
        loaded.putAll(rooms);
    }

    private static ChatSearchIndex.Message message(ChatHistory history, Row row, String id, long sent) {
        String sender = row.text(2);
        ChatRoomState state = history.state;
        return new ChatSearchIndex.Message(id, sender, state.names.getOrDefault(sender, row.text(13)), sent,
                row.text(4), state.portraits.get(sender), state.room.id, state.room.name, row.text(5),
                row.text(6), (int) row.number(7), (int) row.number(8), history.pins.contains(id));
    }

    void saveAll(ChatCatalog catalog) {
        db.transaction(() -> {
            for (ChatHistory history : catalog.histories.values()) {
                String room = history.state.room.id;
                if (!catalog.excluded(room) && !excluded.contains(room)) write(history);
            }
        });
        for (ChatHistory history : catalog.histories.values()) {
            if (!excluded.contains(history.state.room.id)) history.saved();
        }
    }

    void savePage(ChatHistory history) {
        String room = history.state.room.id;
        db.transaction(() -> {
            write(history);
            if (excluded.contains(room)) db.write("UPDATE room SET disabled=0 WHERE id=?", ids.get(room));
        });
        excluded.remove(room);
        history.saved();
    }

    private void write(ChatHistory history) {
        long id = identify(history.state.room.id);
        for (String key : history.dirty) writeMessage(history, id, key);
        stream(id, "", history.main);
        for (Map.Entry<String, ChatHistoryCursor> entry : history.threads.entrySet()) {
            stream(id, entry.getKey(), entry.getValue());
        }
    }

    private void stream(long room, String parent, ChatHistoryCursor cursor) {
        if (cursor.changed) db.write(STREAM, room, parent, cursor.ceiling(), cursor.ranges());
    }

    private void writeMessage(ChatHistory history, long room, String key) {
        ChatSearchIndex.Message original = history.original(key);
        ChatSearchIndex.Message edit = history.replacement(key);
        ChatSearchIndex.Message body = edit != null ? edit : original;
        db.write(MESSAGE, room, key, body == null ? null : body.senderId, original == null ? 0 : original.timestamp,
                body == null ? null : body.body, body == null || body.media.isEmpty() ? null : body.media,
                body == null || body.mediaUrl.isEmpty() ? null : body.mediaUrl,
                body == null ? 0 : body.mediaWidth, body == null ? 0 : body.mediaHeight,
                history.root(key) ? 1 : 0, history.deleted(key) ? 1 : 0, edit == null ? null : edit.id,
                edit == null ? 0 : edit.timestamp, body == null ? null : body.sender);
    }
}
