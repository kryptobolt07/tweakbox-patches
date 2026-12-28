package app.tweakbox.extension.reddit;

import org.junit.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ChatLinksTest {
    private static final String ROOM = "https://www.reddit.com/redditchat/room/%21abc-D_9%3Areddit.com";
    private static final String MESSAGE = ROOM + "/event/%24ev-1_x";

    @Test
    public void websiteLinksBecomeTheAppsForm() {
        for (String site : new String[]{"https://www.reddit.com/chat", "https://reddit.com/chat", "http://new.reddit.com/chat",
                "https://chat.reddit.com", "https://chat.reddit.com/chat", "HTTPS://WWW.Reddit.com/chat"}) {
            assertEquals(ROOM, ChatLinks.rewrite(site + "/room/!abc-D_9%3Areddit.com"));
            assertEquals(ROOM, ChatLinks.rewrite(site + "/room/%21abc-D_9:reddit.com/?utm_source=share#x"));
            assertEquals(MESSAGE, ChatLinks.rewrite(site + "/room/!abc-D_9:reddit.com/event/$ev-1_x"));
            assertEquals(MESSAGE, ChatLinks.rewrite(site + "/room/!abc-D_9%3Areddit.com/event/%24ev-1_x/"));
            assertEquals(ROOM + "?thread_id=%24ev-1_x",
                    ChatLinks.rewrite(site + "/room/!abc-D_9%3Areddit.com/event/%24ev-1_x/thread"));
        }
    }

    @Test
    public void otherAddressesStayAsTheyAre() {
        for (String link : new String[]{null, "", "hello", "https://www.reddit.com/", "https://www.reddit.com/chat",
                "https://www.reddit.com/chat/", "https://www.reddit.com/chat/room/create", "https://chat.reddit.com/requests/",
                "https://www.reddit.com/chat/room/!a:reddit.com/settings", "https://www.reddit.com/chat/room/!",
                "https://www.reddit.com/chat/room/!a:reddit.com/event/create", "https://www.reddit.com/chat/room/%zz",
                "https://www.reddit.com/chat/room/!a:reddit.com/event/$b/other", "https://www.reddit.com/room/!a:reddit.com",
                "https://www.reddit.com/r/chat/comments/abc/room/", "https://example.com/chat/room/!a:reddit.com",
                "https://reddit.com.example.com/chat/room/!a:reddit.com", "https://notreddit.com/chat/room/!a:reddit.com",
                "https://reddit.com@example.com/chat/room/!a:reddit.com", ROOM, MESSAGE})
            assertNull(link, ChatLinks.rewrite(link));
    }

    @Test
    public void onlyLinksIntoAThreadSkipTheChatsLookup() {
        assertTrue(ChatLinks.inThread(ChatLinks.link("!a:reddit.com", "$b", "$c")));
        assertFalse(ChatLinks.inThread(ChatLinks.link("!a:reddit.com", "$b", null)));
        assertFalse(ChatLinks.inThread("https://example.com/?thread_id=1"));
    }

    @Test
    public void aMessageLinkNamesTheMessageAndItsThread() {
        assertEquals(MESSAGE, ChatLinks.messageLink("!abc-D_9:reddit.com", "$ev-1_x", null));
        Map<String, Object> relation = new HashMap<>();
        relation.put("rel_type", "m.thread");
        relation.put("event_id", "$root");
        assertEquals(MESSAGE + "?thread_id=%24root", ChatLinks.messageLink("!abc-D_9:reddit.com", "$ev-1_x",
                Collections.singletonMap("m.relates_to", relation)));
        relation.put("rel_type", "m.replace");
        assertNull(ChatLinks.thread(Collections.singletonMap("m.relates_to", relation)));
    }

    @Test
    public void aMessageTheServerDoesNotHaveHasNoLink() {
        assertNull(ChatLinks.messageLink("!a:reddit.com", "$local.12", null));
        assertNull(ChatLinks.messageLink("!a:reddit.com", null, null));
        assertNull(ChatLinks.messageLink(null, "$b", null));
        assertNull(ChatLinks.messageLink("!a:reddit.com", "", null));
    }

    @Test
    public void copyLinkFollowsShareThenCopyText() {
        assertEquals(3, ChatLinks.place(new int[]{9, 1, 2, 8}, 2, 1));
        assertEquals(2, ChatLinks.place(new int[]{9, 1, 8}, 2, 1));
        assertEquals(0, ChatLinks.place(new int[]{8}, 2, 1));
        assertEquals(0, ChatLinks.place(new int[0], 2, 1));
    }
}
