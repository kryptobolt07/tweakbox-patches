package app.tweakbox.extension.reddit;

import org.junit.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

public class ChatPrivacyTest {
    @Test public void privacyTogglesStartOff() {
        assertFalse(ExtraFeatures.startsOn(ExtraFeatures.CHAT_BLOCK_RECEIPTS));
        assertFalse(ExtraFeatures.startsOn(ExtraFeatures.CHAT_BLOCK_TYPING));
    }

    @Test public void isPublicReceiptTypeDistinguishesPublicFromPrivate() {
        assertTrue(ChatPrivacy.isPublicReceiptType("m.read"));
        assertFalse(ChatPrivacy.isPublicReceiptType("m.read.private"));
        assertFalse(ChatPrivacy.isPublicReceiptType(null));
        assertFalse(ChatPrivacy.isPublicReceiptType(""));
    }

    @Test public void filterMarkersWhenNotBlockingReturnsOriginal() {
        Map<String, String> markers = new HashMap<>();
        markers.put("m.read", "$e1");
        markers.put("m.fully_read", "$e1");
        assertSame(markers, ChatPrivacy.filterMarkers(markers, false));
        assertNull(ChatPrivacy.filterMarkers(null, true));
    }

    @Test public void filterMarkersStripsPublicReadWhileKeepingFullyReadAndPrivate() {
        Map<String, String> markers = new HashMap<>();
        markers.put("m.read", "$e1");
        markers.put("m.fully_read", "$e2");
        markers.put("m.read.private", "$e3");

        Map<String, String> filtered = ChatPrivacy.filterMarkers(markers, true);
        assertNotNull(filtered);
        assertFalse(filtered.containsKey("m.read"));
        assertEquals("$e2", filtered.get("m.fully_read"));
        assertEquals("$e3", filtered.get("m.read.private"));
        assertTrue(markers.containsKey("m.read"));
    }

    @Test public void filterMarkersReturnsNullWhenOnlyPublicReadPresent() {
        assertNull(ChatPrivacy.filterMarkers(Collections.singletonMap("m.read", "$e1"), true));
        assertNull(ChatPrivacy.filterMarkers(Collections.emptyMap(), true));
    }
}
