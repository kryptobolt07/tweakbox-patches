package app.tweakbox.extension.reddit;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.*;

public class ChatSearchRegressionTest {
    @Test public void filterIntersectionAndTabParity() throws Exception {
        ChatSearchIndex.Message image = message("a", "one", "image", "pic");
        ChatSearchIndex.Message link = message("b", "one", "", "https://example.org");
        ChatSearchIndex.Message text = message("c", "one", "", "pic");
        ChatSearchIndex.Message other = message("d", "two", "image", "pic");
        ChatSearchIndex index = new ChatSearchIndex(Arrays.asList(image, link, text, other), "me");
        ChatQuery.FilterSpec spec = ChatQuery.FilterSpec.EMPTY.withFrom("sender", "Sender")
                .withHas("image").withHas("link").withOn(LocalDate.of(2026, 1, 1), null);
        for (ChatQuery.ScopeKind scope : ChatQuery.ScopeKind.values()) {
            ChatQuery query = new ChatQuery("", spec.withInRoom("one", "One"), scope, "one", "One", ZoneOffset.UTC);
            ChatSearchIndex scoped = scope == ChatQuery.ScopeKind.GLOBAL ? index
                    : new ChatSearchIndex(Arrays.asList(image, link, text), "me");
            assertEquals(2, scoped.search(query).size());
            assertSame(image, scoped.search(query, ChatSearchIndex.Category.MEDIA).get(0).message);
            assertSame(link, scoped.search(query, ChatSearchIndex.Category.LINKS).get(0).message);
            assertEquals(1, scoped.search(query, ChatSearchIndex.Category.PINS).size());
        }
        assertEquals(1, index.search(new ChatQuery("has:link")).size());
        assertTrue(new ChatQuery("has:link").hasOperators);
        assertFalse(new ChatQuery("two words").hasOperators);
    }

    private static ChatSearchIndex.Message message(String id, String room, String media, String body) {
        return new ChatSearchIndex.Message(id, "sender", "Sender", 1767225600000L, body,
                null, room, room, media, "", "a".equals(id));
    }

    @Test public void directoryNeedsJoinedVisiblePrivateChat() throws Exception {
        JSONObject type = new JSONObject().put("type", "direct");
        JSONArray state = new JSONArray().put(new JSONObject().put("type", "com.reddit.chat.type").put("content", type))
                .put(new JSONObject().put("type", "m.room.member").put("state_key", "other")
                        .put("content", new JSONObject().put("membership", "join").put("displayname", "Pat")));
        JSONObject room = new JSONObject().put("room_id", "!one").put("state", state);
        assertNull(ChatDirectory.parse(room, "me"));
        room.put("membership", "join");
        assertEquals("Pat", ChatDirectory.parse(room, "me").name);
        type.put("type", "community");
        assertNull(ChatDirectory.parse(room, "me"));
        type.put("type", "private_group");
        state.put(new JSONObject().put("type", "m.room.name").put("content", new JSONObject().put("name", "Group")));
        assertTrue(ChatDirectory.parse(room, "me").group);
        assertNull(ChatDirectory.parse(room.put("hidden", true), "me"));
        room.put("hidden", false);
        state.put(new JSONObject().put("type", "m.room.member").put("state_key", "me")
                .put("content", new JSONObject().put("membership", "leave")));
        assertNull(ChatDirectory.parse(room, "me"));
    }

    @Test public void chatPortraitWinsOverProfile() {
        for (String url : Arrays.asList("mxc://chat/icon", "https://i.redd.it/chat.png")) {
            assertEquals(url, ChatCache.resolveAvatarUrl(Collections.singletonMap("me", "profile"), "me", url));
        }
    }
}
