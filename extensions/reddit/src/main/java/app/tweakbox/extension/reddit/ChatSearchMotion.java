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
import android.os.HandlerThread;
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
 * WhatsApp-style settle into the loaded chat, and a PixelCopy slide-off back to global results.
 * Uses Choreographer-paced RenderNode transforms without nested offscreen layers, staying smooth across
 * 60/90/120/144 Hz and LTPO panels.
 */
final class ChatSearchMotion {
    // The speed of every search transition is set here (interaction contract I04, I05, I08, I09). Exits are faster
    // than enters, and nothing that blocks the user may take longer than 300 ms. The push into a chat may settle for
    // longer because the chat can be used from its first frame.
    private static final int GLOBAL_OPEN_MS = 160;
    private static final int GLOBAL_CLOSE_MS = 120;
    private static final int ROOM_OPEN_MS = 180;
    private static final int ROOM_CLOSE_MS = 140;
    private static final int BAR_IN_MS = 160;
    private static final int BAR_OUT_MS = 110;
    /*
     * Moving into and out of a chat copies WhatsApp, measured frame by frame at 60 Hz (contract I04, I05). Into a chat:
     * it fades in quickly while it settles from a quarter of the width on a long, decelerating curve. Out of a chat: it
     * slides about a third of the width, fading out in the second half. The results stay still both ways.
     */
    private static final int PUSH_MS = 360;
    private static final int PUSH_FADE_MS = 80;
    private static final float PUSH_FROM = 0.24f;
    private static final int POP_MS = 210;
    private static final float POP_TO = 0.38f;
    /** Share of the way back before the chat starts to fade. */
    private static final float POP_FADE_FROM = 0.45f;
    /**
     * Longest wait for the picture of the chat on the way back, counted from the first held frame. The chat stays on
     * screen while it waits, so a longer wait only delays the slide. Giving up shows the results at once.
     */
    private static final long CAPTURE_HOLD_MS = 120L;

    /** Smooth ease-out curve that starts cleanly and settles without sub-pixel chatter on 90/120 Hz panels. */
    private static final Interpolator SLIDE_OUT = new PathInterpolator(0.22f, 1f, 0.36f, 1f);
    private static final Interpolator EMPHASIZED = new PathInterpolator(0.2f, 0f, 0f, 1f);
    private static final Interpolator ACCELERATE = new PathInterpolator(0.3f, 0f, 0.8f, 0.15f);
    /** Most of the distance early, then a long soft landing. */
    private static final Interpolator SETTLE = new PathInterpolator(0.05f, 0.7f, 0.1f, 1f);
    /** Starts gently, like a finger, then keeps a steady speed. */
    private static final Interpolator LEAVE = new PathInterpolator(0.4f, 0f, 1f, 1f);

    /**
     * Pictures of the chat arrive on their own thread. A callback on the main thread would queue behind the very frame
     * that waits for it, so on a busy main thread the wait would always run out.
     */
    private static Handler captureThread;

    private static synchronized Handler captureThread() {
        if (captureThread == null) {
            HandlerThread thread = new HandlerThread("tweakbox-chat-capture");
            thread.start();
            captureThread = new Handler(thread.getLooper());
        }
        return captureThread;
    }

    /** One picture request. The callback thread fills it; the main thread takes it once. */
    private static final class Capture {
        Bitmap bitmap;
        int result = -1;
        boolean done, taken;
    }

