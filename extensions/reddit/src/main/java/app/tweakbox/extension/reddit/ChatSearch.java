package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ChatSearchUi.attribute;
import static app.tweakbox.extension.reddit.ChatSearchUi.color;
import static app.tweakbox.extension.reddit.ChatSearchUi.dp;
import static app.tweakbox.extension.reddit.ChatSearchUi.icon;
import static app.tweakbox.extension.reddit.ChatSearchUi.string;

import android.content.Context;
import android.content.res.ColorStateList;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.ArrayList;

import kotlin.jvm.functions.Function1;

/** Entry points called from the patched Reddit chat screen. */
public final class ChatSearch {
    static final String LOG_TAG = "TweakboxChatSearch";
    private static final Function1<Context, View> CREATE_BUTTON = new ButtonFactory();
    private static final ViewModels VIEW_MODELS = new ViewModels();

    private ChatSearch() {}

    /** Called from the conversation header composable with its view state and composer. */
    public static void render(Object viewState, Object composer) {
        try {
            Snapshot snapshot = readSnapshot(viewState);
            renderAndroidView(CREATE_BUTTON, new BindButton(snapshot), composer);
        } catch (RuntimeException exception) {
            logFailure("Could not render chat search", exception);
        }
    }

    /** Called when the chat view model emits a view state, to remember which view model owns the room. */
    public static void bindViewModel(Object viewState, Object viewModel) {
        try {
            Snapshot snapshot = readSnapshot(viewState);
            if (snapshot != null) VIEW_MODELS.put(snapshot, viewModel);
        } catch (RuntimeException exception) {
            logFailure("Could not bind chat search", exception);
        }
    }

    /** Asks the conversation to scroll to and flash a message, the way its own deep links do. */
    static boolean scrollTo(Snapshot snapshot, String eventId) {
        Object viewModel = VIEW_MODELS.get(snapshot);
        if (viewModel == null) return false;
        try {
            dispatch(viewModel, newScrollToMessage(eventId));
            return true;
        } catch (RuntimeException exception) {
            logFailure("Could not scroll to a chat message", exception);
            return false;
        }
    }

    static Object model(Snapshot snapshot) {
        return VIEW_MODELS.get(snapshot);
    }

    // The patch replaces these bridges with matched Reddit and Compose calls.
    private static Snapshot readSnapshot(Object viewState) {
        throw new IllegalStateException();
    }

    private static void renderAndroidView(Function1<Context, View> factory,
                                          Function1<View, Void> update, Object composer) {
        throw new IllegalStateException();
    }

    private static Object newScrollToMessage(String eventId) {
        throw new IllegalStateException();
    }

    private static void dispatch(Object viewModel, Object event) {
        throw new IllegalStateException();
    }

    static void logFailure(String operation, RuntimeException exception) {
        Log.w(LOG_TAG, exception == null ? operation : operation + " (" + exception.getClass().getSimpleName() + ")");
    }

    // Explicit implementors instead of lambdas: R8 runs before dex desugaring, so an
    // invokedynamic implementation is generated after shrinking and loses its bridge method.
    private static final class ButtonFactory implements Function1<Context, View> {
        @Override
        public View invoke(Context context) {
            return new SearchButton(context);
        }
    }

    private static final class BindButton implements Function1<View, Void> {
        private final Snapshot snapshot;

        BindButton(Snapshot snapshot) {
            this.snapshot = snapshot;
        }

        @Override
        public Void invoke(View view) {
            try {
                ((SearchButton) view).bind(snapshot);
            } catch (RuntimeException exception) {
                logFailure("Could not update chat search", exception);
            }
            return null;
        }
    }

    static final class Snapshot {
        final Object session;
        final String roomId;
        final List<?> messages;
        final boolean group;

        Snapshot(Object session, String roomId, List<?> messages, boolean group) {
            this.session = session;
            this.roomId = roomId;
            this.messages = messages;
            this.group = group;
        }
    }

    /** The few most recent chat view models, keyed by session and room. Weak, so screens are not leaked. */
    private static final class ViewModels {
        private static final int SIZE = 4;
        private final WeakReference<?>[] sessions = new WeakReference<?>[SIZE];
        private final String[] rooms = new String[SIZE];
        private final WeakReference<?>[] models = new WeakReference<?>[SIZE];
        private int next;

        synchronized void put(Snapshot snapshot, Object viewModel) {
            int slot = find(snapshot);
            if (slot >= 0) {
                if (models[slot].get() != viewModel) models[slot] = new WeakReference<>(viewModel);
                return;
            }
            slot = next;
            next = (next + 1) % SIZE;
            sessions[slot] = new WeakReference<>(snapshot.session);
            rooms[slot] = snapshot.roomId;
            models[slot] = new WeakReference<>(viewModel);
        }

        synchronized Object get(Snapshot snapshot) {
            int slot = find(snapshot);
            return slot < 0 ? null : models[slot].get();
        }

        private int find(Snapshot snapshot) {
            for (int i = 0; i < SIZE; i++) {
                if (sessions[i] != null && sessions[i].get() == snapshot.session
                        && snapshot.roomId.equals(rooms[i])) {
                    return i;
                }
            }
            return -1;
        }
    }

    private static final class SearchButton extends ImageButton {
        private Snapshot snapshot;
        private ChatSearchMode mode;
        private final List<String> recents = new ArrayList<>();

        SearchButton(Context context) {
            super(context);
            setLayoutParams(new ViewGroup.LayoutParams(dp(context, 48), dp(context, 48)));
            setScaleType(ImageView.ScaleType.CENTER);
            setImageResource(icon(context, "icon_search_24"));
            setImageTintList(ColorStateList.valueOf(color(context, "rdt_nav_icon_color")));
            setBackgroundResource(attribute(context, android.R.attr.selectableItemBackgroundBorderless));
            setContentDescription(context.getText(string(context, "title")));
            setTooltipText(getContentDescription());
            setOnClickListener(view -> open());
        }

        void bind(Snapshot next) {
            if (next == null || snapshot == null || snapshot.session != next.session
                    || !snapshot.roomId.equals(next.roomId)) recents.clear();
            snapshot = next;
            setVisibility(next == null ? GONE : VISIBLE);
            if (mode == null) return;
            if (!mode.isFor(next)) {
                mode.close(false);
            } else {
                mode.setMessages(next.messages);
            }
        }

        private void open() {
            if (snapshot == null || mode != null || !isAttachedToWindow()) return;
            try {
                mode = ChatSearchMode.open(this, snapshot, recents, () -> mode = null);
            } catch (RuntimeException exception) {
                if (mode != null) mode.close(false);
                mode = null;
                logFailure("Could not open chat search", exception);
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            if (mode != null) mode.close(false);
            recents.clear();
            super.onDetachedFromWindow();
        }
    }
}
