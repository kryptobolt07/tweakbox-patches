package app.tweakbox.extension.reddit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class ChatMediaRowsTest {
    @Test public void recycledBlocksEndFlushWithoutDistortingTheFinalRow() {
        int[] heights = {100, 202, 120, 193, 162};
        int[] tops = new int[5];
        boolean[] first = new boolean[5];
        int height = ChatMediaRows.arrange(heights, tops, first, 5, 8, true);
        int[] bottoms = {0, 0};
        for (int i = 0; i < heights.length; i++) {
            int column = first[i] ? 0 : 1;
            assertEquals(bottoms[column], tops[i]);
            bottoms[column] += heights[i] + 8;
        }
        assertEquals(height, bottoms[0]);
        assertEquals(height, bottoms[1]);
        int[] tail = {90, 240};
        assertEquals(248, ChatMediaRows.arrange(tail, tops, first, 2, 8, false));
        assertEquals(90, tail[0]);
        assertEquals(98, ChatMediaRows.arrange(tail, tops, first, 1, 8, false));
    }

    @Test public void neverRenderPlaceholdersInsteadOfNames() {
        assertEquals("", ChatMediaRows.caption("Images", ""));
        assertEquals("", ChatMediaRows.caption("image\nmxc://server/id", ""));
        assertEquals("Beach", ChatMediaRows.caption("Beach\nGIF", ""));
        assertEquals("beach.png", ChatMediaRows.caption(ChatMediaRows.withFilename("image", "beach.png"), ""));
        assertEquals("Beach", ChatMediaRows.overlay("Image", "Beach"));
    }
    @Test public void stableTwoColumnRowsAndPartialTail() {
        ChatSearchIndex.Message photo = new ChatSearchIndex.Message("id","me","Sam",1,"trip",null,
                "room","Room","image","",640,480,false);
        ChatSearchIndex.Match match = new ChatSearchIndex.Match(photo, 0, Collections.emptyList());
        List<ChatMediaRows.Row<ChatSearchIndex.Match>> rows = ChatMediaRows.masonry(Collections.nCopies(7, match));
        assertEquals(2, rows.size());
        assertEquals(4, rows.get(0).cells.size());
        assertEquals(3, rows.get(1).cells.size());
        assertTrue(ChatMediaRows.masonry(Collections.emptyList()).isEmpty());
        assertEquals("trip\nfile.jpg", ChatMediaRows.overlay("trip","old caption\nfile.jpg"));
        assertEquals("new caption", ChatMediaRows.overlay("new caption","old caption"));
        assertEquals("photo.png", ChatMediaRows.overlay("photo.png","photo.png"));
        assertEquals(90, ChatMediaRows.height(160, 1920, 1080));
        assertEquals(240, ChatMediaRows.height(160, 2, 3));
        assertEquals("file.jpg", ChatMediaRows.caption("caption\nfile.jpg", "sender"));
        assertEquals(496, ChatMediaRows.size(1000, 8));
        assertEquals(1, ChatMediaRows.size(0, 8));
    }
}