    private final Activity activity;
    private final Handler ui;
    private Animator reveal;
    private ViewGroup pushLayer;
    private ValueAnimator pageAnimator;
    private final boolean redditSlide;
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
        redditSlide = ExtraFeatures.enabled(activity, ExtraFeatures.REDDIT_SLIDE);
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
     * Bring Reddit's own chat in over the results, which stay still. The chat is already loaded and drawn below them.
     * It is raised above the results only now, so nothing in it changes while it moves. It fades in quickly and settles
     * from a quarter of the width, and it can be used from its first frame.
     */
    void slideInChat(ViewGroup content, ViewGroup root, View header, View panel, int background, Runnable onEnd) {
        cancel(root, header, panel, null);
        removeTransientLayers(root);
        if (disposed || !enabled() || !root.isAttachedToWindow()) {
            if (onEnd != null) onEnd.run();
            return;
        }
        int dir = direction(root);
        float from = dir * widthOf(root) * (redditSlide ? 1f : PUSH_FROM);

        // Reddit's page may be transparent in places. This keeps the results from showing through it.
        FrameLayout backing = new FrameLayout(activity);
        backing.setClipChildren(false);
        View page = new View(activity);
        page.setBackgroundColor(background);
        backing.addView(page, new FrameLayout.LayoutParams(-1, -1));
        if (!redditSlide) addLeadingEdgeShadow(backing, dir);
        backing.setTranslationX(from);
        backing.setAlpha(redditSlide ? 1f : 0f);
        pushLayer = backing;
        root.setClipChildren(false);
        root.addView(backing, new FrameLayout.LayoutParams(-1, -1));

        for (int i = 0; i < content.getChildCount(); i++) {
            View view = content.getChildAt(i);
            if (view == root || view.getVisibility() != View.VISIBLE || view.getTranslationX() != 0f
                    || view.getAlpha() != 1f) {
                continue;
            }
            view.setTranslationX(from);
            view.setAlpha(redditSlide ? 1f : 0f);
            incoming.add(view);
        }
        root.setTranslationZ(-1f);

        // Frame 0 lays the new layers out. The motion starts on the next one.
        root.postOnAnimation(() -> {
            if (disposed || pushLayer == null) return;
            if (redditSlide) {
                slidePages(root, pushLayer, dir, true, onEnd);
                return;
            }
            for (View view : incoming) settle(view);
            settle(pushLayer);
            pushLayer.animate().withEndAction(() -> { if (!disposed && onEnd != null) onEnd.run(); }).start();
        });
    }

