package app.tweakbox.extension.reddit;

import android.content.Context;
import android.database.Cursor;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateFormat;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Read and persist confirmed public read positions for the current account's outgoing events. */
final class ChatReceipts {
    static final long BURST_GAP_MS = 15L * 60_000L;
    private static final int RECENT_LIMIT = 250;
    private static final long BACKGROUND_DEBOUNCE_MS = 350L;

    enum Status {
        SEEN,
        NOT_SEEN,
        UNAVAILABLE
    }

    static final class Readers {
        final Set<String> people = new HashSet<>();
        final Map<String, Long> times = new HashMap<>();
        long time;

        void add(String reader, long seen) {
            if (reader == null || reader.isEmpty() || seen <= 0L) return;
            people.add(reader);
            Long existing = times.get(reader);
            if (existing == null || seen < existing) {
                times.put(reader, seen);
            }
            recomputeTime();
        }

        void recomputeTime() {
            long max = 0L;
            for (Long seen : times.values()) {
                if (seen != null && seen > max) max = seen;
            }
            time = max;
        }
    }

    static final class Inspection {
        final Status status;
        final Readers readers;

        Inspection(Status status, Readers readers) {
            this.status = status;
            this.readers = readers;
        }
    }

    static final class MessageRef {
        final String id;
        final String sender;
        final String stream;
        final long sent;
        final boolean redacted;

        MessageRef(String id, String sender, String stream, long sent, boolean redacted) {
            this.id = id;
            this.sender = sender;
            this.stream = stream;
            this.sent = sent;
            this.redacted = redacted;
        }
    }

    static final class LiveReceipt {
        final String stream;
        final String eventId;
        final String reader;
        final long targetSent;
        final long seen;

        LiveReceipt(String stream, String eventId, String reader, long targetSent, long seen) {
            this.stream = stream;
            this.eventId = eventId;
            this.reader = reader;
            this.targetSent = targetSent;
            this.seen = seen;
        }
    }

    static final class Attribution {
        final String stream;
        final String reader;
        final long targetSent;
        final long seen;
        final List<String> eventIds;

        Attribution(String stream, String reader, long targetSent, long seen, List<String> eventIds) {
            this.stream = stream;
            this.reader = reader;
            this.targetSent = targetSent;
            this.seen = seen;
            this.eventIds = eventIds;
        }
    }

    static final class RoomState {
        static final RoomState EMPTY = new RoomState(
                "",
                Collections.emptyMap(),
                Collections.emptyMap(),
                Collections.emptyMap(),
                Collections.emptyMap(),
                Collections.emptyMap(),
                Collections.emptyMap());

        private final String defaultStream;
        private final Map<String, Readers> all;
        private final Map<String, String> eventStream;
        private final Map<String, String> latestByStream;
        private final Map<String, Long> latestSentByStream;
        private final Map<String, Long> maxReceiptSentByStream;
        private final Map<String, Long> maxPeerSentByStream;

        RoomState(String defaultStream,
                  Map<String, Readers> all,
                  Map<String, String> eventStream,
                  Map<String, String> latestByStream,
                  Map<String, Long> latestSentByStream,
                  Map<String, Long> maxReceiptSentByStream,
                  Map<String, Long> maxPeerSentByStream) {
            this.defaultStream = defaultStream == null ? "" : defaultStream;
            this.all = all;
            this.eventStream = eventStream;
            this.latestByStream = latestByStream;
            this.latestSentByStream = latestSentByStream;
            this.maxReceiptSentByStream = maxReceiptSentByStream;
            this.maxPeerSentByStream = maxPeerSentByStream;
        }

        boolean isEmpty() {
            return all.isEmpty() && eventStream.isEmpty();
        }

        String streamOf(String eventId) {
            if (eventId != null) {
                String stream = eventStream.get(eventId);
                if (stream != null && !stream.isEmpty()) return stream;
            }
            return defaultStream;
        }

