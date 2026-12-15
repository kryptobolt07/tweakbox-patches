package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ChatSearchUi.dp;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.SystemClock;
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

import java.util.ArrayList;
import java.util.List;

/**
 * Refresh-rate-adaptive transitions for chat search: global open/close, in-room reveal and match bar,
 * parallax push into the loaded chat, and PixelCopy slide-back to global results.
 * Uses Choreographer-paced RenderNode transforms without nested offscreen layers, staying smooth across
 * 60/90/120/144 Hz and LTPO panels.
 */
final class ChatSearchMotion {
    // The speed of every search transition is set here (interaction contract I04, I05, I08, I09). Exits are faster
    // than enters, and nothing that blocks the user may take longer than 300 ms.
    private static final int GLOBAL_OPEN_MS = 160;
    private static final int GLOBAL_CLOSE_MS = 120;
    private static final int ROOM_OPEN_MS = 180;
    private static final int ROOM_CLOSE_MS = 140;
    private static final int BAR_IN_MS = 160;
    private static final int BAR_OUT_MS = 110;
    private static final int PUSH_POP_MS = 170;
    private static final int FALLBACK_FADE_MS = 100;
    /**
     * Longest wait for the picture of the chat on the way back. The chat stays on screen while it waits, so a longer
     * wait only delays the slide. Giving up shows no chat at all, which reads as the results sliding over it.
     */
    private static final long CAPTURE_HOLD_MS = 120L;
    private static final float PARALLAX = 0.28f;
    private static final float SCRIM_ALPHA = 0.20f;

    /** Smooth ease-out curve that starts cleanly and settles without sub-pixel chatter on 90/120 Hz panels. */
    private static final Interpolator SLIDE_OUT = new PathInterpolator(0.22f, 1f, 0.36f, 1f);
    private static final Interpolator EMPHASIZED = new PathInterpolator(0.2f, 0f, 0f, 1f);
    private static final Interpolator ACCELERATE = new PathInterpolator(0.3f, 0f, 0.8f, 0.15f);

