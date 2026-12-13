package app.tweakbox.extension.reddit;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** In-memory index for one visible conversation snapshot, owned by the search worker. */
final class ChatSearchIndex {
    final Set<String> ids = new HashSet<>();
    final List<String> senders = new ArrayList<>();
    private final List<Match> messages;
    private String lastQuery = "";
    private List<Match> lastMatches;

    ChatSearchIndex(List<?> snapshot, String roomId) throws InterruptedException {
        List<Match> entries = new ArrayList<>();
        for (Object item : snapshot) {
            checkCancelled();
            Message message = readMessage(item, roomId);
            if (message != null && !message.body.isEmpty() && ids.add(message.id)) {
                entries.add(new Match(message, 0));
            }
        }
        entries.sort(Comparator.comparingLong((Match match) -> match.message.timestamp).reversed());
        messages = lastMatches = entries;
        collectSenders();
    }

    ChatSearchIndex(List<Match> cached) {
        messages = lastMatches = cached;
        for (Match item : cached) ids.add(item.message.id);
        collectSenders();
    }

    private void collectSenders() {
        Set<String> names = new HashSet<>();
        for (Match item : messages) {
            String name = item.message.sender;
            if (name != null && !name.isEmpty() && names.add(name)) senders.add(name);
        }
    }

    // One-to-one case mapping keeps excerpt and span offsets in the original UTF-16 text.
    static String fold(String value) {
        char[] lower = null;
        for (int i = 0; i < value.length();) {
            int cp = value.codePointAt(i);
            int mapped = Character.toLowerCase(Character.toUpperCase(cp));
            if (mapped != cp && Character.charCount(cp) == Character.charCount(mapped)) {
                if (lower == null) lower = value.toCharArray();
                Character.toChars(mapped, lower, i);
            }
            i += Character.charCount(cp);
        }
        return lower == null ? value : new String(lower);
    }

    List<Match> search(ChatQuery query) throws InterruptedException {
        String foldedQuery = query.highlight;
        if (query.plain && foldedQuery.equals(lastQuery)) return lastMatches;
        List<Match> candidates = query.plain && lastQuery != null && foldedQuery.startsWith(lastQuery) ? lastMatches : messages;
        List<Match> matches = new ArrayList<>();
        for (Match candidate : candidates) {
            checkCancelled();
            int position = query.plain ? candidate.message.foldedBody.indexOf(foldedQuery) : query.position(candidate.message);
            if (position >= 0) {
                matches.add(candidate.position == position ? candidate : new Match(candidate.message, position));
            }
        }
        lastQuery = query.plain ? foldedQuery : null;
        lastMatches = matches;
        return matches;
    }

    private static void checkCancelled() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
    }

    // The patch replaces this bridge with getters from Reddit's visible message model.
    private static Message readMessage(Object item, String roomId) {
        throw new IllegalStateException();
    }

    static final class Message {
        final String id;
        final String sender;
        final String avatar;
        final long timestamp;
        final String body;
        final String foldedBody;
        final String roomId, roomName, room, author, media;

        Message(String id, String sender, Long timestamp, String body, String avatar) {
            this(id, sender, timestamp, body, avatar, null, "", "");
        }

        Message(String id, String sender, Long timestamp, String body, String avatar,
                String roomId, String roomName, String media) {
            this.roomId = roomId;
            this.roomName = roomName;
            this.room = fold(roomName);
            this.media = media;
            String user = sender == null ? "" : fold(sender);
            author = user.startsWith("u/") ? user.substring(2) : user;
            this.id = id;
            this.sender = sender;
            this.avatar = avatar;
            this.timestamp = timestamp == null ? 0 : timestamp;
            this.body = body;
            foldedBody = fold(body);
        }
    }

    static final class Match {
        final Message message;
        private final int position;

        Match(Message message, int position) {
            this.message = message;
            this.position = position;
        }

        String excerpt() {
            String body = message.body;
            int start = excerptStart();
            int end = Math.min(body.length(), start + 180);
            if (end < body.length() && Character.isLowSurrogate(body.charAt(end))) end++;
            return (start == 0 ? "" : "\u2026") + body.substring(start, end) + (end == body.length() ? "" : "\u2026");
        }

        private int excerptStart() {
            int start = Math.max(0, position - 36);
            if (start > 0 && Character.isLowSurrogate(message.body.charAt(start))) start--;
            return start;
        }
    }
}