        Readers latestIndicator(String eventId, String liveLatestEventId, long liveLatestSentTs) {
            if (eventId == null) return null;
            String stream = streamOf(eventId);
            if (stream.isEmpty()) return null;
            String dbLatest = latestByStream.get(stream);
            long dbLatestSent = longOrZero(latestSentByStream, stream);
            String effectiveLatest = dbLatest;
            if (liveLatestEventId != null && stream.equals(streamOf(liveLatestEventId))
                    && liveLatestSentTs >= dbLatestSent) {
                effectiveLatest = liveLatestEventId;
            }
            if (!eventId.equals(effectiveLatest)) return null;
            Readers readers = all.get(eventId);
            return (readers != null && !readers.people.isEmpty()) ? readers : null;
        }

        Inspection inspect(String eventId, long sentTs) {
            if (eventId != null) {
                Readers readers = all.get(eventId);
                if (readers != null && !readers.people.isEmpty()) {
                    return new Inspection(Status.SEEN, readers);
                }
            }
            String stream = streamOf(eventId);
            long cutoff = Math.max(longOrZero(maxReceiptSentByStream, stream),
                    longOrZero(maxPeerSentByStream, stream));
            if (sentTs > 0L && cutoff > 0L && sentTs <= cutoff) {
                return new Inspection(Status.UNAVAILABLE, null);
            }
            return new Inspection(Status.NOT_SEEN, null);
        }
    }

    private static final class LoadedData {
        final List<MessageRef> messages;
        final List<LiveReceipt> receipts;

        LoadedData(List<MessageRef> messages, List<LiveReceipt> receipts) {
            this.messages = messages;
            this.receipts = receipts;
        }
    }

    private static final class Queue {
        static final ExecutorService IO = Executors.newSingleThreadExecutor();
        static final Handler UI = new Handler(Looper.getMainLooper());
    }

    // Touched only on Queue.IO.
    private static String openOwner;
    private static ChatHistoryDatabase openDb;
    private static ChatReceiptStore openStore;
    private static boolean openWritable;

    // Touched only on Queue.UI.
    private static final Map<String, Runnable> pendingBackground = new HashMap<>();

    private ChatReceipts() {}

    static void accept(Map<String, Readers> result, String me, String room, String stream, String parent,
                       String event, String author, String reader, long sent, long seen) {
        // Pagination fabricates a receipt for each sender at their own event timestamp.
        if (me == null || !me.equals(author) || reader == null || reader.isEmpty() || reader.equals(me)
                || event == null || sent <= 0 || seen <= sent) return;
        if (streamName(room, stream, parent) == null) return;
        Readers readers = result.computeIfAbsent(event, unused -> new Readers());
        readers.people.add(reader);
        Long existing = readers.times.get(reader);
        if (existing == null || seen > existing) {
            readers.times.put(reader, seen);
        }
        readers.time = Math.max(readers.time, seen);
    }

    static String streamName(String room, String rawStream, String parent) {
        if (room == null || rawStream == null) return null;
        if (room.equals(rawStream) || (room + "|main").equals(rawStream)) return room;
        if (parent != null && !parent.isEmpty() && (room + "|" + parent).equals(rawStream)) {
            return room + "|" + parent;
        }
        return null;
    }

    static String messageStream(String room, String parent) {
        return (parent == null || parent.isEmpty()) ? room : (room + "|" + parent);
    }

