package app.tweakbox.extension.reddit;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.text.DateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import kotlin.jvm.functions.Function1;

public final class ChatSearch {
    private static final String LOG_TAG = "TweakboxChatSearch";
    private static final String STRINGS = "tweakbox_reddit_chat_search_";
    private static final Function1<Context, View> CREATE_BUTTON = new ButtonFactory();

    private ChatSearch() {}

    public static void render(Object viewState, Object composer) {
        try {
            Snapshot snapshot = readSnapshot(viewState);
            renderAndroidView(CREATE_BUTTON, new BindButton(snapshot), composer);
        } catch (RuntimeException exception) {
            logFailure("Could not render chat search", exception);
        }
    }

    // The patch replaces these bridges with matched Reddit and Compose calls.
    private static Snapshot readSnapshot(Object viewState) {
        throw new IllegalStateException();
    }

    private static void renderAndroidView(Function1<Context, View> factory,
                                          Function1<View, Void> update, Object composer) {
        throw new IllegalStateException();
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

        Snapshot(Object session, String roomId, List<?> messages) {
            this.session = session;
            this.roomId = roomId;
            this.messages = messages;
        }
    }

    private static final class SearchButton extends ImageButton {
        private Snapshot snapshot;
        private SearchPanel panel;

        SearchButton(Context context) {
            super(context);
            setLayoutParams(new ViewGroup.LayoutParams(dp(context, 44), dp(context, 44)));
            setScaleType(ImageView.ScaleType.CENTER);
            setImageResource(resource(context, "drawable", "icon_search_24"));
            setImageTintList(ColorStateList.valueOf(color(context, "rdt_nav_icon_color")));
            setBackgroundResource(attribute(context, android.R.attr.selectableItemBackgroundBorderless));
            setContentDescription(context.getText(string(context, "title")));
            setTooltipText(getContentDescription());
            setOnClickListener(view -> open());
        }

        void bind(Snapshot next) {
            Snapshot previous = snapshot;
            snapshot = next;
            setVisibility(next == null ? GONE : VISIBLE);
            if (panel == null) return;
            if (next == null || previous.session != next.session || !previous.roomId.equals(next.roomId)) {
                panel.dismiss();
            } else if (previous.messages != next.messages) {
                panel.setMessages(next.messages);
            }
        }

        private void open() {
            if (snapshot == null || panel != null || !isAttachedToWindow()) return;
            try {
                panel = new SearchPanel(getContext(), snapshot, () -> panel = null);
                panel.show();
            } catch (RuntimeException exception) {
                if (panel != null) panel.close();
                panel = null;
                logFailure("Could not open chat search", exception);
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            if (panel != null) panel.dismiss();
            super.onDetachedFromWindow();
        }
    }

    private static final class SearchPanel extends Dialog implements TextWatcher {
        private static final int QUERY_DELAY_MS = 120;
        private final Handler ui = new Handler(Looper.getMainLooper());
        private final Runnable runSearch = this::submitQuery;
        private final ExecutorService worker = Executors.newSingleThreadExecutor();
        private final EditText input;
        private final View clear;
        private final TextView status;
        private final Results rows;
        private final String roomId;
        private List<?> messages;
        private Future<?> pending;
        private int revision;
        // These two fields are touched only on the worker.
        private List<?> indexedMessages;
        private ChatSearchIndex index;

