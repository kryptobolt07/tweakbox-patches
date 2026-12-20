package app.tweakbox.extension.reddit;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

import static org.junit.Assert.*;

public class ChatReceiptsTest {
    private static final long MIN = 60_000L;
    private static final String ROOM = "room";
    private static final String THREAD = "room|root";

    private final Map<String, ChatReceipts.Readers> results = new HashMap<>();

    private void position(String stream, String parent, String sender, String reader, long time) {
        ChatReceipts.accept(results, "me", ROOM, stream, parent, "event", sender, reader, 100, time);
    }

    private static ChatReceipts.MessageRef msg(String id, String sender, String stream, long sent) {
        return new ChatReceipts.MessageRef(id, sender, stream, sent, false);
    }

    private static ChatReceipts.Readers savedReaders(String reader, long seen) {
        ChatReceipts.Readers r = new ChatReceipts.Readers();
        r.add(reader, seen);
        return r;
    }

    private static long utc(int year, int month1Based, int day, int hour, int minute) {
        Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US);
        cal.clear();
        cal.set(year, month1Based - 1, day, hour, minute, 0);
        return cal.getTimeInMillis();
    }

    @Test public void ownSyncAndInferredSenderPositionsDoNotProveSeen() {
        position(ROOM, null, "peer", "me", 110);
        position(ROOM, null, "peer", "peer", 100);
        position(ROOM, null, "me", "me", 120);
        position(ROOM, null, "me", "peer", 90);
        position(ROOM, null, "me", "peer", 100);
        position("other", null, "me", "peer", 150);
        assertTrue(results.isEmpty());
    }

    @Test public void duplicateAndOlderPositionsDoNotInflateTheGroup() {
        position(ROOM, null, "me", "peer", 200);
        position(ROOM, null, "me", "peer", 140);
        assertEquals(1, results.get("event").people.size());
        assertEquals(200, results.get("event").time);
        position("room|main", null, "me", "second", 215);
        assertEquals(2, results.get("event").people.size());
        assertEquals(215, results.get("event").time);
    }

    @Test public void threadsRequireTheRightRoot() {
        position("room|other", "root", "me", "peer", 150);
        position(THREAD, null, "me", "peer", 150);
        assertTrue(results.isEmpty());
        position(THREAD, "root", "me", "peer", 150);
        assertEquals(1, results.size());
    }

    @Test public void readActionsStartOff() {
        assertFalse(ExtraFeatures.startsOn(ExtraFeatures.CHAT_UNREAD));
        assertFalse(ExtraFeatures.startsOn(ExtraFeatures.CHAT_RECEIPTS));
    }

    @Test public void trailingDotStaysNativeWhenMarkUnreadIsOff() {
        assertTrue(ChatReadActions.trailing(true));
        assertFalse(ChatReadActions.trailing(false));
    }

    @Test public void attributeBurstCoversConsecutiveMessagesAndStopsAtReaderAndWatermark() {
        long base = 100 * MIN;
        List<ChatReceipts.MessageRef> msgs = Arrays.asList(
                msg("m1", "me", ROOM, base),
                msg("p1", "peer", ROOM, base + MIN),
                msg("m2", "me", ROOM, base + 2 * MIN),
                msg("m3", "me", ROOM, base + 4 * MIN),
                msg("m4", "me", ROOM, base + 5 * MIN)
        );
        ChatReceipts.LiveReceipt receipt = new ChatReceipts.LiveReceipt(ROOM, "m4", "peer", base + 5 * MIN, base + 6 * MIN);

        List<String> first = ChatReceipts.attributeBurst("me", msgs, receipt, 0L, 0L);
        assertEquals(Arrays.asList("m4", "m3", "m2"), first);

        // Previous watermark at m2 stops burst before m2.
        List<String> bounded = ChatReceipts.attributeBurst("me", msgs, receipt, base + 2 * MIN, 0L);
        assertEquals(Arrays.asList("m4", "m3"), bounded);
    }

    @Test public void attributeBurstRespectsTrackingStartAndBurstGap() {
        long base = 1_000 * MIN;
        List<ChatReceipts.MessageRef> msgs = Arrays.asList(
                msg("ancient", "me", ROOM, base),
                msg("oldGap", "me", ROOM, base + 30 * MIN),
                msg("recent1", "me", ROOM, base + 60 * MIN),
                msg("recent2", "me", ROOM, base + 65 * MIN)
        );
        ChatReceipts.LiveReceipt receipt = new ChatReceipts.LiveReceipt(
                ROOM, "recent2", "peer", base + 65 * MIN, base + 70 * MIN);

        // Without trackingEnabledAt, only the 15-minute burst ending at recent2 is included.
        assertEquals(Arrays.asList("recent2", "recent1"),
                ChatReceipts.attributeBurst("me", msgs, receipt, 0L, 0L));

        // With trackingEnabledAt at base + 55 min, oldGap fails both gap (30 min > 15 min) and trackingEnabledAt.
        assertEquals(Arrays.asList("recent2", "recent1"),
                ChatReceipts.attributeBurst("me", msgs, receipt, 0L, base + 55 * MIN));

        // With trackingEnabledAt at base + 20 min, oldGap is >= trackingEnabledAt and included, while ancient is not.
        assertEquals(Arrays.asList("recent2", "recent1", "oldGap"),
                ChatReceipts.attributeBurst("me", msgs, receipt, 0L, base + 20 * MIN));
    }

    @Test public void attributeBurstSkipsOtherGroupMembersAndPreservesExplicitTarget() {
        long base = 500 * MIN;
        List<ChatReceipts.MessageRef> msgs = Arrays.asList(
                msg("m1", "me", ROOM, base),
                msg("otherMember", "bob", ROOM, base + 2 * MIN),
                msg("m2", "me", ROOM, base + 3 * MIN)
        );
        ChatReceipts.LiveReceipt aliceReceipt = new ChatReceipts.LiveReceipt(
                ROOM, "m2", "alice", base + 3 * MIN, base + 5 * MIN);
        assertEquals(Arrays.asList("m2", "m1"),
                ChatReceipts.attributeBurst("me", msgs, aliceReceipt, 0L, 0L));

        // Explicit older target older than trackingEnabledAt and prevWatermarkSent is still included.
        ChatReceipts.LiveReceipt explicitOlder = new ChatReceipts.LiveReceipt(
                ROOM, "m1", "alice", base, base + 10 * MIN);
        assertEquals(Collections.singletonList("m1"),
                ChatReceipts.attributeBurst("me", msgs, explicitOlder, base + 5 * MIN, base + 20 * MIN));
    }

    @Test public void latestIndicatorShowsOnlyOnLatestMessagePerStream() {
        long base = 200 * MIN;
        List<ChatReceipts.MessageRef> msgs = Arrays.asList(
                msg("m1", "me", ROOM, base),
                msg("m2", "me", ROOM, base + MIN),
                msg("t1", "me", THREAD, base + 2 * MIN)
        );
        Map<String, ChatReceipts.Readers> saved = new HashMap<>();
        saved.put("m1", savedReaders("peer", base + 10 * MIN));
        saved.put("m2", savedReaders("peer", base + 10 * MIN));
        saved.put("t1", savedReaders("peer", base + 10 * MIN));

        ChatReceipts.RoomState state = ChatReceipts.resolve(
                "me", msgs, Collections.emptyList(), saved, Collections.emptyMap(), 0L, null);

        assertNull(state.latestIndicator("m1", null, 0L));
        assertNotNull(state.latestIndicator("m2", null, 0L));
        assertNotNull(state.latestIndicator("t1", null, 0L));

        // Adding a newer outgoing message hides indicator on m2 even though m2 was seen.
        List<ChatReceipts.MessageRef> withNewer = new ArrayList<>(msgs);
        withNewer.add(msg("m3", "me", ROOM, base + 3 * MIN));
        ChatReceipts.RoomState afterSend = ChatReceipts.resolve(
                "me", withNewer, Collections.emptyList(), saved, Collections.emptyMap(), 0L, null);
        assertNull(afterSend.latestIndicator("m2", null, 0L));
        assertNull(afterSend.latestIndicator("m3", null, 0L));
        assertNotNull(afterSend.latestIndicator("t1", null, 0L));

        // Live newer message passed to latestIndicator also hides m2.
        assertNull(afterSend.latestIndicator("m2", "m3", base + 3 * MIN));

        // Peer reply hides indicator on outgoing m2.
        List<ChatReceipts.MessageRef> withReply = new ArrayList<>(msgs);
        withReply.add(msg("p1", "peer", ROOM, base + 3 * MIN));
        ChatReceipts.RoomState afterReply = ChatReceipts.resolve(
                "me", withReply, Collections.emptyList(), saved, Collections.emptyMap(), 0L, null);
        assertNull(afterReply.latestIndicator("m2", null, 0L));
        assertNotNull(afterReply.latestIndicator("t1", null, 0L));
    }

    @Test public void resolvePreservesEarliestSavedTimeAndInspectsAllStatuses() {
        long base = 300 * MIN;
        List<ChatReceipts.MessageRef> msgs = Arrays.asList(
                msg("oldMissing", "me", ROOM, base - 60 * MIN),
                msg("savedSeen", "me", ROOM, base + MIN),
                msg("peerReply", "peer", ROOM, base + 2 * MIN),
                msg("liveSeen", "me", ROOM, base + 3 * MIN),
                msg("unseenNew", "me", ROOM, base + 5 * MIN)
        );
        Map<String, ChatReceipts.Readers> saved = new HashMap<>();
        saved.put("savedSeen", savedReaders("peer", base + 4 * MIN));

        List<ChatReceipts.LiveReceipt> live = Arrays.asList(
                new ChatReceipts.LiveReceipt(ROOM, "savedSeen", "peer", base + MIN, base + 9 * MIN),
                new ChatReceipts.LiveReceipt(ROOM, "liveSeen", "peer", base + 3 * MIN, base + 6 * MIN)
        );
        List<ChatReceipts.Attribution> attributions = new ArrayList<>();
        ChatReceipts.RoomState state = ChatReceipts.resolve(
                "me", msgs, live, saved, Collections.emptyMap(), 0L, attributions);

        assertFalse(attributions.isEmpty());

        // Saved seen time (base + 4m) beats later live seen time (base + 9m).
        ChatReceipts.Inspection savedCheck = state.inspect("savedSeen", base + MIN);
        assertEquals(ChatReceipts.Status.SEEN, savedCheck.status);
        assertEquals(Long.valueOf(base + 4 * MIN), savedCheck.readers.times.get("peer"));

        ChatReceipts.Inspection liveCheck = state.inspect("liveSeen", base + 3 * MIN);
        assertEquals(ChatReceipts.Status.SEEN, liveCheck.status);
        assertEquals(Long.valueOf(base + 6 * MIN), liveCheck.readers.times.get("peer"));

        // Older message behind peer reply & live receipt with no saved time is UNAVAILABLE.
        assertEquals(ChatReceipts.Status.UNAVAILABLE, state.inspect("oldMissing", base - 60 * MIN).status);
        // Very old message beyond recent DB window (absent from eventStream) is also UNAVAILABLE.
        assertEquals(ChatReceipts.Status.UNAVAILABLE, state.inspect("ancientEvent", base - 120 * MIN).status);

        // Message newer than both live receipts and peer replies is NOT_SEEN.
        assertEquals(ChatReceipts.Status.NOT_SEEN, state.inspect("unseenNew", base + 5 * MIN).status);
        // Brand-new unsynced live message hides indicator on previous latest message immediately.
        assertNull(state.latestIndicator("liveSeen", "brandNewLocal", base + 10 * MIN));
    }

    @Test public void resolveSkipsRedundantWriteWhenSavedAndWatermarkUpToDate() {
        long base = 400 * MIN;
        List<ChatReceipts.MessageRef> msgs = Arrays.asList(
                msg("m1", "me", ROOM, base),
                msg("m2", "me", ROOM, base + MIN)
        );
        Map<String, ChatReceipts.Readers> saved = new HashMap<>();
        saved.put("m1", savedReaders("peer", base + 5 * MIN));
        saved.put("m2", savedReaders("peer", base + 5 * MIN));
        Map<String, Long> watermarks = Collections.singletonMap(ROOM + "\0peer", base + MIN);
        List<ChatReceipts.LiveReceipt> live = Collections.singletonList(
                new ChatReceipts.LiveReceipt(ROOM, "m2", "peer", base + MIN, base + 9 * MIN)
        );
        List<ChatReceipts.Attribution> attributions = new ArrayList<>();
        ChatReceipts.RoomState state = ChatReceipts.resolve(
                "me", msgs, live, saved, watermarks, 0L, attributions);

        assertTrue(attributions.isEmpty());
        assertEquals(Long.valueOf(base + 5 * MIN), state.inspect("m2", base + MIN).readers.times.get("peer"));

        // Advancing targetSent past watermark still emits an attribution to move watermark without rewriting saved events.
        List<ChatReceipts.MessageRef> withNewer = new ArrayList<>(msgs);
        withNewer.add(msg("m3", "me", ROOM, base + 2 * MIN));
        saved.put("m3", savedReaders("peer", base + 6 * MIN));
        List<ChatReceipts.LiveReceipt> newerLive = Collections.singletonList(
                new ChatReceipts.LiveReceipt(ROOM, "m3", "peer", base + 2 * MIN, base + 9 * MIN)
        );
        List<ChatReceipts.Attribution> watermarkOnly = new ArrayList<>();
        ChatReceipts.resolve("me", withNewer, newerLive, saved, watermarks, 0L, watermarkOnly);
        assertEquals(1, watermarkOnly.size());
        assertTrue(watermarkOnly.get(0).eventIds.isEmpty());
        assertEquals(base + 2 * MIN, watermarkOnly.get(0).targetSent);
    }

    @Test public void formatTimePartsHandlesCalendarBoundaries() {
        TimeZone utc = TimeZone.getTimeZone("UTC");
        long now = utc(2026, 12, 20, 15, 30);

        assertEquals("2:14 PM", ChatReceipts.formatTimeParts(
                utc(2026, 12, 20, 14, 14), now, "2:14 PM", "Yesterday, %s", utc, Locale.US));
        assertEquals("Yesterday, 9:05 PM", ChatReceipts.formatTimeParts(
                utc(2026, 12, 19, 21, 5), now, "9:05 PM", "Yesterday, %s", utc, Locale.US));
        assertEquals("Nov 3, 8:00 AM", ChatReceipts.formatTimeParts(
                utc(2026, 11, 3, 8, 0), now, "8:00 AM", "Yesterday, %s", utc, Locale.US));
        assertEquals("Dec 31, 2025, 11:59 PM", ChatReceipts.formatTimeParts(
                utc(2025, 12, 31, 23, 59), now, "11:59 PM", "Yesterday, %s", utc, Locale.US));
    }
}
