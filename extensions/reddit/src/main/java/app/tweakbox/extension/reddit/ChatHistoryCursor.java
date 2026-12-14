package app.tweakbox.extension.reddit;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;

/** One backward stream. Only skip contiguous, observed positions in this stream. */
final class ChatHistoryCursor {
    private static final int PAGE = 100;
    private final ChatHistoryRanges known = new ChatHistoryRanges();
    // SDK observations cannot be treated as durable. Reddit may evict them at any time.
    private final ChatHistoryRanges saved = new ChatHistoryRanges();
    private long head = -1;
    private boolean empty;
    boolean changed;
    private final String parent;
    private long next = -1;
    private boolean ended;

    ChatHistoryCursor(String parent) { this.parent = parent; }

    static long sequence(String raw) {
        if (raw == null || raw.isEmpty() || raw.length() > 200) return -1;
        int i = raw.lastIndexOf('.') + 1;
        if (i < raw.length() && Character.isLetter(raw.charAt(i))) i++;
        if (i >= raw.length() || !Character.isDigit(raw.charAt(i))) return -1;
        try {
            long value = Long.parseLong(raw.substring(i));
            return value == Long.MAX_VALUE ? -1 : value;
        } catch (NumberFormatException invalid) { return -1; }
    }

    void observe(long value) {
        if (value < 0) return;
        known.add(value, value);
    }

    void record(long value) {
        if (value < 0) return;
        observe(value);
        saved.add(value, value);
        changed = true;
    }

    void head(long value) {
        if (value > head) {
            ended = empty = false;
            head = next = value;
            changed = true;
        }
    }

    long ceiling() { return head; }
    String ranges() { return empty ? "empty" : saved.encode(); }

    void restore(long ceiling, String ranges) {
        if ("empty".equals(ranges)) {
            if (head < 0) ended = empty = true;
            return;
        }
        saved.restore(ranges);
        known.restore(ranges);
        if (head < ceiling) head = next = ceiling;
    }

    boolean done() {
        if (!ended && next >= 0) {
            next = known.skip(next);
            ended = next < 0;
        }
        return ended;
    }

    String parameters() throws IOException {
        if (done()) throw new IOException();
        long limit = known.limit(next, PAGE);
        return "include=timeline%7Crelations&after=0&before=" + limit + (next < 0 ? "" : "&seq=" + next)
                + (parent == null ? "" : "&parent=" + ChatDirectoryClient.encode(parent));
    }

    void advance(JSONArray events) throws IOException {
        long oldest = Long.MAX_VALUE;
        long newest = -1;
        boolean created = false;
        for (int i = 0; i < events.length(); i++) {
            JSONObject event = events.optJSONObject(i);
            if (event == null) throw new IOException();
            long seq = sequence(event.optString("seq_id"));
            if (seq >= 0) oldest = Math.min(oldest, seq);
            newest = Math.max(newest, seq);
            if ("m.room.create".equals(event.optString("type"))) created = true;
        }
        if (events.length() != 0 && !created && (oldest == Long.MAX_VALUE || (next >= 0 && oldest > next))) {
            throw new IOException();
        }
        if (head < 0) head = newest;
        changed = true;
        for (int i = 0; i < events.length(); i++) {
            record(sequence(events.optJSONObject(i).optString("seq_id")));
        }
        if (events.length() == 0 || created || oldest == 0) {
            ended = true;
            empty = head < 0;
            long bottom = events.length() == 0 ? next : oldest;
            if (bottom != Long.MAX_VALUE) {
                saved.add(0, bottom);
                known.add(0, bottom);
            }
        } else next = oldest - 1;
    }
}
