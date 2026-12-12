package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ChatSearchUi.attribute;
import static app.tweakbox.extension.reddit.ChatSearchUi.color;
import static app.tweakbox.extension.reddit.ChatSearchUi.dp;
import static app.tweakbox.extension.reddit.ChatSearchUi.icon;
import static app.tweakbox.extension.reddit.ChatSearchUi.resource;
import static app.tweakbox.extension.reddit.ChatSearchUi.string;
import static app.tweakbox.extension.reddit.ChatSearchUi.text;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.text.style.BackgroundColorSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.View;
import android.view.ViewAnimationUtils;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.WindowInsets;
import android.view.WindowInsetsAnimation;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Search mode for one open conversation: the header turns into a search field, a results card drops
 * below it and a match bar replaces the composer. Lives in an overlay on the activity's content view.
 */
final class ChatSearchMode implements TextWatcher {
    private static final int QUERY_DELAY_MS = 120;
    private static final int OPEN_MS = 320;
    private static final int CLOSE_MS = 220;
    private static final int CARD_MS = 180;
    private static final Interpolator EMPHASIZED = new PathInterpolator(0.2f, 0f, 0f, 1f);
    private static final Interpolator EMPHASIZED_ACCELERATE = new PathInterpolator(0.3f, 0f, 0.8f, 0.15f);

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable runSearch = this::submitQuery;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Activity activity;
    private final ViewGroup content;
    private final ChatSearch.Snapshot snapshot;
    private final Runnable onClosed;
    private final Geometry geometry;

    private Overlay root;
    private FrameLayout header;
    private View back;
    private FrameLayout pill;
    private View pillContent;
    private EditText input;
    private View clear;
    private MaxHeightFrame card;
    private TextView cardStatus;
    private ListView list;
    private LinearLayout bar;
    private TextView count;
    private View listButton;
    private View older;
    private View newer;
    private Results rows;
    private Object backCallback;

    private List<?> messages;
    private List<ChatSearchIndex.Match> matches = Collections.emptyList();
    private Future<?> pending;
    private int revision;
    private int current = -1;
    private String currentEventId;
    private boolean cardWanted;
    private boolean closing;
    private int bottomOffset;
    // Touched only on the worker.
    private List<?> indexedMessages;
    private ChatSearchIndex index;

    private ChatSearchMode(Activity activity, ViewGroup content, View anchor,
                           ChatSearch.Snapshot snapshot, Runnable onClosed) {
        this.activity = activity;
        this.content = content;
        this.snapshot = snapshot;
        this.messages = snapshot.messages;
        this.onClosed = onClosed;
        this.geometry = new Geometry(content, anchor);
    }

    /** Starts search mode over the conversation that hosts {@code anchor}, or returns null. */
    static ChatSearchMode open(View anchor, ChatSearch.Snapshot snapshot, Runnable onClosed) {
        Activity activity = activity(anchor.getContext());
        if (activity == null) return null;
        View content = activity.findViewById(android.R.id.content);
        if (!(content instanceof ViewGroup)) return null;
        ChatSearchMode mode = new ChatSearchMode(activity, (ViewGroup) content, anchor, snapshot, onClosed);
        mode.sampleHeaderColor();
        return mode;
    }

    // ---- Lifecycle ----------------------------------------------------------------------------

    /** Reads the rendered header colour so the reveal matches every theme, then builds the views. */
    private void sampleHeaderColor() {
        int fallback = color(activity, "rdt_toolbar_color");
        int[] window = new int[2];
        content.getLocationInWindow(window);
        int x = window[0] + content.getWidth() - dp(activity, 3);
        int y = window[1] + geometry.top + dp(activity, 3);
        Bitmap pixel = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        try {
            PixelCopy.request(activity.getWindow(), new Rect(x, y, x + 1, y + 1), pixel, result -> {
                int sampled = result == PixelCopy.SUCCESS ? pixel.getPixel(0, 0) : fallback;
                pixel.recycle();
                if (!closing) show(Color.alpha(sampled) == 255 ? sampled : fallback);
            }, ui);
        } catch (RuntimeException exception) {
            pixel.recycle();
            show(fallback);
        }
    }

