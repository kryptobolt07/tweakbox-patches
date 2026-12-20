package app.tweakbox.extension.reddit;

import java.util.ArrayList;
import java.util.List;

/** Reddit Search's two-column media layout. A lone last result keeps one column. */
final class ChatMediaRows {
    static final int GAP_DP = 8;
    static final int MOST = 2;
    static final int BATCH = 6;

    static int height(int width, int w, int h) {
        if (w <= 0 || h <= 0) return width;
        return Math.max(1, Math.round(width * Math.max(9f / 16, Math.min(16f / 9, (float) h / w))));
    }

    /** Keep the file name when Reddit supplies only a display caption for an already indexed event. */
    static String withFilename(String body, String filename) {
        if (filename == null || filename.isEmpty() || filename.contains("://") || body.contains(filename)) return body;
        return body.isEmpty() ? filename : body + "\n" + filename;
    }

    static String overlay(String live, String stored) {
        if (live.isEmpty()) return stored;
        if (caption(live, "").isEmpty() && !caption(stored, "").isEmpty()) return stored;
        String file = caption(stored, "");
        int dot = file.lastIndexOf('.');
        return dot > 0 && dot < file.length() - 1 && file.length() - dot <= 6
                ? withFilename(live, file) : live;
    }

    static String caption(String body, String fallback) {
        for (int end = body.length(); end > 0;) {
            final int start = body.lastIndexOf('\n', end - 1);
            final String line = body.substring(start + 1, end).trim();
            end = start;
            if (line.isEmpty() || line.contains("://") || line.startsWith("data:")) continue;
            final String label = line.toLowerCase(java.util.Locale.ROOT);
            switch (label) {
                case "image": case "images": case "picture": case "photo": case "photos":
                case "gif": case "gifs": case "sticker": case "stickers": case "media":
                case "m.image": case "m.sticker": case "[image]": case "[gif]": case "null":
                    continue;
                default: return line;
            }
        }
        return fallback;
    }

    private ChatMediaRows() {}

    static final class Row<T> {
        final List<T> cells;
        final boolean level;
        Row(List<T> items, boolean level) { cells = new ArrayList<>(items); this.level = level; }
    }

    // Finish near a level pair of columns so recycling boundaries do not leave a tile-sized blank.
    static List<Row<ChatSearchIndex.Match>> masonry(List<ChatSearchIndex.Match> items) {
        List<Row<ChatSearchIndex.Match>> rows = new ArrayList<>();
        for (int at = 0; at < items.size();) {
            int count = Math.min(BATCH, items.size() - at);
            if (at + count < items.size()) {
                int left = 0, right = 0, best = Integer.MAX_VALUE;
                for (int n = 1; n <= BATCH; n++) {
                    ChatSearchIndex.Message msg = items.get(at + n - 1).message;
                    int tile = height(160, msg.mediaWidth, msg.mediaHeight)
                            + GAP_DP;
                    if (left <= right) left += tile;
                    else right += tile;
                    int gap = Math.abs(left - right);
                    if (n >= 4 && gap <= best && at + n != items.size() - 1) {
                        best = gap;
                        count = n;
                    }
                }
            }
            rows.add(new Row<>(items.subList(at, at + count), at + count < items.size()));
            at += count;
        }
        return rows;
    }

    /** Level adjacent recycled blocks. Divide the adjustment across each column, keeping gutters exact. */
    static int arrange(int[] heights, int[] tops, boolean[] first, int count, int gap, boolean level) {
        int left = 0, right = 0, n = 0;
        for (int i = 0; i < count; i++) {
            first[i] = left <= right;
            if (first[i]) {
                left += heights[i] + gap;
                n++;
            } else right += heights[i] + gap;
        }
        int mid = (left + right) / 2;
        int a = level && right > 0 ? mid - left : 0;
        int b = level && right > 0 ? mid - right : 0;
        left = right = 0;
        int m = count - n;
        for (int i = 0; i < count; i++) {
            int shift = first[i] ? a / n-- : b / m--;
            heights[i] = Math.max(1, heights[i] + shift);
            if (first[i]) {
                a -= shift;
                tops[i] = left;
                left += heights[i] + gap;
            } else {
                b -= shift;
                tops[i] = right;
                right += heights[i] + gap;
            }
        }
        return Math.max(left, right);
    }

    static int size(int width, int gap) { return Math.max(1, (width - gap) / MOST); }
}
