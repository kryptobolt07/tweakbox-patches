package app.tweakbox.extension.reddit;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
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

    // Raise when stored directory rows change meaning. An unknown version starts a new traversal.
    private static final int DIRECTORY = 1;
    private static final String ROOM = "INSERT OR REPLACE INTO directory VALUES(?,?,?,?,?,?,?,?)";
    private static final String MESSAGE = "INSERT OR REPLACE INTO message VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
    private static final String STREAM = "INSERT OR REPLACE INTO stream VALUES(?,?,?,?)";
    private final Database db;
    private final Map<String, Long> ids = new HashMap<>();
    private final Set<String> excluded = new HashSet<>();
    private final Map<Long, ChatHistory> loaded = new HashMap<>();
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
            db.write("DROP TABLE IF EXISTS metadata");
            db.write("CREATE TABLE IF NOT EXISTS room(id INTEGER PRIMARY KEY, name TEXT UNIQUE, disabled INTEGER)");
            db.write("CREATE TABLE IF NOT EXISTS message(r INTEGER, event TEXT, sender TEXT, sent INTEGER,"
                    + "body TEXT, media TEXT, url TEXT, w INTEGER, h INTEGER, root INTEGER, deleted INTEGER,"
                    + "edit TEXT, edited INTEGER, display TEXT, PRIMARY KEY(r,event)) WITHOUT ROWID");
            db.write("CREATE TABLE IF NOT EXISTS stream(r INTEGER, parent TEXT, head INTEGER, positions TEXT,"
                    + "PRIMARY KEY(r,parent)) WITHOUT ROWID");
            db.write("CREATE TABLE IF NOT EXISTS directory(r INTEGER PRIMARY KEY, state INTEGER, kind TEXT,"
                    + "title TEXT, avatar TEXT, partner TEXT, community TEXT, active INTEGER)");
            db.write("CREATE TABLE IF NOT EXISTS progress(version INTEGER PRIMARY KEY, position TEXT,"
                    + "due INTEGER, partial INTEGER)");
        });
        db.read("SELECT id,name,disabled FROM room", row -> {
            ids.put(row.text(1), row.number(0));
            nextId = Math.max(nextId, row.number(0));
            if (row.number(2) != 0) excluded.add(row.text(1));
        });
    }

    /** Restore the directory before live sources, then the traversal position it belongs to. */
    void directory(ChatRooms rooms, ChatRoomPages pages, long now) {
        db.read("SELECT n.name,d.state,d.kind,d.title,d.avatar,d.partner,d.community,d.active "
                + "FROM directory d JOIN room n ON n.id=d.r", row -> rooms.restore(row.text(0), row.number(1),
                row.text(2), row.text(3), row.text(4), row.text(5), row.text(6), row.number(7)));
        db.read("SELECT position,due,partial FROM progress WHERE version=" + DIRECTORY,
                row -> pages.restore(row.text(0), row.number(1), row.number(2) != 0, now));
    }

    /** A page's rooms and the position after it commit together. Message rows are separate. */
    void saveDirectory(ChatRooms rooms, ChatRoomPages pages) {
        List<ChatRooms.Room> changed = rooms.changed();
        db.transaction(() -> {
            for (ChatRooms.Room room : changed) {
                db.write(ROOM, identify(room.id), room.encode(), optional(room.kind), optional(room.name),
                        optional(room.avatar), optional(room.partner), optional(room.community), room.active);
            }
            if (pages.due > 0) db.write("INSERT OR REPLACE INTO progress VALUES(?,?,?,?)",
                    DIRECTORY, pages.cursor(), pages.due, pages.partial() ? 1 : 0);
        });
        rooms.saved();
    }

    private static String optional(String value) { return value.isEmpty() ? null : value; }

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

    /**
     * Drop messages and coverage of rooms with confirmed loss of access. The directory keeps its row and status.
     * Absence from any listing is not evidence.
     */
    void reconcile(ChatCatalog catalog) {
        Set<Long> purge = new HashSet<>();
        for (Map.Entry<String, Long> entry : ids.entrySet()) {
            if (catalog.rooms.lost(entry.getKey())) purge.add(entry.getValue());
        }
        if (purge.isEmpty()) return;
        db.transaction(() -> { for (long id : purge) removeRows(id); });
        loaded.keySet().removeAll(purge);
    }

    void restore(ChatCatalog catalog) {
        Map<Long, ChatHistory> rooms = new HashMap<>();
        for (Map.Entry<String, Long> entry : ids.entrySet()) {
            String id = entry.getKey();
            ChatHistory history = catalog.histories.get(id);
            if (history == null || loaded.get(entry.getValue()) == history || excluded.contains(id)) continue;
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
                if (!catalog.rooms.lost(room) && !excluded.contains(room)) write(history);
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
