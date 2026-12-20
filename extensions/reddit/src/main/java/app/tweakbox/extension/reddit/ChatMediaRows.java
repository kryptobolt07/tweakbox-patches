package app.tweakbox.extension.reddit;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Reddit Search's two-column media layout. Ultra-wide images span full width; a lone last normal item keeps one column. */
final class ChatMediaRows {
    static final int GAP_DP = 8;
    static final int TOP_PAD_DP = 8;
    static final int MIN_WIDE_DP = 72;
    static final int MOST = 2;
    static final int BATCH = 6;
    /** Images at least this wide relative to height span both columns instead of being squashed into half width. */
    static final float WIDE_RATIO = 2.2f;
    private static final float MAX_LEVEL_FRACTION = 0.15f;
    private static final float FIT_INSIDE_RATIO = 1.35f;
    private static final float RATIO_DRIFT = 1.15f;

    static boolean isWide(int w, int h) {
        return w > 0 && h > 0 && (float) w / h >= WIDE_RATIO;
    }

    /** True when decoded bitmap dimensions disagree with metadata (missing, EXIF-rotated, or bad server size). */
    static boolean preferDecoded(int metaW, int metaH, int drawW, int drawH) {
        if (drawW <= 0 || drawH <= 0) return false;
        if (metaW <= 0 || metaH <= 0) return true;
        float metaRatio = (float) metaW / metaH;
        float drawRatio = (float) drawW / drawH;
        float drift = metaRatio > drawRatio ? metaRatio / drawRatio : drawRatio / metaRatio;
        return drift > RATIO_DRIFT;
    }

    static int previewDp(int quality, boolean wide) {
        if (quality == 1) return wide ? 240 : 144;
        if (quality == 2) return wide ? 480 : 320;
        return wide ? 360 : 220;
    }

    /** File names are searchable metadata, not a message from the sender. */
    static String message(String body) {
        if (body == null || body.isEmpty()) return "";
        StringBuilder text = new StringBuilder();
        for (String line : body.split("\n")) {
            String part = caption(line, "");
            if (part.isEmpty() || FILE.matcher(part).matches()) continue;
            if (text.length() > 0) text.append(' ');
            text.append(part);
            if (text.length() >= 256) break;
        }
        return text.toString();
    }

    private static final java.util.regex.Pattern FILE =
            java.util.regex.Pattern.compile("(?i).+\\.(?:png|jpe?g|gif|webp|avif|heic|mp4|mov|webm|bmp)");

    static int height(int width, int w, int h) {
        if (w <= 0 || h <= 0) return width;
        return Math.max(1, Math.round(width * Math.max(1f / WIDE_RATIO, Math.min(16f / 9f, (float) h / w))));
    }

    /** Full-width height for very wide, short images: follows natural ratio down to a tappable minimum height. */
    static int wideHeight(int fullWidth, int minPx, int w, int h) {
        if (fullWidth <= 0) return Math.max(1, minPx);
        int floor = Math.max(minPx, Math.round(fullWidth * 0.22f));
        int ceil = Math.max(floor, Math.round(fullWidth * 0.50f));
        if (w <= 0 || h <= 0) return floor;
        int natural = Math.round(fullWidth * ((float) h / w));
        return Math.max(floor, Math.min(ceil, natural));
    }

    /**
     * Use {@code FIT_CENTER} instead of {@code CENTER_CROP} when the image is much wider than its clamped box
     * (for example an 8:1 screenshot strip), so neither horizontal edge gets sliced off.
     */
    static boolean fitInside(int tileW, int tileH, int imgW, int imgH) {
        if (tileW <= 0 || tileH <= 0 || imgW <= 0 || imgH <= 0) return false;
        return ((float) imgW / imgH) > ((float) tileW / tileH) * FIT_INSIDE_RATIO;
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
        final boolean wide;

        Row(List<T> items, boolean level) { this(items, level, false); }

        Row(List<T> items, boolean level, boolean wide) {
            cells = new ArrayList<>(items);
            this.level = level;
            this.wide = wide;
        }
    }

    // Finish near a level pair of columns so recycling boundaries do not leave a tile-sized blank;
    // promote ultra-wide images to their own full-width row.
    static List<Row<ChatSearchIndex.Match>> masonry(List<ChatSearchIndex.Match> items) {
        List<Row<ChatSearchIndex.Match>> rows = new ArrayList<>();
        int size = items.size();
        for (int at = 0; at < size;) {
            ChatSearchIndex.Message head = items.get(at).message;
            if (isWide(head.mediaWidth, head.mediaHeight)) {
                rows.add(new Row<>(Collections.singletonList(items.get(at)), false, true));
                at++;
                continue;
            }
            int runEnd = at;
            while (runEnd < size) {
                ChatSearchIndex.Message m = items.get(runEnd).message;
                if (isWide(m.mediaWidth, m.mediaHeight)) break;
                runEnd++;
            }
            while (at < runEnd) {
                int remaining = runEnd - at;
                int count = Math.min(BATCH, remaining);
                if (at + count < runEnd) {
                    int left = 0, right = 0, best = Integer.MAX_VALUE;
                    for (int n = 1; n <= BATCH; n++) {
                        ChatSearchIndex.Message msg = items.get(at + n - 1).message;
                        int tile = height(160, msg.mediaWidth, msg.mediaHeight) + GAP_DP;
                        if (left <= right) left += tile;
                        else right += tile;
                        int gap = Math.abs(left - right);
                        if (n >= 4 && gap <= best && at + n != runEnd - 1) {
                            best = gap;
                            count = n;
                        }
                    }
                }
                rows.add(new Row<>(items.subList(at, at + count), at + count < size, false));
                at += count;
            }
        }
        return rows;
    }

    /** Level adjacent recycled blocks gently (capped at ±15% per tile) so aspect ratios stay faithful. */
    static int arrange(int[] heights, int[] tops, boolean[] first, int count, int gap, boolean level) {
        return arrange(heights, tops, first, count, gap, level, null);
    }

    static int arrange(int[] heights, int[] tops, boolean[] first, int count, int gap, boolean level, int[] info) {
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
            int rawShift = first[i] ? a / n-- : b / m--;
            int image = heights[i] - (info == null ? 0 : info[i]);
            int cap = Math.max(1, Math.round(image * MAX_LEVEL_FRACTION));
            int shift = Math.max(-cap, Math.min(cap, rawShift));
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
