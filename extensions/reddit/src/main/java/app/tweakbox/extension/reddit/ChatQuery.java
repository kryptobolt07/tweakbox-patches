package app.tweakbox.extension.reddit;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Compile terms once, away from the UI. Alternatives are ORed, terms within one are ANDed. */
final class ChatQuery {
    private static final Pattern TOKEN = Pattern.compile("(?:[^\\s\"]++|\"[^\"]*+\")++");
    private static final Pattern LINK = Pattern.compile("(?i)\\b(?:https?://|www\\.)");
    private final List<List<Term>> alternatives = new ArrayList<>();
    private final List<Term> required = new ArrayList<>();
    final String highlight;
    final boolean plain;

    ChatQuery(String input) {
        this(input, java.util.Collections.emptyMap());
    }

    ChatQuery(String input, Map<String, String> filters) {
        // A selected filter applies to every OR branch, including a filter-only query.
        for (Map.Entry<String, String> filter : filters.entrySet()) {
            required.add(new Term(filter.getKey() + ":" + ChatSearchIndex.fold(filter.getValue()), false));
        }
        String first = "";
        List<Term> group = new ArrayList<>();
        Matcher words = TOKEN.matcher(input);
        boolean negate = false;
        while (words.find()) {
            String token = words.group();
            if ("OR".equals(token)) {
                if (!group.isEmpty()) alternatives.add(group);
                group = new ArrayList<>();
                continue;
            }
            if ("NOT".equals(token)) {
                negate = true;
                continue;
            }
            boolean minus = token.startsWith("-") && token.length() > 1;
            if (minus) token = token.substring(1);
            String word = ChatSearchIndex.fold(token.replace("\"", ""));
            if (word.isEmpty()) continue;
            Term term = new Term(word, negate || minus);
            group.add(term);
            negate = false;
            if (!term.negative && term.key.isEmpty() && first.isEmpty()) first = word;
        }
        if (!group.isEmpty()) alternatives.add(group);
        highlight = first;
        plain = required.isEmpty() && !first.isEmpty() && first.equals(ChatSearchIndex.fold(input));
    }

    int position(ChatSearchIndex.Message message) {
        for (Term filter : required) {
            if (filter.test(message) < 0) return -1;
        }
        if (alternatives.isEmpty() && !required.isEmpty()) return 0;
        for (List<Term> alternative : alternatives) {
            int position = -1;
            boolean valid = true;
            for (Term term : alternative) {
                int offset = term.test(message);
                if ((offset < 0) != term.negative) {
                    valid = false;
                    break;
                }
                if (!term.negative && term.key.isEmpty() && position < 0) position = offset;
            }
            if (valid) return Math.max(0, position);
        }
        return -1;
    }

    private static final class Term {
        final String key, value;
        final boolean negative;
        final long start, end;

        Term(String word, boolean negative) {
            this.negative = negative;
            int colon = word.indexOf(':');
            String field = colon > 0 ? word.substring(0, colon) : "";
            switch (field) {
                case "from": case "has": case "in": case "before": case "after": case "on":
                    key = field;
                    value = word.substring(colon + 1);
                    break;
                default:
                    key = "";
                    value = word;
            }
            long lower = Long.MIN_VALUE;
            long upper = Long.MIN_VALUE;
            if ("before".equals(key) || "after".equals(key) || "on".equals(key)) {
                try {
                    LocalDate date = LocalDate.parse(value);
                    ZoneId zone = ZoneId.systemDefault();
                    lower = date.atStartOfDay(zone).toInstant().toEpochMilli();
                    upper = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
                } catch (DateTimeException | ArithmeticException invalid) {
                    lower = Long.MIN_VALUE;
                }
            }
            start = lower;
            end = upper;
        }

        int test(ChatSearchIndex.Message message) {
            if (value.isEmpty()) return -1;
            boolean hit;
            switch (key) {
                case "from":
                    hit = message.author.equals(value) || ("u/" + message.author).equals(value);
                    break;
                case "in": hit = message.room.contains(value); break;
                case "has":
                    hit = "link".equals(value) ? LINK.matcher(message.body).find() : value.equals(message.media);
                    break;
                case "before": hit = message.timestamp < start; break;
                case "after": hit = start != Long.MIN_VALUE && message.timestamp >= end; break;
                case "on": hit = message.timestamp >= start && message.timestamp < end; break;
                default: return message.foldedBody.indexOf(value);
            }
            return hit ? 0 : -1;
        }
    }
}
