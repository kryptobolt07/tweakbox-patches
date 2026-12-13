package app.tweakbox.extension.reddit;

import android.content.Context;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

final class ChatPeople {
    private ChatPeople() {}

    static final class Member {
        final String id;
        final String name;
        final String username;
        final String avatar;
        final boolean host, room;
        final String searchable;

        Member(String id, String displayName, String avatar, int level) {
            this(id, displayName, avatar, level, false);
        }

        Member(String id, String displayName, String avatar, int level, boolean room) {
            this.room = room;
            this.id = id;
            int colon = id.indexOf(':');
            String local = colon > 1 ? id.substring(1, colon) : id;
            name = displayName == null || displayName.isEmpty() ? local : displayName;
            username = name.startsWith("u/") ? name.substring(2) : name;
            this.avatar = avatar;
            host = level >= 100;
            searchable = ChatSearchIndex.fold(name + "\nu/" + username + "\n" + local);
        }
    }

    static List<Member> read(Object model, List<?> source) throws InterruptedException {
        Object power = levels(model);
        List<Member> people = new ArrayList<>(source.size());
        for (Object item : source) {
            if (Thread.interrupted()) throw new InterruptedException();
            Member member = member(item, power);
            if (member != null) people.add(member);
        }
        return people;
    }

    static void open(ChatSearch.Snapshot snapshot, Member member) {
        try {
            Object model = ChatSearch.model(snapshot);
            if (model != null) profile(model, snapshot.roomId, member.id);
        } catch (RuntimeException exception) {
            ChatSearch.logFailure("Could not open chat profile", exception);
        }
    }

    static void navigate(ChatSearch.Snapshot snapshot, String roomId, String eventId) {
        try {
            Object model = ChatSearch.model(snapshot);
            if (model != null) conversation(model, roomId, eventId);
        } catch (RuntimeException exception) {
            ChatSearch.logFailure("Could not open chat result", exception);
        }
    }

    static void bindAvatar(View view, Object session, String url) {
        if (url != null && url.equals(view.getTag())) return;
        view.setTag(url);
        try {
            load(view, session, url, ChatSearchUi.dp(view.getContext(), 40));
        } catch (RuntimeException exception) {
            ChatSearch.logFailure("Could not bind cached avatar", exception);
        }
    }

    // Replaced at patch time with the app's own room state, navigation and image loader.
    static List<?> joined(Object model) { throw new IllegalStateException(); }
    private static Object levels(Object model) { throw new IllegalStateException(); }
    private static Member member(Object summary, Object power) { throw new IllegalStateException(); }
    private static void profile(Object model, String room, String user) { throw new IllegalStateException(); }
    private static void conversation(Object model, String room, String event) { throw new IllegalStateException(); }
    static View avatar(Context context) { throw new IllegalStateException(); }
    private static void load(View view, Object session, String url, int pixels) { throw new IllegalStateException(); }
}