        SearchPanel(Context context, Snapshot snapshot, Runnable onClose) {
            super(context, resource(context, "style", "ThemeOverlay.RedditBase.Dialog"));
            messages = snapshot.messages;
            roomId = snapshot.roomId;

            LinearLayout sheet = new LinearLayout(context);
            sheet.setOrientation(LinearLayout.VERTICAL);
            sheet.setPadding(dp(context, 16), dp(context, 8), dp(context, 16), dp(context, 8));
            sheet.setBackgroundResource(attribute(context,
                    resource(context, "attr", "rdt_modal_bottomsheet_background_drawable")));
            sheet.setFocusableInTouchMode(true);

            LinearLayout titleBar = new LinearLayout(context);
            titleBar.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = text(context, "DisplayH3");
            title.setText(string(context, "title"));
            titleBar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            ImageButton close = new ImageButton(context);
            close.setLayoutParams(new LinearLayout.LayoutParams(dp(context, 48), dp(context, 48)));
            close.setScaleType(ImageView.ScaleType.CENTER);
            close.setImageResource(resource(context, "drawable", "icon_close_24"));
            close.setImageTintList(ColorStateList.valueOf(color(context, "rdt_nav_icon_color")));
            close.setContentDescription(context.getText(resource(context, "string", "action_close")));
            close.setBackgroundResource(attribute(context, android.R.attr.selectableItemBackgroundBorderless));
            close.setOnClickListener(view -> dismiss());
            titleBar.addView(close);
            sheet.addView(titleBar);

            FrameLayout field = new FrameLayout(context);
            LayoutInflater.from(context).inflate(resource(context, "layout", "merge_edit_text_search_view"), field);
            input = field.findViewById(resource(context, "id", "search_view"));
            input.setHint(string(context, "title"));
            input.setTextColor(color(context, "rdt_body_text_color"));
            input.setHintTextColor(color(context, "rdt_hint_text_color"));
            input.setSingleLine(true);
            input.addTextChangedListener(this);
            clear = field.findViewById(resource(context, "id", "clear_view"));
            clear.setOnClickListener(view -> input.setText(""));
            sheet.addView(field);

            TextView scope = text(context, "Meta");
            scope.setText(string(context, "scope"));
            scope.setPadding(0, dp(context, 8), 0, dp(context, 4));
            sheet.addView(scope);
            FrameLayout results = new FrameLayout(context);
            status = text(context, "Body");
            status.setGravity(Gravity.CENTER);
            status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            status.setText(string(context, "prompt"));
            rows = new Results(context);
            ListView list = new ListView(context);
            list.setAdapter(rows);
            list.setDivider(null);
            list.setItemsCanFocus(false);
            results.addView(list);
            results.addView(status, new FrameLayout.LayoutParams(-1, -1));
            int height = context.getResources().getDisplayMetrics().heightPixels;
            sheet.addView(results, new LinearLayout.LayoutParams(-1, Math.min(dp(context, 280), height / 3)));
            requestWindowFeature(Window.FEATURE_NO_TITLE);
            setContentView(sheet);
            Window window = getWindow();
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(-1, -2);
            window.setGravity(Gravity.BOTTOM);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            setOnDismissListener(dialog -> {
                close();
                onClose.run();
            });
            sheet.requestFocus();
        }

        void setMessages(List<?> snapshot) {
            messages = snapshot;
            rows.replace(Collections.emptyList());
            queueQuery(0);
        }

        private void queueQuery(int delay) {
            revision++;
            ui.removeCallbacks(runSearch);
            if (pending != null) pending.cancel(true);
            if (input.getText().toString().trim().isEmpty()) {
                showResults(Collections.emptyList(), "prompt");
                return;
            }
            status.setVisibility(View.GONE);
            ui.postDelayed(runSearch, delay);
        }

        private void submitQuery() {
            final int submittedRevision = revision;
            List<?> snapshot = messages;
            String query = input.getText().toString().trim();
            pending = worker.submit(() -> {
                try {
                    if (indexedMessages != snapshot) {
                        index = new ChatSearchIndex(snapshot, roomId);
                        indexedMessages = snapshot;
                    }
                    List<ChatSearchIndex.Match> matches = index.search(query);
                    ui.post(() -> {
                        if (isShowing() && revision == submittedRevision) showResults(matches, "empty");
                    });
                } catch (InterruptedException cancelled) {
                    Thread.currentThread().interrupt();
                } catch (RuntimeException exception) {
                    logFailure("Could not search loaded messages", exception);
                    ui.post(() -> {
                        if (isShowing() && revision == submittedRevision) {
                            showResults(Collections.emptyList(), "failed");
                        }
                    });
                } catch (Throwable error) {
                    Log.e(LOG_TAG, "search error", error);
                    ui.post(() -> {
                        if (isShowing() && revision == submittedRevision) {
                            showResults(Collections.emptyList(), "failed");
                        }
                    });
                }
            });
        }

