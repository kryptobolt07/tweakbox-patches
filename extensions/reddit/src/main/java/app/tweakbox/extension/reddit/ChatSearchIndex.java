package app.tweakbox.extension.reddit;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** In-memory index for one visible conversation snapshot, owned by the search worker. */
final class ChatSearchIndex {
    private final List<Match> messages;
    private String lastQuery = "";
    private List<Match> lastMatches;

    ChatSearchIndex(List<?> snapshot, String roomId) throws InterruptedException {
        Set<String> seen = new HashSet<>();
        List<Match> entries = new ArrayList<>();
        for (Object item : snapshot) {
            checkCancelled();
            Message message = readMessage(item, roomId);
            if (message != null && !message.body.isEmpty() && seen.add(message.id)) {
                entries.add(new Match(message, 0));
            }
        }
        entries.sort(Comparator.comparingLong((Match match) -> match.message.timestamp).reversed());
        messages = lastMatches = entries;
    }

    List<Match> search(String query) throws InterruptedException {
        String foldedQuery = query.toLowerCase(Locale.ROOT);
        List<Match> candidates = foldedQuery.startsWith(lastQuery) ? lastMatches : messages;
        List<Match> matches = new ArrayList<>();
        for (Match candidate : candidates) {
            checkCancelled();
            int position = candidate.message.foldedBody.indexOf(foldedQuery);
            if (position >= 0) {
                matches.add(new Match(candidate.message, position));
            }
        }
        lastQuery = foldedQuery;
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
        final long timestamp;
        final String body;
        final String foldedBody;

        Message(String id, String sender, Long timestamp, String body) {
            this.id = id;
            this.sender = sender;
            this.timestamp = timestamp == null ? 0 : timestamp;
            this.body = body;
            foldedBody = body.toLowerCase(Locale.ROOT);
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

        /** Where the match begins inside {@link #excerpt()}, or -1 when it cannot be placed exactly. */
        int excerptMatchStart() {
            if (message.foldedBody.length() != message.body.length()) return -1;
            int start = excerptStart();
            return position - start + (start == 0 ? 0 : 1);
        }

        private int excerptStart() {
            String body = message.body;
            // Case conversion can expand characters. Use an unshifted excerpt in that case.
            int start = message.foldedBody.length() == body.length() ? Math.max(0, position - 36) : 0;
            if (start > 0 && Character.isLowSurrogate(body.charAt(start))) start--;
            return start;
        }
    }
}
