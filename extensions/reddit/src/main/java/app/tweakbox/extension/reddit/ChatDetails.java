package app.tweakbox.extension.reddit;

import android.content.Context;
import android.view.View;

import java.lang.ref.WeakReference;

import kotlin.jvm.functions.Function1;

/**
 * Entry points of the blocks added to Reddit's own chat settings page. Reddit's rows stay as they are. The page closes
 * before anything in the chat opens, so going back always leads to the chat.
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

    /** Called each time Reddit draws the page, before its parts. */
    public static void bind(Object viewModel) { page = new WeakReference<>(viewModel); }

    /** Called right below the name. {@code notifications} is null until Reddit knows the setting. */
    public static void renderDirectActions(Boolean notifications, Object composer) {
        render(false, true, notifications, composer);
    }

    public static void renderGroupActions(Boolean notifications, Object composer) {
        render(true, true, notifications, composer);
    }

    /** Called after Reddit's last row. */
    public static void renderDirectShared(Object composer) { render(false, false, null, composer); }
    public static void renderGroupShared(Object composer) { render(true, false, null, composer); }

    private static void render(boolean group, boolean actions, Boolean notifications, Object composer) {
        try {
            ChatSearch.renderFullWidthAndroidView(new Create(actions),
                    new Update(Target.of(page.get(), group), notifications), composer);
        } catch (RuntimeException exception) {
            ChatSearch.logFailure("Could not extend chat details", exception);
        }
    }

    /** The chat this page is about. */
    static final class Target {
        final Object viewModel, session;
        final String room;
        final boolean group;

        private Target(Object viewModel, Object session, String room, boolean group) {
            this.viewModel = viewModel;
            this.session = session;
            this.room = room;
            this.group = group;
        }

        static Target of(Object viewModel, boolean group) {
            String room = viewModel == null ? null : room(viewModel);
            Object session = room == null ? null : ChatSearch.sessionOf(room);
            return session == null ? null : new Target(viewModel, session, room, group);
        }

        boolean same(Target other) {
            return other != null && viewModel == other.viewModel && session == other.session
                    && room.equals(other.room) && group == other.group;
        }

        void mute(boolean muted) {
            try {
                ChatSearch.dispatch(viewModel, newMute(muted));
            } catch (RuntimeException exception) {
                ChatSearch.logFailure("Could not change chat notifications", exception);
            }
        }

        /** Close the page, then do this in the chat. */
        void leave(ChatErrand errand) {
            try {
                ChatErrand.next = errand;
                ChatSearch.dispatch(viewModel, newBack());
                ChatSearch.runErrand();
            } catch (RuntimeException exception) {
                ChatSearch.logFailure("Could not return to the chat", exception);
            }
        }
    }

    // Replaced by the patch.
    private static String room(Object viewModel) { throw new IllegalStateException(); }
    private static Object newMute(boolean muted) { throw new IllegalStateException(); }
    private static Object newBack() { throw new IllegalStateException(); }

    interface Block { void bind(Target target, Boolean notifications); }

    private static final class Create implements Function1<Context, View> {
        private final boolean actions;

        Create(boolean actions) { this.actions = actions; }

        @Override public View invoke(Context context) {
            return actions ? new ChatDetailsActions(context) : new ChatDetailsShared(context);
        }
    }

    private static final class Update implements Function1<View, Void> {
        private final Target target;
        private final Boolean notifications;

        Update(Target target, Boolean notifications) {
            this.target = target;
            this.notifications = notifications;
        }

        @Override public Void invoke(View view) {
            try {
                ((Block) view).bind(target, notifications);
            } catch (RuntimeException exception) {
                ChatSearch.logFailure("Could not update chat details", exception);
            }
            return null;
        }
    }
}