        private void showResults(List<ChatSearchIndex.Match> matches, String emptyStatus) {
            rows.replace(matches);
            status.setText(string(status.getContext(), emptyStatus));
            status.setVisibility(matches.isEmpty() ? View.VISIBLE : View.GONE);
        }

        void close() {
            revision++;
            ui.removeCallbacksAndMessages(null);
            worker.shutdownNow();
            rows.replace(Collections.emptyList());
            messages = Collections.emptyList();
        }

        @Override
        public void beforeTextChanged(CharSequence value, int start, int count, int after) {}

        @Override
        public void onTextChanged(CharSequence value, int start, int before, int count) {}

        @Override
        public void afterTextChanged(Editable value) {
            clear.setVisibility(value.length() == 0 ? View.GONE : View.VISIBLE);
            queueQuery(QUERY_DELAY_MS);
        }
    }

    private static final class Results extends BaseAdapter {
        private final Context context;
        private final DateFormat date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);
        private List<ChatSearchIndex.Match> matches = Collections.emptyList();

        Results(Context context) { this.context = context; }

        void replace(List<ChatSearchIndex.Match> next) {
            matches = next;
            notifyDataSetChanged();
        }

        @Override public int getCount() { return matches.size(); }
        @Override public ChatSearchIndex.Match getItem(int position) { return matches.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int position) { return false; }

        @Override
        public View getView(int position, View recycled, ViewGroup parent) {
            LinearLayout row = (LinearLayout) recycled;
            if (row == null) {
                row = new LinearLayout(context);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(0, dp(context, 8), 0, dp(context, 8));
                row.addView(text(context, "Meta"));
                row.addView(text(context, "Body"));
            }
            ChatSearchIndex.Match match = getItem(position);
            ChatSearchIndex.Message message = match.message;
            String time = message.timestamp == 0 ? "" : date.format(new Date(message.timestamp));
            TextView byline = (TextView) row.getChildAt(0);
            String sender = message.sender;
            byline.setText(sender == null || sender.isEmpty() ? time : time.isEmpty() ? sender
                    : context.getString(string(context, "metadata"), sender, time));
            byline.setVisibility(byline.length() == 0 ? View.GONE : View.VISIBLE);
            ((TextView) row.getChildAt(1)).setText(match.excerpt());
            return row;
        }
    }

    private static TextView text(Context context, String appearance) {
        TextView view = new TextView(context);
        view.setTextAppearance(resource(context, "style", "TextAppearance.RedditBase." + appearance));
        return view;
    }

    private static int dp(Context context, int value) {
        return Math.round(context.getResources().getDisplayMetrics().density * value);
    }

    private static int string(Context context, String suffix) {
        return resource(context, "string", STRINGS + suffix);
    }

    private static int resource(Context context, String type, String name) {
        int id = context.getResources().getIdentifier(name, type, context.getPackageName());
        if (id == 0) throw new IllegalStateException("Missing Reddit " + type + " resource " + name);
        return id;
    }

    private static int attribute(Context context, int id) {
        TypedValue value = new TypedValue();
        return context.getTheme().resolveAttribute(id, value, true) ? value.resourceId : 0;
    }

    private static int color(Context context, String name) {
        TypedValue value = new TypedValue();
        if (!context.getTheme().resolveAttribute(resource(context, "attr", name), value, true)) {
            throw new IllegalStateException("Missing Reddit theme attribute " + name);
        }
        return value.resourceId == 0 ? value.data : context.getColor(value.resourceId);
    }

    private static void logFailure(String operation, RuntimeException exception) {
        Log.w(LOG_TAG, operation + " (" + exception.getClass().getSimpleName() + ")");
    }
}