    private void show(int background) {
        if (!ViewCompat.isAttached(content)) {
            finish();
            return;
        }
        try {
            build(background);
            content.addView(root, new FrameLayout.LayoutParams(-1, -1));
            registerBack();
            root.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    root.getViewTreeObserver().removeOnPreDrawListener(this);
                    animateOpen();
                    return true;
                }
            });
        } catch (RuntimeException exception) {
            ChatSearch.logFailure("Could not open chat search", exception);
            finish();
        }
    }

    /** Leaves search mode, animated unless the conversation is going away. */
    void close(boolean animate) {
        if (closing) return;
        closing = true;
        revision++;
        ui.removeCallbacks(runSearch);
        ChatSearchHighlight.clear();
        hideKeyboard();
        unregisterBack();
        if (!animate || root == null || !root.isAttachedToWindow()) {
            finish();
            return;
        }
        animateClose();
    }

    private void finish() {
        closing = true;
        ui.removeCallbacksAndMessages(null);
        worker.shutdownNow();
        ChatSearchHighlight.clear();
        unregisterBack();
        if (root != null && root.getParent() == content) content.removeView(root);
        messages = Collections.emptyList();
        onClosed.run();
    }

    boolean isFor(ChatSearch.Snapshot next) {
        return next != null && next.session == snapshot.session && next.roomId.equals(snapshot.roomId);
    }

    void setMessages(List<?> next) {
        if (closing || next == messages) return;
        messages = next;
        queueQuery(0);
    }

    // ---- Views --------------------------------------------------------------------------------

    private void build(int background) {
        Context context = activity;
        int iconColor = color(context, "rdt_nav_icon_color");
        int hintColor = color(context, "rdt_hint_text_color");
        int lineColor = color(context, "rdt_line_color");

        root = new Overlay(context);
        root.setTranslationZ(dp(context, 16));

        header = new FrameLayout(context);
        header.setBackgroundColor(background);
        header.setClickable(true);
        FrameLayout.LayoutParams headerParams = new FrameLayout.LayoutParams(-1, geometry.height);
        headerParams.topMargin = geometry.top;
        root.addView(header, headerParams);

        back = iconButton(context, "icon_arrow_back_24", iconColor, "close");
        back.setOnClickListener(view -> close(true));
        FrameLayout.LayoutParams backParams = new FrameLayout.LayoutParams(dp(context, 48), dp(context, 48),
                Gravity.CENTER_VERTICAL | Gravity.START);
        backParams.leftMargin = dp(context, 4);
        header.addView(back, backParams);

        pill = new FrameLayout(context);
        GradientDrawable pillShape = new GradientDrawable();
        pillShape.setCornerRadius(dp(context, 20));
        pillShape.setColor(color(context, "rdt_field_color"));
        pill.setBackground(pillShape);
        header.addView(pill, new FrameLayout.LayoutParams(dp(context, 40), dp(context, 40),
                Gravity.CENTER_VERTICAL | Gravity.START));

        LinearLayout field = new LinearLayout(context);
        field.setGravity(Gravity.CENTER_VERTICAL);
        ImageView glass = new ImageView(context);
        glass.setImageResource(icon(context, "icon_search_24"));
        glass.setImageTintList(android.content.res.ColorStateList.valueOf(hintColor));
        LinearLayout.LayoutParams glassParams = new LinearLayout.LayoutParams(dp(context, 20), dp(context, 20));
        glassParams.leftMargin = dp(context, 12);
        glassParams.rightMargin = dp(context, 8);
        field.addView(glass, glassParams);
        input = new EditText(context);
        input.setBackground(null);
        input.setPadding(0, 0, 0, 0);
        input.setTextAppearance(resource(context, "style", "TextAppearance.RedditBase.Body"));
        input.setTextColor(color(context, "rdt_body_text_color"));
        input.setHintTextColor(hintColor);
        input.setHint(string(context, "hint"));
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            if (!matches.isEmpty()) jump(0);
            return true;
        });
        input.setOnKeyListener((view, key, event) -> handleBackKey(key, event));
        field.addView(input, new LinearLayout.LayoutParams(0, -1, 1));
        clear = iconButton(context, "icon_close_24", hintColor, "clear");
        clear.setVisibility(View.GONE);
        clear.setOnClickListener(view -> {
            input.setText("");
            input.requestFocus();
            showKeyboard();
        });
        field.addView(clear, new LinearLayout.LayoutParams(dp(context, 40), dp(context, 40)));
        pillContent = field;
        pill.addView(field, new FrameLayout.LayoutParams(-1, -1));

        card = new MaxHeightFrame(context);
        GradientDrawable cardShape = new GradientDrawable();
        cardShape.setCornerRadius(dp(context, 16));
        cardShape.setColor(background);
        cardShape.setStroke(Math.max(1, dp(context, 1) / 2), lineColor);
        card.setBackground(cardShape);
        card.setElevation(dp(context, 6));
        card.setClipToOutline(true);
        card.setVisibility(View.GONE);
        FrameLayout.LayoutParams cardParams = new FrameLayout.LayoutParams(-1, -2);
        cardParams.topMargin = geometry.top + geometry.height + dp(context, 4);
        cardParams.leftMargin = cardParams.rightMargin = dp(context, 8);
        root.addView(card, cardParams);
        rows = new Results(context);
        list = new ListView(context);
        list.setAdapter(rows);
        list.setDivider(null);
        list.setSelector(attribute(context, android.R.attr.selectableItemBackground));
        list.setPadding(0, dp(context, 4), 0, dp(context, 4));
        list.setClipToPadding(false);
        list.setOnItemClickListener((AdapterView<?> parent, View view, int position, long id) -> jump(position));
        card.addView(list, new FrameLayout.LayoutParams(-1, -2));
        cardStatus = text(context, "Body");
        cardStatus.setTextColor(color(context, "rdt_meta_text_color"));
        cardStatus.setGravity(Gravity.CENTER);
        cardStatus.setPadding(dp(context, 16), dp(context, 20), dp(context, 16), dp(context, 20));
        cardStatus.setVisibility(View.GONE);
        card.addView(cardStatus, new FrameLayout.LayoutParams(-1, -2));

        bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setBackgroundColor(background);
        bar.setClickable(true);
        View rule = new View(context);
        rule.setBackgroundColor(lineColor);
        bar.addView(rule, new LinearLayout.LayoutParams(-1, Math.max(1, dp(context, 1) / 2)));
        LinearLayout controls = new LinearLayout(context);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        count = text(context, "Body");
        count.setTextColor(color(context, "rdt_meta_text_color"));
        count.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        count.setSingleLine(true);
        count.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams countParams = new LinearLayout.LayoutParams(0, -2, 1);
        countParams.leftMargin = dp(context, 16);
        controls.addView(count, countParams);
        listButton = iconButton(context, "icon_list_bulleted", iconColor, "results");
        listButton.setOnClickListener(view -> {
            cardWanted = !cardWanted || card.getVisibility() != View.VISIBLE;
            updateCard();
        });
        older = iconButton(context, "icon_chevron_up", iconColor, "older");
        older.setOnClickListener(view -> step(1));
        newer = iconButton(context, "icon_chevron_down", iconColor, "newer");
        newer.setOnClickListener(view -> step(-1));
        for (View button : new View[] {listButton, older, newer}) {
            controls.addView(button, new LinearLayout.LayoutParams(dp(context, 48), dp(context, 48)));
        }
        controls.setPadding(0, dp(context, 4), dp(context, 4), dp(context, 4));
        bar.addView(controls, new LinearLayout.LayoutParams(-1, -2));
        root.addView(bar, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        root.setOnApplyWindowInsetsListener((view, insets) -> {
            applyBottomInset(obscuredBottom(insets));
            return insets;
        });
        input.addTextChangedListener(this);
        followKeyboard();
        updateCount();
    }

    private View iconButton(Context context, String drawable, int tint, String description) {
        ImageButton button = new ImageButton(context);
        button.setScaleType(ImageView.ScaleType.CENTER);
        button.setImageResource(icon(context, drawable));
        button.setImageTintList(android.content.res.ColorStateList.valueOf(tint));
        button.setBackgroundResource(attribute(context, android.R.attr.selectableItemBackgroundBorderless));
        CharSequence label = context.getText(string(context, "action_" + description));
        button.setContentDescription(label);
        button.setTooltipText(label);
        return button;
    }

    // ---- Motion -------------------------------------------------------------------------------

    private void animateOpen() {
        Context context = activity;
        int start = dp(context, 20);
        float end = (float) Math.hypot(Math.max(geometry.iconX, root.getWidth() - geometry.iconX), geometry.height);
        Animator reveal = ViewAnimationUtils.createCircularReveal(header, geometry.iconX, geometry.height / 2, start, end);
        reveal.setDuration(OPEN_MS);
        reveal.setInterpolator(EMPHASIZED);
        reveal.start();

        ValueAnimator grow = ValueAnimator.ofFloat(0f, 1f);
        grow.setDuration(OPEN_MS);
        grow.setInterpolator(EMPHASIZED);
        grow.addUpdateListener(animation -> layoutPill((float) animation.getAnimatedValue()));
        layoutPill(0f);
        grow.start();

        back.setAlpha(0f);
        back.setTranslationX(-dp(context, 12));
        back.animate().alpha(1f).translationX(0f).setStartDelay(OPEN_MS / 4).setDuration(OPEN_MS * 3 / 4)
                .setInterpolator(EMPHASIZED).start();

        bar.setTranslationY(dp(context, 64));
        bar.animate().translationY(0f).setDuration(OPEN_MS).setInterpolator(EMPHASIZED).start();

        ui.postDelayed(() -> {
            if (closing) return;
            input.requestFocus();
            showKeyboard();
        }, OPEN_MS / 3);
    }

    private void animateClose() {
        Context context = activity;
        card.animate().cancel();
        card.animate().alpha(0f).setDuration(CLOSE_MS / 2).start();
        ValueAnimator shrink = ValueAnimator.ofFloat(1f, 0f);
        shrink.setDuration(CLOSE_MS);
        shrink.setInterpolator(EMPHASIZED_ACCELERATE);
        shrink.addUpdateListener(animation -> layoutPill((float) animation.getAnimatedValue()));
        shrink.start();
        back.animate().alpha(0f).translationX(-dp(context, 12)).setStartDelay(0).setDuration(CLOSE_MS / 2).start();
        bar.animate().translationY(bar.getHeight() + bottomOffset).setDuration(CLOSE_MS)
                .setInterpolator(EMPHASIZED_ACCELERATE).start();
        float startRadius = (float) Math.hypot(Math.max(geometry.iconX, root.getWidth() - geometry.iconX), geometry.height);
        Animator conceal = ViewAnimationUtils.createCircularReveal(header, geometry.iconX, geometry.height / 2,
                startRadius, dp(context, 20));
        conceal.setDuration(CLOSE_MS);
        conceal.setInterpolator(EMPHASIZED_ACCELERATE);
        conceal.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                finish();
            }
        });
        conceal.start();
    }

    /** Places the pill between its collapsed position on the icon (0) and its full width (1). */
    private void layoutPill(float progress) {
        int half = dp(activity, 20);
        int startLeft = geometry.iconX - half;
        int startRight = geometry.iconX + half;
        int endLeft = dp(activity, 56);
        int endRight = root.getWidth() - dp(activity, 12);
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) pill.getLayoutParams();
        params.leftMargin = Math.round(startLeft + (endLeft - startLeft) * progress);
        params.width = Math.max(half * 2, Math.round(startRight + (endRight - startRight) * progress) - params.leftMargin);
        pill.setLayoutParams(params);
        pillContent.setAlpha(Math.max(0f, (progress - 0.35f) / 0.65f));
    }

    private void updateCard() {
        boolean show = cardWanted && !closing;
        boolean visible = card.getVisibility() == View.VISIBLE;
        if (show == visible) return;
        card.animate().cancel();
        card.setPivotY(0f);
        if (show) {
            card.setVisibility(View.VISIBLE);
            card.setAlpha(0f);
            card.setScaleY(0.96f);
            card.setTranslationY(-dp(activity, 8));
            card.animate().alpha(1f).scaleY(1f).translationY(0f).setDuration(CARD_MS)
                    .setInterpolator(EMPHASIZED).setListener(null).start();
        } else {
            card.animate().alpha(0f).translationY(-dp(activity, 8)).setDuration(CARD_MS * 2 / 3)
                    .setInterpolator(EMPHASIZED_ACCELERATE).setListener(new AnimatorListenerAdapter() {
                        @Override
                        public void onAnimationEnd(Animator animation) {
                            card.animate().setListener(null);
                            if (!cardWanted || closing) card.setVisibility(View.GONE);
                        }
                    }).start();
        }
    }

    // ---- Keyboard, insets and back ------------------------------------------------------------

    private int obscuredBottom(WindowInsets insets) {
        int obscured;
        if (Build.VERSION.SDK_INT >= 30) {
            obscured = insets.getInsets(WindowInsets.Type.ime() | WindowInsets.Type.navigationBars()).bottom;
        } else {
            obscured = insets.getSystemWindowInsetBottom();
        }
        int[] window = new int[2];
        content.getLocationInWindow(window);
        int below = root.getRootView().getHeight() - (window[1] + content.getHeight());
        return Math.max(0, obscured - below);
    }

    private void applyBottomInset(int offset) {
        if (offset == bottomOffset && bar.getLayoutParams() != null
                && ((FrameLayout.LayoutParams) bar.getLayoutParams()).bottomMargin == offset) return;
        bottomOffset = offset;
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) bar.getLayoutParams();
        params.bottomMargin = offset;
        bar.setLayoutParams(params);
        card.requestLayout();
    }

    private void followKeyboard() {
        if (Build.VERSION.SDK_INT < 30) return;
        root.setWindowInsetsAnimationCallback(new WindowInsetsAnimation.Callback(
                WindowInsetsAnimation.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
            @Override
            public WindowInsets onProgress(WindowInsets insets, List<WindowInsetsAnimation> running) {
                applyBottomInset(obscuredBottom(insets));
                return insets;
            }
        });
    }

    private void showKeyboard() {
        InputMethodManager keyboard = activity.getSystemService(InputMethodManager.class);
        if (keyboard != null) keyboard.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
    }

    private void hideKeyboard() {
        if (input == null) return;
        InputMethodManager keyboard = activity.getSystemService(InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(input.getWindowToken(), 0);
        input.clearFocus();
    }

    private void registerBack() {
        if (Build.VERSION.SDK_INT < 33) return;
        OnBackInvokedCallback callback = this::onBack;
        activity.getOnBackInvokedDispatcher()
                .registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback);
        backCallback = callback;
    }

    private void unregisterBack() {
        if (Build.VERSION.SDK_INT < 33 || backCallback == null) return;
        activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((OnBackInvokedCallback) backCallback);
        backCallback = null;
    }

    private boolean handleBackKey(int key, KeyEvent event) {
        if (key != KeyEvent.KEYCODE_BACK || Build.VERSION.SDK_INT >= 33) return false;
        if (event.getAction() == KeyEvent.ACTION_UP) onBack();
        return true;
    }

    /** Back closes a results card the user reopened from the match bar, otherwise search mode. */
    private void onBack() {
        if (current >= 0 && card.getVisibility() == View.VISIBLE) {
            cardWanted = false;
            updateCard();
        } else {
            close(true);
        }
    }

    // ---- Searching ----------------------------------------------------------------------------

    @Override
    public void beforeTextChanged(CharSequence value, int start, int count, int after) {}

    @Override
    public void onTextChanged(CharSequence value, int start, int before, int count) {}

    @Override
    public void afterTextChanged(Editable value) {
        clear.setVisibility(value.length() == 0 ? View.GONE : View.VISIBLE);
        current = -1;
        currentEventId = null;
        cardWanted = true;
        queueQuery(QUERY_DELAY_MS);
    }

    private void queueQuery(int delay) {
        revision++;
        ui.removeCallbacks(runSearch);
        if (pending != null) pending.cancel(true);
        if (input.getText().toString().trim().isEmpty()) {
            // A new query can finish before the previous card's fade-out ends.
            cardWanted = false;
            card.animate().setListener(null).cancel();
            card.setVisibility(View.GONE);
            showResults(Collections.emptyList(), null);
            return;
        }
        ui.postDelayed(runSearch, delay);
    }

    private void submitQuery() {
        final int submitted = revision;
        final List<?> snapshotMessages = messages;
        final String roomId = snapshot.roomId;
        final String query = input.getText().toString().trim();
        pending = worker.submit(() -> {
            List<ChatSearchIndex.Match> found;
            try {
                if (indexedMessages != snapshotMessages) {
                    index = new ChatSearchIndex(snapshotMessages, roomId);
                    indexedMessages = snapshotMessages;
                }
                found = index.search(query);
            } catch (InterruptedException cancelled) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException exception) {
                ChatSearch.logFailure("Could not search loaded messages", exception);
                found = null;
            }
            final List<ChatSearchIndex.Match> result = found;
            ui.post(() -> {
                if (closing || revision != submitted) return;
                if (result == null) {
                    showFailure();
                } else {
                    showResults(result, query);
                }
            });
        });
    }

    private void showResults(List<ChatSearchIndex.Match> next, String query) {
        matches = next;
        rows.replace(next, query);
        ChatSearchHighlight.setQuery(query == null || next.isEmpty() ? null : query);
        if (currentEventId != null) {
            current = -1;
            for (int i = 0; i < next.size(); i++) {
                if (next.get(i).message.id.equals(currentEventId)) current = i;
            }
            if (current < 0) currentEventId = null;
            ChatSearchHighlight.setCurrent(currentEventId);
        }
        boolean empty = next.isEmpty();
        cardStatus.setText(string(activity, "empty"));
        cardStatus.setVisibility(empty ? View.VISIBLE : View.GONE);
        list.setVisibility(empty ? View.GONE : View.VISIBLE);
        updateCount();
        updateCard();
    }

    private void showFailure() {
        matches = Collections.emptyList();
        rows.replace(matches, null);
        ChatSearchHighlight.setQuery(null);
        cardStatus.setText(string(activity, "failed"));
        cardStatus.setVisibility(View.VISIBLE);
        list.setVisibility(View.GONE);
        count.setText(string(activity, "failed"));
        updateCard();
    }

    private void updateCount() {
        int total = matches.size();
        boolean typed = !input.getText().toString().trim().isEmpty();
        if (!typed) {
            count.setText(string(activity, "scope"));
        } else if (total == 0) {
            count.setText(string(activity, "none"));
        } else if (current >= 0) {
            count.setText(activity.getString(string(activity, "position"), current + 1, total));
        } else {
            count.setText(activity.getResources().getQuantityString(
                    resource(activity, "plurals", ChatSearchUi.PREFIX + "count"), total, total));
        }
        setEnabled(older, total > 0 && current < total - 1);
        setEnabled(newer, total > 0 && current > 0);
        setEnabled(listButton, total > 0);
    }

    private static void setEnabled(View button, boolean enabled) {
        button.setEnabled(enabled);
        button.setAlpha(enabled ? 1f : 0.38f);
    }

    /** Steps through matches: +1 is older, -1 is newer (results are newest first). */
    private void step(int direction) {
        if (matches.isEmpty()) return;
        int next = current < 0 ? 0 : current + direction;
        if (next < 0 || next >= matches.size()) return;
        jump(next);
    }

    private void jump(int position) {
        if (position < 0 || position >= matches.size()) return;
        current = position;
        currentEventId = matches.get(position).message.id;
        cardWanted = false;
        hideKeyboard();
        updateCard();
        updateCount();
        ChatSearchHighlight.setCurrent(currentEventId);
        if (!ChatSearch.scrollTo(snapshot, currentEventId)) {
            ChatSearch.logFailure("Could not jump to a chat message", null);
        }
    }

    // ---- Helpers ------------------------------------------------------------------------------

    private static Activity activity(Context context) {
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) return (Activity) context;
            context = ((ContextWrapper) context).getBaseContext();
        }
        return null;
    }

    /** Header bounds in content coordinates, inferred from the search icon it contains. */
    private static final class Geometry {
        final int top;
        final int height;
        final int iconX;

        Geometry(ViewGroup content, View anchor) {
            int[] origin = new int[2];
            int[] location = new int[2];
            content.getLocationInWindow(origin);
            anchor.getLocationInWindow(location);
            iconX = location[0] - origin[0] + anchor.getWidth() / 2;
            int iconY = location[1] - origin[1] + anchor.getHeight() / 2;
            int composeTop = 0;
            for (ViewParent parent = anchor.getParent(); parent instanceof View; parent = parent.getParent()) {
                if (parent.getClass().getName().endsWith("AndroidComposeView")) {
                    ((View) parent).getLocationInWindow(location);
                    composeTop = location[1] - origin[1];
                    break;
                }
            }
            int statusBar = 0;
            WindowInsets insets = content.getRootWindowInsets();
            if (insets != null) {
                statusBar = Build.VERSION.SDK_INT >= 30
                        ? insets.getInsets(WindowInsets.Type.statusBars()).top
                        : insets.getSystemWindowInsetTop();
                statusBar = Math.max(0, statusBar - origin[1]);
            }
            int headerTop = Math.max(Math.max(0, composeTop), statusBar);
            int headerHeight = 2 * (iconY - headerTop);
            float density = content.getResources().getDisplayMetrics().density;
            if (headerHeight < 44 * density || headerHeight > 96 * density) {
                headerHeight = Math.round(56 * density);
                headerTop = iconY - headerHeight / 2;
            }
            top = headerTop;
            height = headerHeight;
        }
    }

    /** Passes touches through to the conversation except where its children are, and closes the card on outside taps. */
    private final class Overlay extends FrameLayout {
        Overlay(Context context) {
            super(context);
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent event) {
            boolean handled = super.dispatchTouchEvent(event);
            if (!handled && event.getActionMasked() == MotionEvent.ACTION_DOWN
                    && card.getVisibility() == View.VISIBLE && cardWanted) {
                cardWanted = false;
                hideKeyboard();
                updateCard();
                return true;
            }
            return handled;
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            if (!closing) finish();
        }
    }

    /** Caps the results card above the match bar and keyboard. */
    private final class MaxHeightFrame extends FrameLayout {
        MaxHeightFrame(Context context) {
            super(context);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int top = ((FrameLayout.LayoutParams) getLayoutParams()).topMargin;
            int barHeight = bar == null ? 0 : bar.getMeasuredHeight();
            int available = root.getHeight() - top - barHeight - bottomOffset - dp(getContext(), 12);
            int cap = Math.max(dp(getContext(), 120), Math.min(available, root.getHeight() * 3 / 5));
            super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST));
        }
    }

    private final class Results extends BaseAdapter {
        private final Context context;
        private final int highlight;
        private List<ChatSearchIndex.Match> items = Collections.emptyList();
        private int queryLength;

        Results(Context context) {
            this.context = context;
            highlight = ChatSearchHighlight.color(context, false);
        }

        void replace(List<ChatSearchIndex.Match> next, String query) {
            items = next;
            queryLength = query == null ? 0 : query.length();
            notifyDataSetChanged();
        }

        @Override public int getCount() { return items.size(); }
        @Override public ChatSearchIndex.Match getItem(int position) { return items.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View recycled, ViewGroup parent) {
            LinearLayout row = (LinearLayout) recycled;
            if (row == null) {
                row = new LinearLayout(context);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp(context, 16), dp(context, 10), dp(context, 16), dp(context, 10));
                row.setMinimumHeight(dp(context, 48));
                LinearLayout byline = new LinearLayout(context);
                TextView sender = text(context, "Meta");
                sender.setSingleLine(true);
                sender.setEllipsize(TextUtils.TruncateAt.END);
                sender.setTextColor(color(context, "rdt_body_text_color"));
                byline.addView(sender, new LinearLayout.LayoutParams(0, -2, 1));
                TextView time = text(context, "Meta");
                time.setTextColor(color(context, "rdt_meta_text_color"));
                LinearLayout.LayoutParams timeParams = new LinearLayout.LayoutParams(-2, -2);
                timeParams.leftMargin = dp(context, 8);
                byline.addView(time, timeParams);
                row.addView(byline);
                TextView body = text(context, "Body");
                body.setMaxLines(2);
                body.setEllipsize(TextUtils.TruncateAt.END);
                body.setTextColor(color(context, "rdt_body_text_color"));
                LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(-1, -2);
                bodyParams.topMargin = dp(context, 2);
                row.addView(body, bodyParams);
            }
            ChatSearchIndex.Match match = getItem(position);
            ChatSearchIndex.Message message = match.message;
            LinearLayout byline = (LinearLayout) row.getChildAt(0);
            ((TextView) byline.getChildAt(0)).setText(message.sender == null ? "" : message.sender);
            ((TextView) byline.getChildAt(1)).setText(message.timestamp == 0 ? "" : formatTime(message.timestamp));
            String excerpt = match.excerpt();
            int start = match.excerptMatchStart();
            TextView body = (TextView) row.getChildAt(1);
            if (start >= 0 && queryLength > 0 && start + queryLength <= excerpt.length()) {
                SpannableString spanned = new SpannableString(excerpt);
                spanned.setSpan(new BackgroundColorSpan(highlight), start, start + queryLength,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                body.setText(spanned);
            } else {
                body.setText(excerpt);
            }
            return row;
        }

        private CharSequence formatTime(long timestamp) {
            int flags = DateUtils.isToday(timestamp)
                    ? DateUtils.FORMAT_SHOW_TIME
                    : DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH;
            return DateUtils.formatDateTime(context, timestamp, flags);
        }
    }

    private static final class ViewCompat {
        static boolean isAttached(View view) {
            return view.isAttachedToWindow();
        }
    }
}
