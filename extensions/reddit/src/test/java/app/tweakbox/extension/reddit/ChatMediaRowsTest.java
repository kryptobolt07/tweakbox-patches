package app.tweakbox.extension.reddit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

/** Contract I10: media keeps its own shape in justified rows. */
public class ChatMediaRowsTest {
    private static final ChatMediaRows.Shape<int[]> SIZE = new ChatMediaRows.Shape<int[]>() {
        @Override public int width(int[] item) { return item[0]; }
        @Override public int height(int[] item) { return item[1]; }
    };

    @Test public void keepsEachShapeAndFillsFullRows() {
        List<int[]> items = Arrays.asList(new int[]{1600, 900}, new int[]{900, 1600}, new int[]{1000, 1000},
                new int[]{1600, 900}, new int[]{1600, 900});
        List<ChatMediaRows.Row<int[]>> rows = ChatMediaRows.pack(items, SIZE);
        assertEquals(2, rows.size());
        ChatMediaRows.Row<int[]> first = rows.get(0);
        assertEquals(3, first.cells.size());
        assertEquals(16f / 9f, first.aspects[0], 0.001f);
        assertEquals(9f / 16f, first.aspects[1], 0.001f);
        assertTrue(first.fill);
        // Every cell of a full row is as tall as the row, so the widths add up to the row's width.
        int width = 1000, gap = 8;
        int height = ChatMediaRows.height(first, width, gap);
        float used = 0f;
        for (float aspect : first.aspects) used += aspect * height;
        assertEquals(width - 2 * gap, used, 3f);
    }

    @Test public void shortLastRowKeepsTheUsualHeight() {
        List<ChatMediaRows.Row<int[]>> rows = ChatMediaRows.pack(Collections.singletonList(new int[]{100, 100}), SIZE);
        assertEquals(1, rows.size());
        assertFalse(rows.get(0).fill);
        assertEquals(Math.round(1000 / ChatMediaRows.ROW), ChatMediaRows.height(rows.get(0), 1000, 8));
    }

    @Test public void unknownAndExtremeShapesAreBounded() {
        assertEquals(1f, ChatMediaRows.aspect(0, 0), 0f);
        assertEquals(ChatMediaRows.WIDEST, ChatMediaRows.aspect(10_000, 100), 0f);
        assertEquals(ChatMediaRows.NARROWEST, ChatMediaRows.aspect(100, 10_000), 0f);
    }

    @Test public void neverMoreThanFourInARow() {
        int[] tall = {100, 1000};
        List<ChatMediaRows.Row<int[]>> rows = ChatMediaRows.pack(Arrays.asList(tall, tall, tall, tall, tall), SIZE);
        assertEquals(4, rows.get(0).cells.size());
    }
}
