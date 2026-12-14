package app.tweakbox.extension.reddit;

import java.util.Set;

/**
 * What the open search still needs from Reddit. Results are newest first, so a search has enough once every message
 * newer than the last result on screen has been looked at. Opening one chat's search asks for that whole chat.
 */
final class ChatDemand {
    /** Requests one search may send before it waits for the user to ask for more. */
    private static final int SEARCH = 300, SEARCH_METERED = 100, BROWSE = 12;

    /** Identifies the search. The same key continues, a new one starts over. */
    final String key;
    final Set<String> rooms;
    final ChatHistoryCursor.Window window;
    /** The oldest result needed now. Zero when the results do not fill the screen yet. */
    final long settled;
    final boolean whole;
    private final boolean criteria;

    private ChatDemand(String key, Set<String> rooms, ChatHistoryCursor.Window window, long settled,
                       boolean whole, boolean criteria) {
        this.key = key;
        this.rooms = rooms;
        this.window = window;
        this.settled = settled;
        this.whole = whole;
        this.criteria = criteria;
    }

    /** Complete chats. The wanted dates come first. */
    static ChatDemand chats(String key, Set<String> rooms, ChatHistoryCursor.Window window) {
        return new ChatDemand(key, rooms, window, 0, true, true);
    }

    /** Enough results from any of these chats. */
    static ChatDemand results(String key, Set<String> rooms, ChatHistoryCursor.Window window, long settled,
                              boolean criteria) {
        return new ChatDemand(key, rooms, window, settled, false, criteria);
    }

    int budget(boolean metered) {
        return whole ? Integer.MAX_VALUE : !criteria ? BROWSE : metered ? SEARCH_METERED : SEARCH;
    }
}
