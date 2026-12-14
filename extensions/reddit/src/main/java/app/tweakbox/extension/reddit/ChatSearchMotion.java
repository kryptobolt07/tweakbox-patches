package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ChatSearchUi.color;
import static app.tweakbox.extension.reddit.ChatSearchUi.dp;
import static app.tweakbox.extension.reddit.ChatSearchUi.icon;
import static app.tweakbox.extension.reddit.ChatSearchUi.text;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.PixelCopy;
import android.view.View;
import android.view.ViewAnimationUtils;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Transitions for chat search: global open/close, in-room reveal and match bar,
 * parallax push into a chat placeholder, and PixelCopy slide-back to global results.
 */
final class ChatSearchMotion {
    private static final int GLOBAL_OPEN_MS = 220;
    private static final int GLOBAL_CLOSE_MS = 170;
    private static final int ROOM_OPEN_MS = 260;
    private static final int ROOM_CLOSE_MS = 200;
    private static final int BAR_IN_MS = 220;
    private static final int BAR_OUT_MS = 160;
    private static final int PUSH_POP_MS = 280;
    private static final int FALLBACK_POP_MS = 240;
    private static final int REVEAL_MS = 160;
    private static final long CAPTURE_HOLD_MS = 50L;
    private static final float PARALLAX = 0.30f;
    private static final float SCRIM_ALPHA = 0.22f;

    private static final Interpolator EMPHASIZED = new PathInterpolator(0.2f, 0f, 0f, 1f);
    private static final Interpolator ACCELERATE = new PathInterpolator(0.3f, 0f, 0.8f, 0.15f);

    private final Activity activity;
    private final Handler ui;
    private Animator reveal;
    private View scrim;
    private ViewGroup pushLayer;
    private ChatAvatarView pushAvatar;
    private FrameLayout popLayer;
    private ImageView popImage;
    private Bitmap captured;
    private ViewTreeObserver.OnPreDrawListener holdListener;
    private View holdTarget;
    private Runnable holdTimeout;
    private boolean pushDone = true;
    private Runnable pendingReveal;
    private boolean disposed;

    ChatSearchMotion(Activity activity, Handler ui) {
        this.activity = activity;
        this.ui = ui;
    }

    static boolean enabled() {
        return ValueAnimator.areAnimatorsEnabled();
    }

    private static int direction(View view) {
        return view.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? -1 : 1;
    }

    private int widthOf(View view) {
        int w = view.getWidth();
        return w > 0 ? w : activity.getResources().getDisplayMetrics().widthPixels;
    }

    void openGlobal(ViewGroup root, View header, View panel, Runnable onEnd) {
        cancel(root, header, panel, null);
        if (!enabled()) {
            root.setAlpha(1f);
            header.setTranslationY(0f);
            panel.setTranslationY(0f);
            if (onEnd != null) onEnd.run();
            return;
        }
        float rise = dp(activity, 14);
        root.setAlpha(0f);
        header.setTranslationY(rise);
        panel.setTranslationY(rise);
        header.animate().translationY(0f).setDuration(GLOBAL_OPEN_MS).setInterpolator(EMPHASIZED).withLayer().start();
        panel.animate().translationY(0f).setDuration(GLOBAL_OPEN_MS).setInterpolator(EMPHASIZED).withLayer().start();
        root.animate().alpha(1f).setDuration(GLOBAL_OPEN_MS).setInterpolator(EMPHASIZED).withLayer()
                .withEndAction(() -> { if (!disposed && onEnd != null) onEnd.run(); }).start();
    }

    void closeGlobal(ViewGroup root, View header, View panel, Runnable onEnd) {
        cancel(root, header, panel, null);
        if (!enabled()) {
            if (onEnd != null) onEnd.run();
            return;
        }
        float drop = dp(activity, 12);
        header.animate().translationY(drop).setDuration(GLOBAL_CLOSE_MS)
                .setInterpolator(ACCELERATE).withLayer().start();
        panel.animate().translationY(drop).setDuration(GLOBAL_CLOSE_MS)
                .setInterpolator(ACCELERATE).withLayer().start();
        root.animate().alpha(0f).setDuration(GLOBAL_CLOSE_MS).setInterpolator(ACCELERATE).withLayer()
                .withEndAction(() -> { if (!disposed && onEnd != null) onEnd.run(); }).start();
    }

