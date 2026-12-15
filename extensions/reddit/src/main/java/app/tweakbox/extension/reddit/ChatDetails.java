package app.tweakbox.extension.reddit;

import android.content.Context;
import android.view.View;

import java.lang.ref.WeakReference;

import kotlin.jvm.functions.Function1;

/**
 * Entry points of the chat details page. With the feature on, the page body below Reddit's top bar is ours, and every
 * action goes through the events Reddit's own rows send. The page closes before anything in the chat opens, so going
 * back always leads to the chat.
 */
public final class ChatDetails {
    private static WeakReference<Object> page = new WeakReference<>(null);

    private static WeakReference<View> view = new WeakReference<>(null);

    private ChatDetails() {}

    static void shown(View next) { view = new WeakReference<>(next); }

    static boolean onScreen() {
        View last = view.get();
        return last != null && last.isAttachedToWindow();
    }

    /** True once the patch is applied. Replaced by the patch. */
    static boolean installed() { return false; }

    /** Called first in each of Reddit's page bodies. True draws our page instead. */
    public static boolean replaces() {
        try {
            return installed() && ExtraFeatures.details();
        } catch (RuntimeException exception) {
            ChatSearch.logFailure("Could not read the chat details setting", exception);
            return false;
        }
    }

    /** Called each time Reddit draws the page, before its body. */
    public static void bind(Object viewModel) { page = new WeakReference<>(viewModel); }

    /** {@code notifications} is null until Reddit knows the setting. */
    public static void renderDirectPage(Object settings, Boolean notifications, Object events, Object persistent,
                                        Object composer) {
        render(false, events, composer, () -> ChatDetailsState.direct(settings, notifications, persistent),
                settings);
    }

    public static void renderGroupPage(Object settings, Boolean notifications, Object events, Object composer) {
        render(true, events, composer, () -> ChatDetailsState.group(settings, notifications), null);
    }

    private interface Reader { ChatDetailsState read(); }

    private static void render(boolean group, Object events, Object composer, Reader reader, Object settings) {
        Target target;
        try {
            target = Target.of(page.get(), group, events, reader.read(), user(settings));
        } catch (RuntimeException exception) {
            ChatSearch.logFailure("Could not read the chat details", exception);
            target = null;
        }
        ChatSearch.renderFullWidthAndroidView(CREATE, new Update(target), composer);
    }

    private static final String REDDIT_USER = "com.reddit.matrix.domain.model.RedditUser";

    /** The other person of a direct chat, as Reddit's own profile sheet wants it. */
    private static Object user(Object settings) {
        if (settings == null) return null;
        for (java.lang.reflect.Field field : settings.getClass().getDeclaredFields()) {
            if (!field.getType().getName().equals(REDDIT_USER)) continue;
            try {
                field.setAccessible(true);
                return field.get(settings);
            } catch (IllegalAccessException | RuntimeException unavailable) {
                return null;
            }
        }
        return null;
    }

    /** The chat this page is about, and the way to act on it. */
    static final class Target {
        final Object viewModel, session;
        final String room;
        final boolean group;
        final ChatDetailsState state;
        private final Function1<Object, Object> events;
        private final Object user;

        private Target(Object viewModel, Object session, String room, boolean group, Function1<Object, Object> events,
                       ChatDetailsState state, Object user) {
            this.viewModel = viewModel;
            this.session = session;
            this.room = room;
            this.group = group;
            this.events = events;
            this.state = state;
            this.user = user;
        }

        @SuppressWarnings("unchecked")
        static Target of(Object viewModel, boolean group, Object events, ChatDetailsState state, Object user) {
            String room = viewModel == null ? null : room(viewModel);
            Object session = room == null ? null : ChatSearch.sessionOf(room);
            return new Target(viewModel, session, room, group, (Function1<Object, Object>) events, state, user);
        }

        /** The same chat. Its state may have changed. */
        boolean same(Target other) {
            return other != null && viewModel == other.viewModel && session == other.session
                    && java.util.Objects.equals(room, other.room) && group == other.group;
        }

        void send(Object event) {
            try {
                events.invoke(event);
            } catch (RuntimeException exception) {
                ChatSearch.logFailure("Could not send a chat settings action", exception);
            }
        }

        void mute(boolean muted) { send(newMute(muted)); }
        void persistent(boolean on) { send(newPersistent(on)); }
        void pin(boolean pinned) { send(pinned ? newPin() : newUnpin()); }
        void leave() { send(newLeave()); }
        void rename() { send(newRename()); }
        void invite() { send(newInvite()); }
        void members() { send(newMembers()); }
        void notificationSettings() { send(newNotificationSettings()); }

        /** Reddit's sheet with View profile, Block and Report. */
        void profile() {
            if (user != null) send(newUserClick(user));
        }

        /** Close the page, then do this in the chat. */
        void leave(ChatErrand errand) {
            ChatErrand.next = errand;
            send(newBack());
            ChatSearch.runErrand();
        }
    }

    // Replaced by the patch.
    private static String room(Object viewModel) { throw new IllegalStateException(); }
    private static Object newMute(boolean muted) { throw new IllegalStateException(); }
    private static Object newPersistent(boolean on) { throw new IllegalStateException(); }
    private static Object newUserClick(Object user) { throw new IllegalStateException(); }
    private static Object newBack() { throw new IllegalStateException(); }
    private static Object newPin() { throw new IllegalStateException(); }
    private static Object newUnpin() { throw new IllegalStateException(); }
    private static Object newLeave() { throw new IllegalStateException(); }
    private static Object newRename() { throw new IllegalStateException(); }
    private static Object newInvite() { throw new IllegalStateException(); }
    private static Object newMembers() { throw new IllegalStateException(); }
    private static Object newNotificationSettings() { throw new IllegalStateException(); }

    interface Block { void bind(Target target); }

    private static final Function1<Context, View> CREATE = ChatDetailsPage::new;

    private static final class Update implements Function1<View, Void> {
        private final Target target;

        Update(Target target) { this.target = target; }

        @Override public Void invoke(View view) {
            try {
                ((Block) view).bind(target);
            } catch (RuntimeException exception) {
                ChatSearch.logFailure("Could not update chat details", exception);
            }
            return null;
        }
    }
}