    static List<String> attributeBurst(String me, List<MessageRef> streamMessages, LiveReceipt receipt,
                                       long prevWatermarkSent, long trackingEnabledAt) {
        if (me == null || me.isEmpty() || receipt == null
                || receipt.reader == null || receipt.reader.isEmpty() || receipt.reader.equals(me)
                || receipt.targetSent <= 0L || receipt.seen <= receipt.targetSent) {
            return Collections.emptyList();
        }
        List<MessageRef> ordered = sortedNonRedacted(streamMessages);
        long lastReaderMsgTs = 0L;
        MessageRef target = null;
        for (MessageRef m : ordered) {
            if (receipt.eventId != null && receipt.eventId.equals(m.id)) {
                target = m;
            }
            if (receipt.reader.equals(m.sender) && m.sent <= receipt.targetSent && m.sent > lastReaderMsgTs) {
                lastReaderMsgTs = m.sent;
            }
        }
        long lowerBound = Math.max(lastReaderMsgTs, prevWatermarkSent);
        Set<String> attributed = new LinkedHashSet<>();
        if (target != null && me.equals(target.sender) && receipt.seen > receipt.targetSent) {
            attributed.add(receipt.eventId);
        }
        long nextBoundTs = receipt.targetSent;
        for (int i = ordered.size() - 1; i >= 0; i--) {
            MessageRef m = ordered.get(i);
            if (m.sent > receipt.targetSent) continue;
            if (m.sent <= lowerBound) break;
            if (receipt.reader.equals(m.sender)) break;
            if (!me.equals(m.sender)) continue;
            if (receipt.seen <= m.sent) continue;
            if (prevWatermarkSent > 0L) {
                attributed.add(m.id);
                nextBoundTs = m.sent;
            } else if ((trackingEnabledAt > 0L && m.sent >= trackingEnabledAt)
                    || (nextBoundTs - m.sent <= BURST_GAP_MS)) {
                attributed.add(m.id);
                nextBoundTs = m.sent;
            } else {
                break;
            }
        }
        return attributed.isEmpty() ? Collections.emptyList() : new ArrayList<>(attributed);
    }

