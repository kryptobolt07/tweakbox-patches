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
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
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
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** A full-screen search over one conversation, collapsing to a match bar after a jump. */
final class ChatSearchMode implements TextWatcher {
    private static final int QUERY_DELAY_MS = 120;
    private static final int OPEN_MS = 320;
    private static final int CLOSE_MS = 220;
    private static final int MAX_RECENTS = 6;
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
    private LinearLayout panel;
    private TextView status, coverage, empty, guidance;
    private TextView messagesTab, membersTab;
    private LinearLayout recentActions;
    private final List<String> recents;
    private List<ChatPeople.Member> people = Collections.emptyList();
    private ChatFilters filters;
    private LinearLayout tabs;
    private TextView allTab;
    private boolean members, combined, global, limited;
    private ChatCache cache;
    private String highlight = "";
    private boolean expanded = true;
    private boolean moving;
    private String query = "";
    private String displayed = "";
    private java.util.Set<String> eligible = Collections.emptySet();
    private ValueAnimator morph;
    private Animator reveal;
    private final java.util.Map<View, Integer> hiddenViews = new java.util.IdentityHashMap<>();
    private final Runnable focusField = () -> {
        if (expanded && !this.closing) {
            input.requestFocus();
            showKeyboard();
        }
    };
    private ListView list;
    private LinearLayout bar;
    private TextView count;
    private View listButton;
    private View older;
    private View newer;
    private ChatSearchRows rows;
    private Object backCallback;

    private List<?> messages;
    private List<ChatSearchIndex.Match> matches = Collections.emptyList();
    private Future<?> pending;
    private volatile int revision;
    private int current = -1;
    private String currentEventId;
    private boolean closing;
    private int bottomOffset;
    // Touched only on the worker.
    private List<?> indexedMessages, cachedMessages;
    private ChatSearchIndex index;

    private ChatSearchMode(Activity activity, ViewGroup content, View anchor,
                           ChatSearch.Snapshot snapshot, List<String> recents, Runnable onClosed) {
        this.activity = activity;
        this.content = content;
        this.snapshot = snapshot;
        this.messages = snapshot.messages;
        this.recents = recents;
        this.onClosed = onClosed;
        this.geometry = new Geometry(content, anchor);
    }

    /** Starts search mode over the conversation that hosts {@code anchor}, or returns null. */
    static ChatSearchMode open(View anchor, ChatSearch.Snapshot snapshot, List<String> recents, Runnable onClosed) {
        Activity activity = activity(anchor.getContext());
        if (activity == null) return null;
        View content = activity.findViewById(android.R.id.content);
        if (!(content instanceof ViewGroup)) return null;
        ChatSearchMode mode = new ChatSearchMode(activity, (ViewGroup) content, anchor, snapshot, recents, onClosed);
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
        if (!content.isAttachedToWindow()) {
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
                    queueQuery(0);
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
        if (animate) remember();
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
        if (expanded) animateClose();
        else finish();
    }

    private void finish() {
        closing = true;
        ui.removeCallbacksAndMessages(null);
        worker.shutdownNow();
        exposeConversation();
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
        if (Build.VERSION.SDK_INT >= 28) root.setAccessibilityPaneTitle(context.getString(string(context, "title")));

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
        input.setSaveEnabled(false);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        input.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            if (!query.isEmpty() && query.equals(displayed) && !members && !matches.isEmpty()) jump(0);
            else hideKeyboard();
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
        field.addView(clear, new LinearLayout.LayoutParams(dp(context, 48), -1));
        clear.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            Rect bounds = new Rect();
            clear.getDrawingRect(bounds);
            header.offsetDescendantRectToMyCoords(clear, bounds);
            bounds.top = 0;
            bounds.bottom = header.getHeight();
            header.setTouchDelegate(new android.view.TouchDelegate(bounds, clear));
        });
        pillContent = field;
        pill.addView(field, new FrameLayout.LayoutParams(-1, -1));