    void openRoom(ViewGroup root, View header, View panel, int iconX, int headerHeight, Runnable onEnd) {
        cancel(root, header, panel, null);
        header.setVisibility(View.VISIBLE);
        panel.setVisibility(View.VISIBLE);
        if (!enabled()) {
            panel.setAlpha(1f);
            panel.setTranslationY(0f);
            if (onEnd != null) onEnd.run();
            return;
        }
        int start = dp(activity, 20);
        float end = (float) Math.hypot(Math.max(iconX, widthOf(root) - iconX), headerHeight);
        reveal = ViewAnimationUtils.createCircularReveal(header, iconX, headerHeight / 2, start, end);
        reveal.setDuration(ROOM_OPEN_MS);
        reveal.setInterpolator(EMPHASIZED);
        reveal.start();
        panel.setAlpha(0f);
        panel.setTranslationY(dp(activity, 20));
        panel.animate().translationY(0f).alpha(1f).setDuration(ROOM_OPEN_MS).setInterpolator(EMPHASIZED)
                .withLayer().withEndAction(() -> { if (!disposed && onEnd != null) onEnd.run(); }).start();
    }

    void reopenRoom(ViewGroup root, View header, View panel, View bar, int iconX, int headerHeight, Runnable onEnd) {
        if (bar != null && bar.getVisibility() == View.VISIBLE) {
            bar.animate().cancel();
            if (!enabled()) {
                bar.setVisibility(View.GONE);
                bar.setAlpha(1f);
                bar.setTranslationY(0f);
            } else {
                bar.animate().translationY(dp(activity, 48)).alpha(0f).setDuration(BAR_OUT_MS)
                        .setInterpolator(ACCELERATE).withLayer().withEndAction(() -> {
                            bar.setVisibility(View.GONE);
                            bar.setAlpha(1f);
                            bar.setTranslationY(0f);
                        }).start();
            }
        }
        openRoom(root, header, panel, iconX, headerHeight, onEnd);
    }

