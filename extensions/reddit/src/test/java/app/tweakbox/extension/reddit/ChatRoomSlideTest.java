package app.tweakbox.extension.reddit;

import org.junit.Test;
import static org.junit.Assert.*;

public class ChatRoomSlideTest {
    @Test public void springIsMonotoneAndStopsAtOnePixel() {
        for (int width : new int[]{320, 720, 1080, 1440, 2560}) {
            int end = ChatRoomSlide.duration(width);
            assertEquals(1f, ChatRoomSlide.remaining(0), 0f);
            assertTrue(end < 600);
            for (int ms = 1; ms <= end; ms++) {
                assertTrue(ChatRoomSlide.remaining(ms) <= ChatRoomSlide.remaining(ms - 1));
            }
            assertTrue(width * ChatRoomSlide.remaining(end - 1) > 1);
            assertTrue(width * ChatRoomSlide.remaining(end) <= 1);
        }
    }
}