    static RoomState resolve(String me, List<MessageRef> messages, List<LiveReceipt> liveReceipts,
                             Map<String, Readers> saved, Map<String, Long> watermarks,
                             long trackingEnabledAt, List<Attribution> outAttributions) {
        Map<String, MessageRef> unique = new LinkedHashMap<>();
        if (messages != null) {
            for (MessageRef m : messages) {
                if (m == null || m.id == null || m.id.isEmpty() || m.stream == null || m.stream.isEmpty()) continue;
                MessageRef existing = unique.get(m.id);
                if (existing == null || (!existing.redacted && (m.redacted || (existing.sent <= 0L && m.sent > 0L)))) {
                    unique.put(m.id, m);
                }
            }
        }

        Map<String, String> eventStream = new HashMap<>();
        Map<String, List<MessageRef>> byStream = new HashMap<>();
        Map<String, Long> maxPeerSentByStream = new HashMap<>();
        for (MessageRef m : unique.values()) {
            if (m.redacted || m.sent <= 0L) continue;
            eventStream.put(m.id, m.stream);
            byStream.computeIfAbsent(m.stream, unused -> new ArrayList<>()).add(m);
            if (m.sender != null && !m.sender.isEmpty() && (me == null || !me.equals(m.sender))) {
                updateMax(maxPeerSentByStream, m.stream, m.sent);
            }
        }

        Map<String, String> latestByStream = new HashMap<>();
        Map<String, Long> latestSentByStream = new HashMap<>();
        for (Map.Entry<String, List<MessageRef>> entry : byStream.entrySet()) {
            List<MessageRef> list = entry.getValue();
            sortMessages(list);
            MessageRef last = list.get(list.size() - 1);
            latestByStream.put(entry.getKey(), last.id);
            latestSentByStream.put(entry.getKey(), last.sent);
        }

        Map<String, Long> maxReceiptSentByStream = new HashMap<>();
        Map<String, Readers> live = new HashMap<>();
        Map<String, Long> safeWatermarks = watermarks == null ? Collections.emptyMap() : watermarks;
        Map<String, Readers> safeSaved = saved == null ? Collections.emptyMap() : saved;
        if (liveReceipts != null) {
            for (LiveReceipt receipt : liveReceipts) {
                if (receipt == null || receipt.stream == null || receipt.stream.isEmpty()
                        || receipt.reader == null || receipt.reader.isEmpty()
                        || (me != null && receipt.reader.equals(me))
                        || receipt.targetSent <= 0L || receipt.seen <= receipt.targetSent) {
                    continue;
                }
                if (receipt.eventId != null && !receipt.eventId.isEmpty() && !eventStream.containsKey(receipt.eventId)) {
                    eventStream.put(receipt.eventId, receipt.stream);
                }
                updateMax(maxReceiptSentByStream, receipt.stream, receipt.targetSent);
                long prevWatermark = longOrZero(safeWatermarks, receipt.stream + "\0" + receipt.reader);
                List<MessageRef> streamMsgs = byStream.getOrDefault(receipt.stream, Collections.emptyList());
                List<String> attributed = attributeBurst(me, streamMsgs, receipt, prevWatermark, trackingEnabledAt);
                for (String eventId : attributed) {
                    live.computeIfAbsent(eventId, unused -> new Readers()).add(receipt.reader, receipt.seen);
                }
                if (outAttributions != null) {
                    List<String> unsaved = new ArrayList<>();
                    for (String eventId : attributed) {
                        Readers existing = safeSaved.get(eventId);
                        if (existing == null || !existing.people.contains(receipt.reader)) {
                            unsaved.add(eventId);
                        }
                    }
                    if (!unsaved.isEmpty() || receipt.targetSent > prevWatermark) {
                        outAttributions.add(new Attribution(
                                receipt.stream, receipt.reader, receipt.targetSent, receipt.seen,
                                unsaved.isEmpty() ? Collections.emptyList() : unsaved));
                    }
                }
            }
        }

        Map<String, Readers> all = new HashMap<>();
        if (saved != null) {
            for (Map.Entry<String, Readers> entry : saved.entrySet()) {
                Readers src = entry.getValue();
                if (entry.getKey() == null || src == null || src.people.isEmpty()) continue;
                Readers copy = new Readers();
                for (Map.Entry<String, Long> t : src.times.entrySet()) {
                    copy.add(t.getKey(), t.getValue() == null ? 0L : t.getValue());
                }
                for (String person : src.people) {
                    if (!copy.times.containsKey(person) && src.time > 0L) {
                        copy.add(person, src.time);
                    }
                }
                if (!copy.people.isEmpty()) all.put(entry.getKey(), copy);
            }
        }
        for (Map.Entry<String, Readers> entry : live.entrySet()) {
            Readers target = all.computeIfAbsent(entry.getKey(), unused -> new Readers());
            Readers src = entry.getValue();
            for (Map.Entry<String, Long> t : src.times.entrySet()) {
                if (!target.times.containsKey(t.getKey()) && t.getValue() != null && t.getValue() > 0L) {
                    target.add(t.getKey(), t.getValue());
                }
            }
            for (String person : src.people) {
                if (!target.times.containsKey(person) && src.time > 0L) {
                    target.add(person, src.time);
                }
            }
        }

        String defaultStream = "";
        for (String stream : byStream.keySet()) {
            if (stream.indexOf('|') < 0) {
                defaultStream = stream;
                break;
            }
        }
        if (defaultStream.isEmpty()) {
            for (String stream : maxReceiptSentByStream.keySet()) {
                if (stream.indexOf('|') < 0) {
                    defaultStream = stream;
                    break;
                }
            }
        }

        return new RoomState(defaultStream, all, eventStream, latestByStream, latestSentByStream,
                maxReceiptSentByStream, maxPeerSentByStream);
    }

    static void schedule(Runnable refresh) {
        cancel(refresh);
        Queue.UI.postDelayed(refresh, 300);
    }

    static void cancel(Runnable refresh) {
        Queue.UI.removeCallbacks(refresh);
    }