    void collapseToBar(ViewGroup root, View header, View panel, View bar, int iconX, int headerHeight,
                       Runnable onCollapsed) {
        cancel(root, header, panel, bar);
        if (!enabled()) {
            panel.setVisibility(View.INVISIBLE);
            header.setVisibility(View.INVISIBLE);
            bar.setVisibility(View.VISIBLE);
            bar.setAlpha(1f);
            bar.setTranslationY(0f);
            if (onCollapsed != null) onCollapsed.run();
            return;
        }
        bar.setVisibility(View.VISIBLE);
        bar.setAlpha(0f);
        bar.setTranslationY(dp(activity, 48));
        bar.animate().translationY(0f).alpha(1f).setDuration(BAR_IN_MS)
                .setInterpolator(EMPHASIZED).withLayer().start();

        panel.animate().alpha(0f).translationY(dp(activity, 20)).setDuration(ROOM_CLOSE_MS)
                .setInterpolator(ACCELERATE).withLayer().start();
        float startRadius = (float) Math.hypot(Math.max(iconX, widthOf(root) - iconX), headerHeight);
        reveal = ViewAnimationUtils.createCircularReveal(header, iconX, headerHeight / 2,
                startRadius, dp(activity, 20));
        reveal.setDuration(ROOM_CLOSE_MS);
        reveal.setInterpolator(ACCELERATE);
        reveal.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                reveal = null;
                if (disposed) return;
                panel.setVisibility(View.INVISIBLE);
                panel.setAlpha(1f);
                panel.setTranslationY(0f);
                header.setVisibility(View.INVISIBLE);
                if (onCollapsed != null) onCollapsed.run();
            }
        });
        reveal.start();
    }

    void closeRoom(ViewGroup root, View header, View panel, View bar, boolean expanded,
                   int iconX, int headerHeight, Runnable onEnd) {
        cancel(root, header, panel, bar);
        if (!enabled()) {
            if (onEnd != null) onEnd.run();
            return;
        }
        if (!expanded) {
            if (bar == null || bar.getVisibility() != View.VISIBLE) {
                if (onEnd != null) onEnd.run();
                return;
            }
            bar.animate().translationY(dp(activity, 48)).alpha(0f).setDuration(BAR_OUT_MS)
                    .setInterpolator(ACCELERATE).withLayer()
                    .withEndAction(() -> { if (!disposed && onEnd != null) onEnd.run(); }).start();
            return;
        }
        panel.animate().alpha(0f).translationY(dp(activity, 20)).setDuration(ROOM_CLOSE_MS)
                .setInterpolator(ACCELERATE).withLayer().start();
        float startRadius = (float) Math.hypot(Math.max(iconX, widthOf(root) - iconX), headerHeight);
        reveal = ViewAnimationUtils.createCircularReveal(header, iconX, headerHeight / 2,
                startRadius, dp(activity, 20));
        reveal.setDuration(ROOM_CLOSE_MS);
        reveal.setInterpolator(ACCELERATE);
        reveal.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                reveal = null;
                if (!disposed && onEnd != null) onEnd.run();
            }
        });
        reveal.start();
    }

    /**
     * Slide a lightweight placeholder chat page in from the trailing edge while results shift left and dim.
     * Keeps the overlay opaque over Chats home until the real conversation binds and settles.
     */
    void pushToChat(ViewGroup root, View header, View panel, int background, int headerTop, int headerHeight,
                    Object session, String title, String avatarUrl, boolean group) {
        cancel(root, header, panel, null);
        removeTransientLayers(root);

        scrim = new View(activity);
        scrim.setBackgroundColor(Color.BLACK);
        scrim.setAlpha(0f);
        root.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        int width = widthOf(root);
        int dir = direction(root);
        pushLayer = buildPlaceholderChat(background, headerTop, headerHeight, session, title, avatarUrl, group, dir);
        root.setClipChildren(false);
        root.addView(pushLayer, new FrameLayout.LayoutParams(-1, -1));

        if (!enabled()) {
            pushDone = true;
            scrim.setAlpha(SCRIM_ALPHA);
            pushLayer.setTranslationX(0f);
            return;
        }

        int edgeShadow = dp(activity, 12);
        pushDone = false;
        pendingReveal = null;

        pushLayer.setTranslationX(dir * (width + edgeShadow));
        header.animate().translationX(-dir * width * PARALLAX).setDuration(PUSH_POP_MS)
                .setInterpolator(EMPHASIZED).withLayer().start();
        panel.animate().translationX(-dir * width * PARALLAX).setDuration(PUSH_POP_MS)
                .setInterpolator(EMPHASIZED).withLayer().start();
        scrim.animate().alpha(SCRIM_ALPHA).setDuration(PUSH_POP_MS)
                .setInterpolator(EMPHASIZED).withLayer().start();
        pushLayer.animate().translationX(0f).setDuration(PUSH_POP_MS)
                .setInterpolator(EMPHASIZED).withLayer().withEndAction(() -> {
                    pushDone = true;
                    if (disposed) return;
                    if (pendingReveal != null) {
                        Runnable run = pendingReveal;
                        pendingReveal = null;
                        run.run();
                    }
                }).start();
    }

    /** Crossfade the placeholder chat page out once both the slide and destination chat have settled. */
    void revealRealChat(ViewGroup root, Runnable onComplete) {
        if (disposed || root == null || !root.isAttachedToWindow()) {
            if (onComplete != null) onComplete.run();
            return;
        }
        Runnable crossfade = () -> {
            if (disposed || root == null || !root.isAttachedToWindow()) {
                if (onComplete != null) onComplete.run();
                return;
            }
            if (!enabled()) {
                if (onComplete != null) onComplete.run();
                return;
            }
            root.animate().alpha(0f).setDuration(REVEAL_MS).setInterpolator(EMPHASIZED).withLayer()
                    .withEndAction(() -> { if (!disposed && onComplete != null) onComplete.run(); }).start();
        };
        if (!pushDone) pendingReveal = crossfade;
        else crossfade.run();
    }

    /**
     * Hold the first draw for up to 50 ms while PixelCopy snapshots the exiting chat,
     * then slide that snapshot off to the right over the parallax-returning results.
     */
    void popBackToResults(ViewGroup content, ViewGroup root, View header, View panel,
                          Runnable onPreDrawReady, Runnable onEnd) {
        cancel(root, header, panel, null);
        if (!enabled()) {
            ViewTreeObserver.OnPreDrawListener once = new ViewTreeObserver.OnPreDrawListener() {
                @Override public boolean onPreDraw() {
                    if (root.getViewTreeObserver().isAlive()) {
                        root.getViewTreeObserver().removeOnPreDrawListener(this);
                    }
                    holdListener = null;
                    holdTarget = null;
                    if (onPreDrawReady != null) onPreDrawReady.run();
                    if (!disposed && onEnd != null) ui.post(onEnd);
                    return true;
                }
            };
            holdListener = once;
            holdTarget = root;
            root.getViewTreeObserver().addOnPreDrawListener(once);
            return;
        }

        final int width = content.getWidth();
        final int height = content.getHeight();
        final boolean[] copyDone = {false};
        final boolean[] started = {false};
        final boolean[] timedOut = {false};
        final long startMs = SystemClock.uptimeMillis();

        if (width > 0 && height > 0) {
            int[] win = new int[2];
            content.getLocationInWindow(win);
            Rect bounds = new Rect(win[0], win[1], win[0] + width, win[1] + height);
            Bitmap copy = null;
            try {
                copy = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                final Bitmap target = copy;
                PixelCopy.request(activity.getWindow(), bounds, target, result -> {
                    if (disposed || started[0]) {
                        target.recycle();
                        return;
                    }
                    copyDone[0] = true;
                    if (result == PixelCopy.SUCCESS) {
                        captured = target;
                    } else {
                        target.recycle();
                    }
                    root.invalidate();
                }, ui);
            } catch (RuntimeException | OutOfMemoryError failed) {
                if (copy != null) copy.recycle();
                copyDone[0] = true;
            }
        } else {
            copyDone[0] = true;
        }

        holdTimeout = () -> {
            timedOut[0] = true;
            if (!disposed && !started[0]) root.invalidate();
        };
        ui.postDelayed(holdTimeout, CAPTURE_HOLD_MS);

        holdTarget = root;
        holdListener = new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                if (disposed) {
                    clearHold();
                    return true;
                }
                if (!copyDone[0] && !timedOut[0] && SystemClock.uptimeMillis() - startMs < CAPTURE_HOLD_MS) {
                    return false;
                }
                started[0] = true;
                clearHold();
                if (onPreDrawReady != null) onPreDrawReady.run();
                startPopAnimation(root, header, panel, onEnd);
                return true;
            }
        };
        root.getViewTreeObserver().addOnPreDrawListener(holdListener);
    }

    private void startPopAnimation(ViewGroup root, View header, View panel, Runnable onEnd) {
        int width = widthOf(root);
        int dir = direction(root);
        if (captured != null && !captured.isRecycled()) {
            removeTransientLayers(root);
            scrim = new View(activity);
            scrim.setBackgroundColor(Color.BLACK);
            scrim.setAlpha(SCRIM_ALPHA);
            root.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

            popLayer = new FrameLayout(activity);
            popLayer.setClipChildren(false);
            popImage = new ImageView(activity);
            popImage.setScaleType(ImageView.ScaleType.FIT_XY);
            popImage.setImageBitmap(captured);
            popLayer.addView(popImage, new FrameLayout.LayoutParams(-1, -1));
            addLeadingEdgeShadow(popLayer, dir);

            root.setClipChildren(false);
            root.addView(popLayer, new FrameLayout.LayoutParams(-1, -1));

            float offset = -dir * width * PARALLAX;
            header.setTranslationX(offset);
            panel.setTranslationX(offset);
            int travel = width + dp(activity, 12);

            header.animate().translationX(0f).setDuration(PUSH_POP_MS).setInterpolator(EMPHASIZED).withLayer().start();
            panel.animate().translationX(0f).setDuration(PUSH_POP_MS).setInterpolator(EMPHASIZED).withLayer().start();
            scrim.animate().alpha(0f).setDuration(PUSH_POP_MS).setInterpolator(EMPHASIZED).withLayer().start();
            popLayer.animate().translationX(dir * travel).setDuration(PUSH_POP_MS)
                    .setInterpolator(EMPHASIZED).withLayer().withEndAction(() -> {
                        removeTransientLayers(root);
                        recycleCaptured();
                        if (!disposed && onEnd != null) onEnd.run();
                    }).start();
            return;
        }

        // Fallback when PixelCopy fails or times out: opaque backing stays mounted, results glide in.
        float offset = -dir * width * 0.22f;
        header.setTranslationX(offset);
        header.setAlpha(0.65f);
        panel.setTranslationX(offset);
        panel.setAlpha(0.65f);
        header.animate().translationX(0f).alpha(1f).setDuration(FALLBACK_POP_MS)
                .setInterpolator(EMPHASIZED).withLayer().start();
        panel.animate().translationX(0f).alpha(1f).setDuration(FALLBACK_POP_MS)
                .setInterpolator(EMPHASIZED).withLayer()
                .withEndAction(() -> { if (!disposed && onEnd != null) onEnd.run(); }).start();
    }

    private ViewGroup buildPlaceholderChat(int background, int headerTop, int headerHeight,
                                           Object session, String title, String avatarUrl, boolean group, int dir) {
        Context ctx = activity;
        FrameLayout container = new FrameLayout(ctx);
        container.setClipChildren(false);
        container.setClickable(true);

        LinearLayout page = new LinearLayout(ctx);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(background);
        container.addView(page, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPaddingRelative(dp(ctx, 4), 0, dp(ctx, 16), 0);
        LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(-1, headerHeight);
        barParams.topMargin = headerTop;
        page.addView(bar, barParams);

        ImageView back = new ImageView(ctx);
        back.setScaleType(ImageView.ScaleType.CENTER);
        back.setImageResource(icon(ctx, "icon_arrow_back_24"));
        back.setImageTintList(ColorStateList.valueOf(color(ctx, "rdt_nav_icon_color")));
        bar.addView(back, new LinearLayout.LayoutParams(dp(ctx, 48), dp(ctx, 48)));

        pushAvatar = ChatPeople.createAvatarView(ctx);
        LinearLayout.LayoutParams avParams = new LinearLayout.LayoutParams(
                dp(ctx, ChatAvatarView.ROW_WIDTH_DP), dp(ctx, ChatAvatarView.ROW_HEIGHT_DP));
        avParams.setMarginEnd(dp(ctx, 8));
        pushAvatar.setScaleX(0.84f);
        pushAvatar.setScaleY(0.84f);
        bar.addView(pushAvatar, avParams);
        ChatPeople.bindAvatar(pushAvatar, session, avatarUrl == null ? "" : avatarUrl, group);

        TextView label = text(ctx, "Body");
        label.setTypeface(label.getTypeface(), Typeface.BOLD);
        label.setTextColor(color(ctx, "rdt_body_text_color"));
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setText(title == null ? "" : title);
        bar.addView(label, new LinearLayout.LayoutParams(0, -2, 1));

        View divider = new View(ctx);
        divider.setBackgroundColor(color(ctx, "rdt_line_color"));
        page.addView(divider, new LinearLayout.LayoutParams(-1, Math.max(1, dp(ctx, 1) / 2)));

        addLeadingEdgeShadow(container, dir);
        return container;
    }

    private void addLeadingEdgeShadow(FrameLayout layer, int dir) {
        int shadowW = dp(activity, 12);
        View shadow = new View(activity);
        GradientDrawable.Orientation orientation = dir > 0
                ? GradientDrawable.Orientation.RIGHT_LEFT : GradientDrawable.Orientation.LEFT_RIGHT;
        shadow.setBackground(new GradientDrawable(orientation, new int[]{0x28000000, 0x00000000}));
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(shadowW, -1, Gravity.START);
        shadow.setTranslationX(-dir * shadowW);
        layer.addView(shadow, sp);
    }

    void cancel(View root, View header, View panel, View bar) {
        clearHold();
        if (reveal != null) {
            reveal.removeAllListeners();
            reveal.cancel();
            reveal = null;
        }
        if (root != null) root.animate().cancel();
        if (header != null) header.animate().cancel();
        if (panel != null) panel.animate().cancel();
        if (bar != null) bar.animate().cancel();
        if (scrim != null) scrim.animate().cancel();
        if (pushLayer != null) pushLayer.animate().cancel();
        if (popLayer != null) popLayer.animate().cancel();
    }

    void dispose(ViewGroup root, View header, View panel, View bar) {
        disposed = true;
        pendingReveal = null;
        cancel(root, header, panel, bar);
        if (root != null) removeTransientLayers(root);
        recycleCaptured();
    }

    private void clearHold() {
        if (holdTimeout != null) {
            ui.removeCallbacks(holdTimeout);
            holdTimeout = null;
        }
        if (holdListener != null && holdTarget != null) {
            ViewTreeObserver observer = holdTarget.getViewTreeObserver();
            if (observer.isAlive()) observer.removeOnPreDrawListener(holdListener);
        }
        holdListener = null;
        holdTarget = null;
    }

    private void removeTransientLayers(ViewGroup root) {
        if (pushAvatar != null) {
            ChatPeople.cancelImage(pushAvatar);
            pushAvatar = null;
        }
        if (pushLayer != null) {
            pushLayer.animate().cancel();
            root.removeView(pushLayer);
            pushLayer = null;
        }
        if (popImage != null) {
            popImage.setImageDrawable(null);
            popImage = null;
        }
        if (popLayer != null) {
            popLayer.animate().cancel();
            root.removeView(popLayer);
            popLayer = null;
        }
        if (scrim != null) {
            scrim.animate().cancel();
            root.removeView(scrim);
            scrim = null;
        }
    }

    private void recycleCaptured() {
        if (captured != null) {
            if (!captured.isRecycled()) captured.recycle();
            captured = null;
        }
    }
}