        buildPanel(context, background);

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
            if (moving || closing) return;
            expanded = true;
            bar.setVisibility(View.GONE);
            header.setVisibility(View.VISIBLE);
            panel.setVisibility(View.VISIBLE);
            animateOpen();
        });
        older = iconButton(context, "icon_chevron_up", iconColor, "older");
        older.setOnClickListener(view -> step(1));
        newer = iconButton(context, "icon_chevron_down", iconColor, "newer");
        newer.setOnClickListener(view -> step(-1));
        View exit = iconButton(context, "icon_close_24", iconColor, "close");
        exit.setOnClickListener(view -> close(true));
        bar.setVisibility(View.GONE);
        for (View button : new View[] {listButton, older, newer, exit}) {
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
        renderResults(true);
    }

    private TextView label(String style, int color, int height) {
        TextView view = text(activity, style);
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setMinHeight(dp(activity, height));
        view.setPaddingRelative(dp(activity, 16), dp(activity, 6), dp(activity, 16), dp(activity, 6));
        return view;
    }

    private TextView tab(LinearLayout tabs, boolean peopleTab) {
        TextView view = label("Body.Small", color(activity, "rdt_body_text_color"), 48);
        view.setPaddingRelative(dp(activity, 4), dp(activity, 8), dp(activity, 4), dp(activity, 4));
        view.setGravity(Gravity.CENTER);
        view.setTypeface(view.getTypeface(), android.graphics.Typeface.BOLD);
        view.setBackgroundResource(attribute(activity, android.R.attr.selectableItemBackground));
        view.setOnClickListener(button -> {
            if (!combined && members == peopleTab) return;
            combined = false;
            members = peopleTab;
            renderResults(true);
        });
        tabs.addView(view, new LinearLayout.LayoutParams(0, -2, 1));
        return view;
    }

    private void buildPanel(Context context, int background) {
        int secondary = color(context, "rdt_meta_text_color");
        int foreground = color(context, "rdt_body_text_color");
        panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(background);
        panel.setClickable(true);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(-1, -1);
        params.topMargin = geometry.top + geometry.height;
        root.addView(panel, params);
        filters = new ChatFilters(context, this::filtersChanged);
        panel.addView(filters, -1, -2);
        tabs = new LinearLayout(context);
        allTab = tab(tabs, false);
        allTab.setOnClickListener(view -> {
            members = false;
            combined = true;
            renderResults(true);
        });
        messagesTab = tab(tabs, false);
        membersTab = tab(tabs, true);
        panel.addView(tabs, -1, -2);
        View divider = new View(context);
        divider.setBackgroundColor(color(context, "rdt_line_color"));
        panel.addView(divider, -1, Math.max(1, dp(context, 1) / 2));
        status = label("Body.Small", secondary, 44);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        panel.addView(status, -1, -2);
        recentActions = new LinearLayout(context);
        TextView recentTitle = label("Body", foreground, 48);
        recentTitle.setTypeface(recentTitle.getTypeface(), android.graphics.Typeface.BOLD);
        recentTitle.setText(string(context, "recent"));
        recentActions.addView(recentTitle, new LinearLayout.LayoutParams(0, -2, 1));
        TextView clearRecent = label("Body.Small", color(context, "rdt_ds_color_primary"), 48);
        clearRecent.setText(string(context, "clear_recent"));
        clearRecent.setBackgroundResource(attribute(context, android.R.attr.selectableItemBackground));
        clearRecent.setOnClickListener(view -> {
            recents.clear();
            renderResults(true);
        });
        recentActions.addView(clearRecent);
        panel.addView(recentActions, -1, -2);

        empty = label("Body.H3", foreground, 44);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(0, dp(context, 36), 0, 0);
        panel.addView(empty, -1, -2);
        guidance = label("Body.Small", secondary, 36);
        guidance.setGravity(Gravity.CENTER);
        guidance.setText(string(context, "retry"));
        panel.addView(guidance, -1, -2);

        list = new ListView(context);
        list.setDivider(null);
        list.setSelector(attribute(context, android.R.attr.selectableItemBackground));
        list.setClipToPadding(false);
        coverage = label("Body.Small", secondary, 56);
        coverage.setGravity(Gravity.CENTER);
        list.addFooterView(coverage, null, false);
        rows = new ChatSearchRows(context, snapshot.session, recents);
        list.setAdapter(rows);
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (!query.equals(displayed) || position >= rows.getCount() || moving || closing) return;
            if (rows.isPerson(position)) {
                remember();
                ChatPeople.Member member = people.get(position);
                close(false);
                if (member.room) ChatPeople.navigate(snapshot, member.id, null);
                else ChatPeople.open(snapshot, member);
            } else if (query.isEmpty()) {
                input.setText(recents.get(position));
                input.setSelection(input.length());
            } else jump(rows.messageIndex(position));
        });
        panel.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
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

    private void exposeConversation() {
        for (java.util.Map.Entry<View, Integer> entry : hiddenViews.entrySet()) {
            entry.getKey().setImportantForAccessibility(entry.getValue());
        }
        hiddenViews.clear();
    }

    private void animateOpen() {
        for (int i = 0; i < content.getChildCount(); i++) {
            View sibling = content.getChildAt(i);
            if (sibling == root) continue;
            hiddenViews.put(sibling, sibling.getImportantForAccessibility());
            sibling.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }
        Context context = activity;
        int start = dp(context, 20);
        float end = (float) Math.hypot(Math.max(geometry.iconX, root.getWidth() - geometry.iconX), geometry.height);
        cancelMotion();
        reveal = ViewAnimationUtils.createCircularReveal(header, geometry.iconX, geometry.height / 2, start, end);
        reveal.setDuration(OPEN_MS);
        reveal.setInterpolator(EMPHASIZED);
        reveal.start();

        morph = ValueAnimator.ofFloat(0f, 1f);
        morph.setDuration(OPEN_MS);
        morph.setInterpolator(EMPHASIZED);
        morph.addUpdateListener(animation -> layoutPill((float) animation.getAnimatedValue()));
        layoutPill(0f);
        morph.start();

        back.setAlpha(0f);
        back.setTranslationX(-dp(context, 12));
        back.animate().alpha(1f).translationX(0f).setStartDelay(OPEN_MS / 4).setDuration(OPEN_MS * 3 / 4)
                .setInterpolator(EMPHASIZED).start();

        panel.setAlpha(0f);
        panel.setTranslationY(dp(context, 32));
        panel.animate().translationY(0f).alpha(1f).setDuration(OPEN_MS).setInterpolator(EMPHASIZED).start();
        ui.postDelayed(focusField, ValueAnimator.areAnimatorsEnabled() ? OPEN_MS / 3 : 0);
    }

    private void cancelMotion() {
        ui.removeCallbacks(focusField);
        if (morph != null) morph.cancel();
        if (reveal != null) {
            reveal.removeAllListeners();
            reveal.cancel();
        }
        panel.animate().cancel();
        back.animate().cancel();
    }

    private void animateClose() {
        cancelMotion();
        moving = true;
        Context context = activity;
        panel.animate().alpha(0f).translationY(dp(context, 32)).setDuration(CLOSE_MS)
                .setInterpolator(EMPHASIZED_ACCELERATE).start();
        morph = ValueAnimator.ofFloat(1f, 0f);
        morph.setDuration(CLOSE_MS);
        morph.setInterpolator(EMPHASIZED_ACCELERATE);
        morph.addUpdateListener(animation -> layoutPill((float) animation.getAnimatedValue()));
        morph.start();
        back.animate().alpha(0f).translationX(-dp(context, 12)).setStartDelay(0).setDuration(CLOSE_MS / 2).start();
        float startRadius = (float) Math.hypot(Math.max(geometry.iconX, root.getWidth() - geometry.iconX), geometry.height);
        reveal = ViewAnimationUtils.createCircularReveal(header, geometry.iconX, geometry.height / 2,
                startRadius, dp(context, 20));
        reveal.setDuration(CLOSE_MS);
        reveal.setInterpolator(EMPHASIZED_ACCELERATE);
        reveal.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                moving = false;
                if (closing) {
                    finish();
                } else {
                    exposeConversation();
                    panel.setVisibility(View.INVISIBLE);
                    header.setVisibility(View.INVISIBLE);
                    bar.setVisibility(View.VISIBLE);
                }
            }
        });
        reveal.start();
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
        list.setPadding(0, 0, 0, offset);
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

    private void onBack() {
        if (expanded && input.hasFocus() && keyboardVisible()) {
            hideKeyboard();
        } else {
            close(true);
        }
    }

    private boolean keyboardVisible() {
        WindowInsets insets = root.getRootWindowInsets();
        if (Build.VERSION.SDK_INT >= 30 && insets != null) return insets.isVisible(WindowInsets.Type.ime());
        return bottomOffset > dp(activity, 100);
    }

    // ---- Searching ----------------------------------------------------------------------------

    @Override
    public void beforeTextChanged(CharSequence value, int start, int count, int after) {}

    @Override
    public void onTextChanged(CharSequence value, int start, int before, int count) {}

    @Override
    public void afterTextChanged(Editable value) {
        clear.setVisibility(value.length() == 0 ? View.GONE : View.VISIBLE);
        String next = filters.expression(value.toString().trim());
        if (next.equals(query)) return;
        query = next;
        current = -1;
        currentEventId = null;
        ChatSearchHighlight.clear();
        queueQuery(QUERY_DELAY_MS);
    }

    private void filtersChanged() {
        boolean changedScope = global != filters.global();
        if (changedScope) {
            global = filters.global();
            members = false;
            combined = global;
            matches = Collections.emptyList();
            people = Collections.emptyList();
            eligible = Collections.emptySet();
            limited = false;
            input.setHint(string(activity, global ? "cached_hint" : "hint"));
            renderResults(true);
        }
        current = -1;
        currentEventId = null;
        ChatSearchHighlight.clear();
        query = filters.expression(input.getText().toString().trim());
        displayed = null;
        queueQuery(0);
    }

    private List<ChatPeople.Member> allPeople;
    private List<?> memberSnapshot;

    private void queueQuery(int delay) {
        revision++;
        ui.removeCallbacks(runSearch);
        // Reuse the in-flight cache read across keystrokes. Closing always interrupts it.
        if (pending != null) pending.cancel(!global);
        if (query.isEmpty()) {
            displayed = "";
            matches = Collections.emptyList();
            renderResults(true);
        }
        if (global && eligible.isEmpty()) {
            status.setText(string(activity, "looking"));
            empty.setVisibility(View.GONE);
            guidance.setVisibility(View.GONE);
        }
        ui.postDelayed(runSearch, delay);
    }

    private void submitQuery() {
        final int submitted = revision;
        final List<?> source = messages;
        final String term = query;
        final boolean across = global;
        final String words = input.getText().toString().trim();
        final java.util.Map<String, String> chips = filters.snapshot();
        pending = worker.submit(() -> {
            try {
                ChatSearchIndex selected;
                if (across) {
                    if (cache == null || cachedMessages != source) {
                        cache = new ChatCache(snapshot.session);
                        cachedMessages = source;
                    }
                    selected = cache.index;
                } else {
                    if (indexedMessages != source || index == null) {
                        index = new ChatSearchIndex(source, snapshot.roomId);
                        indexedMessages = source;
                    }
                    selected = index;
                }
                if (submitted != revision) return;
                ChatQuery parsed = new ChatQuery(words, chips);
                List<ChatSearchIndex.Match> found = term.isEmpty() ? Collections.emptyList() : selected.search(parsed);
                boolean partial = across && cache.limited;
                List<ChatPeople.Member> group = across ? filterPeople(cache.rooms, term) : findMembers(term);
                ui.post(() -> {
                    if (closing || revision != submitted) return;
                    boolean reset = !term.equals(displayed);
                    displayed = term;
                    matches = found;
                    people = group;
                    eligible = selected.ids;
                    filters.setSenders(selected.senders);
                    limited = partial;
                    highlight = parsed.highlight;
                    if (currentEventId != null) {
                        current = -1;
                        for (int i = 0; i < found.size(); i++) {
                            if (currentEventId.equals(found.get(i).message.id)) {
                                current = i;
                                break;
                            }
                        }
                        if (current < 0) currentEventId = null;
                    }
                    if (!expanded) updateHighlights();
                    renderResults(reset);
                });
            } catch (InterruptedException cancelled) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException exception) {
                ChatSearch.logFailure("Could not search loaded messages", exception);
                ui.post(() -> {
                    if (closing || revision != submitted) return;
                    matches = Collections.emptyList();
                    people = Collections.emptyList();
                    current = -1;
                    ChatSearchHighlight.clear();
                    renderResults(true);
                    empty.setText(string(activity, "failed"));
                    empty.setVisibility(View.VISIBLE);
                    guidance.setVisibility(View.GONE);
                    list.setVisibility(View.GONE);
                });
            }
        });
    }

    private List<ChatPeople.Member> findMembers(String term) throws InterruptedException {
        if (!snapshot.group) return Collections.emptyList();
        Object model = ChatSearch.model(snapshot);
        if (model == null) return Collections.emptyList();
        List<?> source = ChatPeople.joined(model);
        if (source == null) return Collections.emptyList();
        if (source != memberSnapshot || allPeople == null) {
            allPeople = ChatPeople.read(model, source);
            memberSnapshot = source;
        }
        return filterPeople(allPeople, term);
    }

    private List<ChatPeople.Member> filterPeople(List<ChatPeople.Member> source, String term) throws InterruptedException {
        if (term.isEmpty()) return source;
        String needle = ChatSearchIndex.fold(term);
        List<ChatPeople.Member> result = new ArrayList<>();
        for (ChatPeople.Member member : source) {
            if (Thread.interrupted()) throw new InterruptedException();
            if (member.searchable.contains(needle)) result.add(member);
        }
        return result;
    }

    private String plural(String key, int value) {
        return activity.getResources().getQuantityString(
                resource(activity, "plurals", ChatSearchUi.PREFIX + key), value, value);
    }

    private void renderResults(boolean reset) {
        boolean initial = query.isEmpty();
        tabs.setVisibility(snapshot.group || global ? View.VISIBLE : View.GONE);
        allTab.setVisibility(global ? View.VISIBLE : View.GONE);
        if (global) setTab(allTab, "all", 0, combined);
        if (snapshot.group || global) {
            setTab(messagesTab, "messages", initial ? eligible.size() : matches.size(), !members && !combined);
            setTab(membersTab, global ? "people" : "members", people.size(), members);
        }
        rows.update(matches, people, members, combined, initial, initial ? "" : highlight);
        boolean noMatches = rows.getCount() == 0 && (!initial || members);
        recentActions.setVisibility(initial && !members && !recents.isEmpty() ? View.VISIBLE : View.GONE);
        status.setVisibility(members ? View.GONE : View.VISIBLE);
        status.setText(initial ? activity.getString(string(activity, global ? "everywhere" : "scope"))
                : plural(global ? "cached_count" : "count", matches.size()));
        guidance.setText(string(activity, global ? "cached_retry" : "retry"));
        empty.setVisibility(noMatches ? View.VISIBLE : View.GONE);
        String noPeople = global ? "no_chats" : "no_members";
        empty.setText(string(activity, members ? noPeople : "empty"));
        guidance.setVisibility(noMatches && !members ? View.VISIBLE : View.GONE);
        coverage.setVisibility(initial || members ? View.GONE : View.VISIBLE);
        coverage.setText(limited ? activity.getString(string(activity, "partial"), eligible.size())
                : plural(global ? "cached_coverage" : "coverage", eligible.size()));
        list.setVisibility(View.VISIBLE);
        if (reset) list.setSelection(0);
        updateCount();
    }

    private void setTab(TextView tab, String key, int total, boolean selected) {
        tab.setText(activity.getString(string(activity, key), total));
        tab.setSelected(selected);
        int tint = color(activity, selected ? "rdt_ds_color_primary" : "rdt_meta_text_color");
        tab.setTextColor(tint);
        GradientDrawable underline = new GradientDrawable();
        underline.setCornerRadius(dp(activity, 2));
        underline.setColor(selected ? tint : Color.TRANSPARENT);
        underline.setSize(dp(activity, 64), dp(activity, 3));
        tab.setCompoundDrawablesWithIntrinsicBounds(null, null, null, underline);
    }

    private void remember() {
        if (global || query.isEmpty() || !query.equals(input.getText().toString().trim())
                || !query.equals(displayed) || query.length() > 256) return;
        recents.removeIf(query::equalsIgnoreCase);
        recents.add(0, query);
        if (recents.size() > MAX_RECENTS) recents.remove(recents.size() - 1);
    }

    private void updateCount() {
        int total = matches.size();
        if (current >= 0) count.setText(activity.getString(string(activity, "position"), current + 1, total));
        else count.setText(total == 0 ? activity.getString(string(activity, "none")) : plural("count", total));
        setEnabled(older, current < total - 1);
        setEnabled(newer, current > 0);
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
        ChatSearchIndex.Message target = matches.get(position).message;
        if (target.roomId != null) {
            remember();
            close(false);
            ChatPeople.navigate(snapshot, target.roomId, target.id);
            return;
        }
        current = position;
        currentEventId = matches.get(position).message.id;
        if (expanded) {
            remember();
            expanded = false;
            hideKeyboard();
            animateClose();
        }
        updateCount();
        updateHighlights();
        if (!ChatSearch.scrollTo(snapshot, currentEventId)) {
            ChatSearch.logFailure("Could not jump to a chat message", null);
        }
    }

    private void updateHighlights() {
        ChatSearchHighlight.setQuery(activity, highlight, eligible, currentEventId);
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

    private final class Overlay extends FrameLayout {
        Overlay(Context context) {
            super(context);
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            if (!closing) finish();
        }
    }
}