    static void request(Context context, Object session, String room, String me,
                        List<MessageRef> visible, Consumer<RoomState> callback) {
        Context app = context == null ? null : context.getApplicationContext();
        List<MessageRef> visibleCopy = visible == null ? Collections.emptyList() : new ArrayList<>(visible);
        Queue.IO.execute(() -> {
            if (!ExtraFeatures.chatReceipts()) return;
            RoomState next = resolveAndPersist(app, session, room, me, visibleCopy);
            Queue.UI.post(() -> callback.accept(next));
        });
    }

    static void recordBackground(Context context, Object session, String room, String me) {
        if (context == null || session == null || room == null || room.isEmpty() || me == null || me.isEmpty()) {
            return;
        }
        if (!ExtraFeatures.chatReceipts() || !ChatReceiptPrefs.saveHistory(context)) return;
        Context app = context.getApplicationContext();
        Queue.UI.post(() -> {
            Runnable previous = pendingBackground.remove(room);
            if (previous != null) Queue.UI.removeCallbacks(previous);
            Runnable task = () -> {
                pendingBackground.remove(room);
                Queue.IO.execute(() -> {
                    if (!ExtraFeatures.chatReceipts() || !ChatReceiptPrefs.saveHistory(app)) return;
                    resolveAndPersist(app, session, room, me, Collections.emptyList());
                });
            };
            pendingBackground.put(room, task);
            Queue.UI.postDelayed(task, BACKGROUND_DEBOUNCE_MS);
        });
    }

    static void clearSaved(Context context, Runnable done) {
        Context app = context == null ? null : context.getApplicationContext();
        Queue.IO.execute(() -> {
            closeStore();
            if (app != null) {
                ChatReceiptStore.deleteAll(app);
                ChatReceiptPrefs.resetTrackingStart(app);
            }
            Queue.UI.post(() -> {
                ChatReadActions.notifyReceiptsCleared();
                if (done != null) done.run();
            });
        });
    }

    static String formatTime(Context context, long ts, long now) {
        if (context == null || ts <= 0L) return "";
        String formattedTime = DateFormat.getTimeFormat(context).format(new Date(ts));
        String yesterday = context.getString(ChatSearchUi.string(context, "seen_yesterday_at"));
        return formatTimeParts(ts, now, formattedTime, yesterday, TimeZone.getDefault(), Locale.getDefault());
    }

    static String formatTimeParts(long ts, long now, String formattedTime, String yesterdayTemplate,
                                  TimeZone tz, Locale locale) {
        if (ts <= 0L) return "";
        String time = formattedTime == null ? "" : formattedTime;
        TimeZone zone = tz == null ? TimeZone.getDefault() : tz;
        Locale loc = locale == null ? Locale.getDefault() : locale;

        Calendar tsCal = Calendar.getInstance(zone, loc);
        tsCal.setTimeInMillis(ts);
        Calendar nowCal = Calendar.getInstance(zone, loc);
        nowCal.setTimeInMillis(now);

        if (sameDay(tsCal, nowCal)) {
            return time;
        }
        Calendar yesterdayCal = (Calendar) nowCal.clone();
        yesterdayCal.add(Calendar.DAY_OF_YEAR, -1);
        if (sameDay(tsCal, yesterdayCal)) {
            String tpl = (yesterdayTemplate == null || yesterdayTemplate.isEmpty())
                    ? "Yesterday, %s" : yesterdayTemplate;
            return String.format(loc, tpl, time);
        }
        String pattern = tsCal.get(Calendar.YEAR) == nowCal.get(Calendar.YEAR) ? "MMM d" : "MMM d, yyyy";
        SimpleDateFormat dateFormat = new SimpleDateFormat(pattern, loc);
        dateFormat.setTimeZone(zone);
        return dateFormat.format(new Date(ts)) + ", " + time;
    }

    private static boolean sameDay(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }

    private static RoomState resolveAndPersist(Context context, Object session, String room, String me,
                                               List<MessageRef> visible) {
        if (session == null || room == null || room.isEmpty()) return RoomState.EMPTY;
        LoadedData loaded = loadData(session, room, me);
        List<MessageRef> messages = new ArrayList<>(loaded.messages);
        if (visible != null && !visible.isEmpty()) {
            Set<String> knownIds = new HashSet<>();
            for (MessageRef m : loaded.messages) {
                if (m != null && m.id != null) knownIds.add(m.id);
            }
            for (MessageRef m : visible) {
                if (m == null || m.id == null || m.id.isEmpty() || knownIds.contains(m.id)) continue;
                String stream = (m.stream == null || m.stream.isEmpty()) ? room : m.stream;
                messages.add(new MessageRef(m.id, m.sender, stream, m.sent, m.redacted));
                knownIds.add(m.id);
            }
        }
        boolean saveHistory = ChatReceiptPrefs.saveHistory(context);
        long trackingEnabledAt = saveHistory ? ChatReceiptPrefs.saveEnabledAt(context) : 0L;

        Map<String, Readers> saved = Collections.emptyMap();
        Map<String, Long> watermarks = Collections.emptyMap();
        ChatReceiptStore store = storeFor(context, me, false);
        if (store != null) {
            try {
                saved = store.loadRoom(room);
                watermarks = store.watermarks(room);
            } catch (RuntimeException failure) {
                ChatSearch.logFailure("Could not load saved chat receipts", failure);
                closeStore();
            }
        }

        List<Attribution> attributions = saveHistory ? new ArrayList<>() : null;
        RoomState state = resolve(me, messages, loaded.receipts, saved, watermarks, trackingEnabledAt, attributions);
        if (saveHistory && attributions != null && !attributions.isEmpty()) {
            ChatReceiptStore writable = storeFor(context, me, true);
            if (writable != null) {
                try {
                    for (Attribution attr : attributions) {
                        writable.record(room, attr.stream, attr.reader, attr.targetSent, attr.seen, attr.eventIds);
                    }
                } catch (RuntimeException failure) {
                    ChatSearch.logFailure("Could not persist chat receipts", failure);
                    closeStore();
                }
            }
        }
        return state;
    }

