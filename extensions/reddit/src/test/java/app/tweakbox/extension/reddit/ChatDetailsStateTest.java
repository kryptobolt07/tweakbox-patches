package app.tweakbox.extension.reddit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Reads the printed state of Reddit's chat settings page. Sample values are made up. */
public class ChatDetailsStateTest {
    private static final String USER = "RedditUser(redditId=t2_abc, matrixId=@t2_abc:reddit.com, name=sample_user, "
            + "profileIconUrl=https://example.com/a.png?width=256&height=256, snoovatarIconUrl=null, isNsfw=false, "
            + "totalKarma=12345, cakeday=1500000000, isBlocked=true, isAcceptingChats=true, "
            + "redditHandle=ParcelableRedditHandle(value=sample_user), verificationStatus=null)";

    @Test public void readsADirectChat() {
        Object settings = printed("DirectChat(redditUser=" + USER + ", canSeePinChatButton=true, "
                + "canSeeUnpinChatButton=false)");
        ChatDetailsState state = ChatDetailsState.direct(settings, Boolean.TRUE, printed("Available(enabled=true, editable=false)"));
        assertEquals("sample_user", state.name);
        assertEquals("https://example.com/a.png?width=256&height=256", state.avatar);
        assertEquals("", state.snoovatar);
        assertEquals(12345, state.karma);
        assertEquals(1500000000L, state.cakeday);
        assertTrue(state.blocked);
        assertTrue(state.canPin);
        assertFalse(state.canUnpin);
        assertEquals(Boolean.FALSE, state.muted);
        assertEquals(ChatDetailsState.Persistent.ON_LOCKED, state.persistent);
    }

    @Test public void readsAGroupWithPunctuationInItsName() {
        Object settings = printed("GroupChat(label=Trips (2026), plans, canSeeInviteButton=true, "
                + "canSeeMembersListButton=true, canSeeRenameButton=false, canSeePinChatButton=false, "
                + "canSeeUnpinChatButton=true, members=MemberCount(capacity=100, joined=7, invited=2, isFull=false))");
        ChatDetailsState state = ChatDetailsState.group(settings, null);
        assertEquals("Trips (2026), plans", state.label);
        assertEquals(7, state.joined);
        assertTrue(state.canInvite);
        assertFalse(state.canRename);
        assertTrue(state.canUnpin);
        assertNull(state.muted);
        assertEquals(ChatDetailsState.Persistent.HIDDEN, state.persistent);
    }

    @Test public void persistentStates() {
        assertEquals(ChatDetailsState.Persistent.LOADING, ChatDetailsState.persistent(printed("Loading")));
        assertEquals(ChatDetailsState.Persistent.HIDDEN, ChatDetailsState.persistent(printed("FeatureDisabled")));
        assertEquals(ChatDetailsState.Persistent.OTHER, ChatDetailsState.persistent(printed("OtherUserOwned(user=" + USER + ")")));
        assertEquals(ChatDetailsState.Persistent.OFF, ChatDetailsState.persistent(printed("Available(enabled=false, editable=true)")));
    }

    @Test public void unreadableStateGivesEmptyValues() {
        ChatDetailsState state = ChatDetailsState.direct(printed("something else"), null, null);
        assertEquals("", state.name);
        assertEquals(0, state.karma);
    }

    private static Object printed(String text) {
        return new Object() {
            @Override public String toString() { return text; }
        };
    }
}