    private final Activity activity;
    private final Handler ui;
    private Animator reveal;
    private View scrim;
    private ViewGroup pushLayer;
    /** Reddit's own views while they slide in. They always go back to their place. */
    private final List<View> incoming = new ArrayList<>();
    private FrameLayout popLayer;
    private ImageView popImage;
    private Bitmap captured;
    private ViewTreeObserver.OnPreDrawListener holdListener;
    private View holdTarget;
    private Runnable holdTimeout;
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
            root.setTranslationY(0f);
            if (onEnd != null) onEnd.run();
            return;
        }
        root.setAlpha(0f);
        root.setTranslationY(dp(activity, 14));
        root.animate().alpha(1f).translationY(0f).setDuration(GLOBAL_OPEN_MS).setInterpolator(SLIDE_OUT)
                .withEndAction(() -> { if (!disposed && onEnd != null) onEnd.run(); }).start();
    }

    void closeGlobal(ViewGroup root, View header, View panel, Runnable onEnd) {
        cancel(root, header, panel, null);
        if (!enabled()) {
            if (onEnd != null) onEnd.run();
            return;
        }
        root.animate().alpha(0f).translationY(dp(activity, 12)).setDuration(GLOBAL_CLOSE_MS)
                .setInterpolator(ACCELERATE)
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
        panel.setTranslationY(dp(activity, 18));
        panel.animate().translationY(0f).alpha(1f).setDuration(ROOM_OPEN_MS).setInterpolator(SLIDE_OUT)
                .withEndAction(() -> { if (!disposed && onEnd != null) onEnd.run(); }).start();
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
                        .setInterpolator(ACCELERATE).withEndAction(() -> {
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
                .setInterpolator(SLIDE_OUT).start();

        panel.animate().alpha(0f).translationY(dp(activity, 18)).setDuration(ROOM_CLOSE_MS)
                .setInterpolator(ACCELERATE).start();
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
                    .setInterpolator(ACCELERATE)
                    .withEndAction(() -> { if (!disposed && onEnd != null) onEnd.run(); }).start();
            return;
        }
        panel.animate().alpha(0f).translationY(dp(activity, 18)).setDuration(ROOM_CLOSE_MS)
                .setInterpolator(ACCELERATE).start();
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
     * Slide Reddit's own chat in over the results, which shift left and dim. The chat is already loaded and drawn
     * below them. It is raised above the results only now, so nothing in it changes while it moves.
     */
    void slideInChat(ViewGroup content, ViewGroup root, View header, View panel, int background, Runnable onEnd) {
        cancel(root, header, panel, null);
        removeTransientLayers(root);
        if (disposed || !enabled() || !root.isAttachedToWindow()) {
            if (onEnd != null) onEnd.run();
            return;
        }
        int width = widthOf(root);
        int dir = direction(root);
        int travel = width + dp(activity, 12);
        scrim = new View(activity);
        scrim.setBackgroundColor(Color.BLACK);
        scrim.setAlpha(0f);
        root.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        // Reddit's page may be transparent in places. This keeps the results from showing through it.
        FrameLayout backing = new FrameLayout(activity);
        backing.setClipChildren(false);
        View page = new View(activity);
        page.setBackgroundColor(background);
        backing.addView(page, new FrameLayout.LayoutParams(-1, -1));
        addLeadingEdgeShadow(backing, dir);
        backing.setTranslationX(dir * travel);
        pushLayer = backing;
        root.setClipChildren(false);
        root.addView(backing, new FrameLayout.LayoutParams(-1, -1));

        for (int i = 0; i < content.getChildCount(); i++) {
            View view = content.getChildAt(i);
            if (view == root || view.getVisibility() != View.VISIBLE || view.getTranslationX() != 0f) continue;
            view.setTranslationX(dir * travel);
            incoming.add(view);
        }
        root.setTranslationZ(-1f);

        // Frame 0 lays the new layers out. The slide starts on the next one.
        root.postOnAnimation(() -> {
            if (disposed || pushLayer == null || scrim == null) return;
            slide(header, -dir * width * PARALLAX);
            slide(panel, -dir * width * PARALLAX);
            for (View view : incoming) slide(view, 0f);
            scrim.animate().alpha(SCRIM_ALPHA).setDuration(PUSH_POP_MS).setInterpolator(SLIDE_OUT).start();
            pushLayer.animate().translationX(0f).setDuration(PUSH_POP_MS).setInterpolator(SLIDE_OUT)
                    .withEndAction(() -> { if (!disposed && onEnd != null) onEnd.run(); }).start();
        });
    }

    private static void slide(View view, float x) {
        view.animate().translationX(x).setDuration(PUSH_POP_MS).setInterpolator(SLIDE_OUT).start();
    }

    /**
     * Pre-mount scrim and snapshot layer before layout, hold the first draw for up to two frames while PixelCopy
     * snapshots the exiting chat, paint frame 0 identically to the chat (paying one-time layout/upload cost),
     * then slide the bitmap off on the next vsync at locked high refresh rate.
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
        final int dir = direction(content);

        // Pre-attach transient views before layout so onPreDraw never triggers a second full layout pass.
        removeTransientLayers(root);
        scrim = new View(activity);
        scrim.setBackgroundColor(Color.BLACK);
        scrim.setAlpha(SCRIM_ALPHA);
        scrim.setVisibility(View.GONE);
        root.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        popLayer = new FrameLayout(activity);
        popLayer.setClipChildren(false);
        popLayer.setVisibility(View.GONE);
        popImage = new ImageView(activity);
        popImage.setScaleType(ImageView.ScaleType.FIT_XY);
        popLayer.addView(popImage, new FrameLayout.LayoutParams(-1, -1));
        addLeadingEdgeShadow(popLayer, dir);
        root.setClipChildren(false);
        root.addView(popLayer, new FrameLayout.LayoutParams(-1, -1));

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
                prepareAndStartPop(root, header, panel, dir, onEnd);
                return true;
            }
        };
        root.getViewTreeObserver().addOnPreDrawListener(holdListener);
    }

    private void prepareAndStartPop(ViewGroup root, View header, View panel, int dir, Runnable onEnd) {
        int width = widthOf(root);
        if (captured != null && !captured.isRecycled() && popLayer != null && popImage != null && scrim != null) {
            popImage.setImageBitmap(captured);
            scrim.setVisibility(View.VISIBLE);
            popLayer.setVisibility(View.VISIBLE);
            float offset = -dir * width * PARALLAX;
            header.setTranslationX(offset);
            panel.setTranslationX(offset);
            int travel = width + dp(activity, 12);

            // Let frame 0 upload the bitmap while sitting seamlessly at x=0, then start smooth RenderThread slide.
            root.postOnAnimation(() -> {
                if (disposed || popLayer == null || scrim == null || !root.isAttachedToWindow()) {
                    removeTransientLayers(root);
                    recycleCaptured();
                    return;
                }
                header.animate().translationX(0f).setDuration(PUSH_POP_MS).setInterpolator(SLIDE_OUT).start();
                panel.animate().translationX(0f).setDuration(PUSH_POP_MS).setInterpolator(SLIDE_OUT).start();
                scrim.animate().alpha(0f).setDuration(PUSH_POP_MS).setInterpolator(SLIDE_OUT).start();
                popLayer.animate().translationX(dir * travel).setDuration(PUSH_POP_MS)
                        .setInterpolator(SLIDE_OUT).withEndAction(() -> {
                            removeTransientLayers(root);
                            recycleCaptured();
                            if (!disposed && onEnd != null) onEnd.run();
                        }).start();
            });
            return;
        }

        // No picture of the chat. Nothing slides: a slide without the chat looks like the results moving over it.
        // The results are in place and fade up briefly instead.
        removeTransientLayers(root);
        header.setAlpha(0.6f);
        panel.setAlpha(0.6f);
        root.postOnAnimation(() -> {
            if (disposed || !root.isAttachedToWindow()) return;
            header.animate().alpha(1f).setDuration(FALLBACK_FADE_MS).setInterpolator(SLIDE_OUT).start();
            panel.animate().alpha(1f).setDuration(FALLBACK_FADE_MS).setInterpolator(SLIDE_OUT)
                    .withEndAction(() -> { if (!disposed && onEnd != null) onEnd.run(); }).start();
        });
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
        for (View view : incoming) {
            view.animate().cancel();
            view.setTranslationX(0f);
        }
        incoming.clear();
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