    private static LoadedData loadData(Object session, String room, String me) {
        String id = room.replace("'", "''");
        Map<String, MessageRef> messageMap = new LinkedHashMap<>();
        List<LiveReceipt> receipts = new ArrayList<>();

        String messagesSql = "SELECT e.eventId,e.sender,e.originServerTs,t.parentId "
                + "FROM event e JOIN timeline_event t ON t.roomId=e.roomId AND t.eventId=e.eventId "
                + "WHERE e.roomId='" + id + "' AND e.type IN ('m.room.message','m.sticker') "
                + "AND e.isUseless=0 AND e.isEdit=0 AND e.redacts IS NULL AND e.stateKey IS NULL "
                + "ORDER BY e.originServerTs DESC, e.eventId ASC LIMIT " + RECENT_LIMIT;
        try (Cursor cursor = ChatCache.readSession(session, messagesSql)) {
            while (cursor != null && cursor.moveToNext()) {
                String eventId = cursor.getString(0);
                String sender = cursor.getString(1);
                long sent = cursor.getLong(2);
                String stream = messageStream(room, cursor.getString(3));
                if (eventId != null && !eventId.isEmpty() && sent > 0L) {
                    messageMap.put(eventId, new MessageRef(eventId, sender, stream, sent, false));
                }
            }
        } catch (RuntimeException failure) {
            ChatSearch.logFailure("Could not read recent chat messages for receipts", failure);
        }

        String receiptsSql = "SELECT r.roomId,t.parentId,r.eventId,e.sender,r.userId,e.originServerTs,"
                + "r.originServerTs,e.redacts "
                + "FROM read_receipt r JOIN event e ON e.roomId='" + id + "' AND e.eventId=r.eventId "
                + "JOIN timeline_event t ON t.roomId=e.roomId AND t.eventId=e.eventId "
                + "WHERE (r.roomId='" + id + "' OR (r.roomId>='" + id + "|' AND r.roomId<'" + id + "}')) "
                + "AND e.type IN ('m.room.message','m.sticker') "
                + "AND r.userId<>e.sender AND r.originServerTs>e.originServerTs";
        try (Cursor cursor = ChatCache.readSession(session, receiptsSql)) {
            while (cursor != null && cursor.moveToNext()) {
                String stream = streamName(room, cursor.getString(0), cursor.getString(1));
                String eventId = cursor.getString(2);
                String sender = cursor.getString(3);
                String reader = cursor.getString(4);
                long sent = cursor.getLong(5);
                long seen = cursor.getLong(6);
                boolean redacted = cursor.getString(7) != null;
                if (stream == null || eventId == null || eventId.isEmpty()
                        || reader == null || reader.isEmpty() || (me != null && reader.equals(me))
                        || sent <= 0L || seen <= sent) {
                    continue;
                }
                if (!messageMap.containsKey(eventId)) {
                    messageMap.put(eventId, new MessageRef(eventId, sender, stream, sent, redacted));
                }
                receipts.add(new LiveReceipt(stream, eventId, reader, sent, seen));
            }
        } catch (RuntimeException failure) {
            ChatSearch.logFailure("Could not read chat receipts", failure);
        }

        return new LoadedData(new ArrayList<>(messageMap.values()), receipts);
    }

    private static ChatReceiptStore storeFor(Context context, String me, boolean write) {
        if (context == null || me == null || me.isEmpty()) return null;
        File file = ChatReceiptStore.file(context, me);
        if (file == null) return null;
        if (!write && !file.isFile()) return null;
        if (openStore != null && me.equals(openOwner) && (!write || openWritable)) {
            return openStore;
        }
        closeStore();
        try {
            ChatHistoryDatabase db = new ChatHistoryDatabase(file, !write);
            ChatReceiptStore store = new ChatReceiptStore(db, !write);
            openOwner = me;
            openDb = db;
            openStore = store;
            openWritable = write;
            return store;
        } catch (RuntimeException failure) {
            ChatSearch.logFailure("Could not open chat receipt store", failure);
            closeStore();
            return null;
        }
    }

    private static void closeStore() {
        if (openDb != null) {
            try {
                openDb.close();
            } catch (RuntimeException ignored) {
            }
        }
        openOwner = null;
        openDb = null;
        openStore = null;
        openWritable = false;
    }

    private static List<MessageRef> sortedNonRedacted(List<MessageRef> messages) {
        if (messages == null || messages.isEmpty()) return Collections.emptyList();
        List<MessageRef> list = new ArrayList<>(messages.size());
        for (MessageRef m : messages) {
            if (m != null && !m.redacted && m.id != null && !m.id.isEmpty() && m.sent > 0L) {
                list.add(m);
            }
        }
        sortMessages(list);
        return list;
    }

    private static void sortMessages(List<MessageRef> list) {
        list.sort((a, b) -> {
            int cmp = Long.compare(a.sent, b.sent);
            if (cmp != 0) return cmp;
            String idA = a.id == null ? "" : a.id;
            String idB = b.id == null ? "" : b.id;
            return idA.compareTo(idB);
        });
    }

    private static void updateMax(Map<String, Long> map, String key, long value) {
        if (key == null || value <= 0L) return;
        Long existing = map.get(key);
        if (existing == null || value > existing) {
            map.put(key, value);
        }
    }

    private static long longOrZero(Map<String, Long> map, String key) {
        if (map == null || key == null) return 0L;
        Long value = map.get(key);
        return value == null ? 0L : value;
    }
}
