package app.tweakbox.extension.reddit;

import java.util.Map;
import java.util.TreeMap;

/** Disjoint inclusive ranges of positions actually accounted for in one Matrix stream. */
final class ChatHistoryRanges {
    private final TreeMap<Long, Long> ranges = new TreeMap<>();

    void add(long start, long end) {
        if (start < 0 || start > end || end == Long.MAX_VALUE) return;
        Map.Entry<Long, Long> left = ranges.floorEntry(start);
        if (left != null && left.getValue() >= end) return;
        if (left != null && left.getValue() >= start - 1) start = left.getKey();
        Map.Entry<Long, Long> next = ranges.ceilingEntry(start);
        while (next != null && next.getKey() <= end + 1) {
            end = Math.max(end, next.getValue());
            ranges.remove(next.getKey());
            next = ranges.ceilingEntry(start);
        }
        ranges.put(start, end);
    }

    long skip(long value) {
        Map.Entry<Long, Long> known = ranges.floorEntry(value);
        return known != null && known.getValue() >= value ? known.getKey() - 1 : value;
    }

    long limit(long value, int size) {
        Map.Entry<Long, Long> lower = ranges.floorEntry(value);
        return lower == null ? size : Math.min(size, value - lower.getValue());
    }

    String encode() {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<Long, Long> range : ranges.entrySet()) {
            if (out.length() != 0) out.append(',');
            out.append(range.getKey()).append(':').append(range.getValue());
        }
        return out.toString();
    }

    void restore(String encoded) {
        if (encoded.isEmpty()) return;
        for (String span : encoded.split(",")) {
            int separator = span.indexOf(':');
            add(Long.parseLong(span.substring(0, separator)), Long.parseLong(span.substring(separator + 1)));
        }
    }
}