    // Both pages share one clock and one rounded edge. Only the overlay contents move beneath the chat.
    private void slidePages(ViewGroup root, View layer, int dir, boolean opening, Runnable onEnd) {
        final int width = widthOf(root);
        final int duration = ChatRoomSlide.duration(width);
        ValueAnimator animator = ValueAnimator.ofFloat(0, duration);
        pageAnimator = animator;
        animator.setDuration(duration);
        animator.setInterpolator(null);
        animator.addUpdateListener(frame -> {
            int distance = Math.round(width * ChatRoomSlide.remaining((float) frame.getAnimatedValue()));
            int offset = dir * (opening ? distance : width - distance);
            layer.setTranslationX(offset);
            for (View view : incoming) view.setTranslationX(offset);
            moveResults(root, layer, offset - dir * width);
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                pageAnimator = null;
                moveResults(root, layer, 0);
                removeTransientLayers(root);
                recycleCaptured();
                if (!disposed && onEnd != null) onEnd.run();
            }
        });
        animator.start();
    }

    private static void moveResults(ViewGroup root, View layer, int x) {
        for (int i = 0; i < root.getChildCount(); i++) {
            View child = root.getChildAt(i);
            if (child != layer) child.setTranslationX(x);
        }
    }

    /** Fade in and move home as two motions with their own lengths. Each start only claims its own property. */
    private static void settle(View view) {
        view.animate().alpha(1f).setDuration(PUSH_FADE_MS).setInterpolator(null).start();
        view.animate().translationX(0f).setDuration(PUSH_MS).setInterpolator(SETTLE).start();
    }

    /**
     * Mount the picture layer before layout, then hold drawing (the chat stays on screen) until the picture of the
     * chat arrives, for at most {@link #CAPTURE_HOLD_MS} after the first held frame. Frame 0 shows the picture exactly
     * where the chat was, over the restored results. From the next frame it slides off and fades.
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

        // Pre-attach the layer before layout so onPreDraw never triggers a second full layout pass.
        removeTransientLayers(root);
        popLayer = new FrameLayout(activity);
        popLayer.setClipChildren(false);
        popLayer.setVisibility(View.GONE);
        popImage = new ImageView(activity);
        popImage.setScaleType(ImageView.ScaleType.FIT_XY);
        popLayer.addView(popImage, new FrameLayout.LayoutParams(-1, -1));
        if (!redditSlide) addLeadingEdgeShadow(popLayer, dir);
        root.setClipChildren(false);
        root.addView(popLayer, new FrameLayout.LayoutParams(-1, -1));

        final Capture capture = new Capture();
        final long requested = SystemClock.uptimeMillis();
        final long[] firstHeld = {0L};

        if (width > 0 && height > 0) {
            int[] win = new int[2];
            content.getLocationInWindow(win);
            Rect bounds = new Rect(win[0], win[1], win[0] + width, win[1] + height);
            Bitmap copy = null;
            try {
                copy = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                final Bitmap target = copy;
                PixelCopy.request(activity.getWindow(), bounds, target, result -> {
                    synchronized (capture) {
                        capture.result = result;
                        capture.done = true;
                        if (capture.taken || result != PixelCopy.SUCCESS) {
                            target.recycle();
                        } else {
                            capture.bitmap = target;
                        }
                    }
                    root.postInvalidateOnAnimation();
                }, captureThread());
            } catch (RuntimeException | OutOfMemoryError failed) {
                if (copy != null) copy.recycle();
                synchronized (capture) { capture.done = true; }
            }
        } else {
            synchronized (capture) { capture.done = true; }
        }

        holdTarget = root;
        holdListener = new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                if (disposed) {
                    clearHold();
                    take(capture);
                    return true;
                }
                long now = SystemClock.uptimeMillis();
                if (firstHeld[0] == 0L) {
                    firstHeld[0] = now;
                    holdTimeout = () -> { if (!disposed) root.invalidate(); };
                    ui.postDelayed(holdTimeout, CAPTURE_HOLD_MS);
                }
                boolean done;
                synchronized (capture) { done = capture.done; }
                if (!done && now - firstHeld[0] < CAPTURE_HOLD_MS) return false;
                clearHold();
                captured = take(capture);
                ChatSearch.logCounts("way back: " + (captured != null ? "picture" : "no picture (" + capture.result + ")")
                        + " after " + (now - requested) + " ms, held " + (now - firstHeld[0]) + " ms");
                if (onPreDrawReady != null) onPreDrawReady.run();
                prepareAndStartPop(root, dir, onEnd);
                return true;
            }
        };
        root.getViewTreeObserver().addOnPreDrawListener(holdListener);
    }

    /** Claims the picture, if any. A picture that arrives later is thrown away by the callback. */
    private static Bitmap take(Capture capture) {
        synchronized (capture) {
            capture.taken = true;
            Bitmap bitmap = capture.bitmap;
            capture.bitmap = null;
            return bitmap;
        }
    }

    private void prepareAndStartPop(ViewGroup root, int dir, Runnable onEnd) {
        if (captured == null || captured.isRecycled() || popLayer == null || popImage == null) {
            // No picture of the chat. A slide without the chat looks like the results moving over it, and a fade
            // leaves a veil, so the results are simply there.
            removeTransientLayers(root);
            recycleCaptured();
            if (!disposed && onEnd != null) ui.post(onEnd);
            return;
        }
        popImage.setImageBitmap(captured);
        popLayer.setVisibility(View.VISIBLE);
        final float travel = dir * widthOf(root) * POP_TO;
        final View layer = popLayer;
        if (redditSlide) moveResults(root, layer, -dir * widthOf(root));

        // Frame 0 uploads the picture while it sits exactly where the chat was. The motion starts on the next frame.
        root.postOnAnimation(() -> {
            if (disposed || popLayer != layer || !root.isAttachedToWindow()) {
                removeTransientLayers(root);
                recycleCaptured();
                return;
            }
            if (redditSlide) {
                slidePages(root, layer, dir, false, onEnd);
                return;
            }
            layer.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            pageAnimator = ValueAnimator.ofFloat(0f, 1f);
            pageAnimator.setDuration(POP_MS);
            pageAnimator.setInterpolator(null);
            pageAnimator.addUpdateListener(animation -> {
                float t = animation.getAnimatedFraction();
                layer.setTranslationX(travel * LEAVE.getInterpolation(t));
                layer.setAlpha(t <= POP_FADE_FROM ? 1f : 1f - (t - POP_FADE_FROM) / (1f - POP_FADE_FROM));
            });
            pageAnimator.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator animation) {
                    pageAnimator = null;
                    removeTransientLayers(root);
                    recycleCaptured();
                    if (!disposed && onEnd != null) onEnd.run();
                }
            });
            pageAnimator.start();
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
        if (pageAnimator != null) {
            pageAnimator.removeAllListeners();
            pageAnimator.cancel();
            pageAnimator = null;
        }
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
            view.setAlpha(1f);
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
    }

    private void recycleCaptured() {
        if (captured != null) {
            if (!captured.isRecycled()) captured.recycle();
            captured = null;
        }
    }
}
