package app.tweakbox.extension.reddit;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Justified media rows (interaction contract I10): every image keeps its own shape, and each full row spans the width.
 * Only shapes beyond {@link #NARROWEST} and {@link #WIDEST} are trimmed, so one panorama cannot flatten a whole row.
 */
final class ChatMediaRows {
    static final float NARROWEST = 0.4f, WIDEST = 2.5f;
    /** Width over height that one row aims for on a phone held upright. */
    static final float ROW = 3.2f;
    static final int MOST = 4;

    /** One row of media. {@code fill} is false for a short last row, which keeps the usual height instead. */
    static final class Row<T> {
        final List<T> cells;
        final float[] aspects;
        final boolean fill;

        Row(List<T> cells, float[] aspects, boolean fill) {
            this.cells = cells;
            this.aspects = aspects;
            this.fill = fill;
        }

        float total() {
            float sum = 0f;
            for (float aspect : aspects) sum += aspect;
            return sum;
        }
    }

    interface Shape<T> {
        int width(T item);
        int height(T item);
    }

    private ChatMediaRows() {}

    /** Unknown sizes count as square. */
    static float aspect(int width, int height) {
        if (width <= 0 || height <= 0) return 1f;
        return Math.max(NARROWEST, Math.min(WIDEST, width / (float) height));
    }

    static <T> List<Row<T>> pack(List<T> items, Shape<T> shape) {
        if (items.isEmpty()) return Collections.emptyList();
        List<Row<T>> rows = new ArrayList<>();
        int start = 0;
        float sum = 0f;
        for (int i = 0; i < items.size(); i++) {
            sum += aspect(shape.width(items.get(i)), shape.height(items.get(i)));
            int count = i - start + 1;
            if (sum >= ROW || count == MOST) {
                rows.add(row(items.subList(start, i + 1), shape, true));
                start = i + 1;
                sum = 0f;
            }
        }
        if (start < items.size()) {
            // A last row that would have to grow far taller than the others keeps the usual height.
            rows.add(row(items.subList(start, items.size()), shape, sum >= ROW * 0.75f));
        }
        return rows;
    }

    private static <T> Row<T> row(List<T> cells, Shape<T> shape, boolean fill) {
        float[] aspects = new float[cells.size()];
        for (int i = 0; i < aspects.length; i++) aspects[i] = aspect(shape.width(cells.get(i)), shape.height(cells.get(i)));
        return new Row<>(new ArrayList<>(cells), aspects, fill);
    }

    /** The height of a row that is {@code width} pixels wide with {@code gap} pixels between its cells. */
    static int height(Row<?> row, int width, int gap) {
        float total = row.fill ? row.total() : Math.max(row.total(), ROW);
        int free = Math.max(0, width - gap * (row.aspects.length - 1));
        return Math.max(1, Math.round(free / total));
    }
}
