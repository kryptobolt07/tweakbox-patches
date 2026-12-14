package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ChatSearchUi.accent;
import static app.tweakbox.extension.reddit.ChatSearchUi.dp;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;

/** A thin line that moves while a search is still looking. Takes no layout space of its own. */
final class ChatProgressLine extends View {
    private static final float SEGMENT = 0.35f;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ValueAnimator motion = ValueAnimator.ofFloat(0f, 1f);
    private boolean active;

    ChatProgressLine(Context context) {
        super(context);
        paint.setColor(accent(context));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setVisibility(INVISIBLE);
        motion.setDuration(1400);
        motion.setRepeatCount(ValueAnimator.INFINITE);
        motion.setInterpolator(new AccelerateDecelerateInterpolator());
        motion.addUpdateListener(unused -> invalidate());
    }

    void setActive(boolean next) {
        if (active == next) return;
        active = next;
        setVisibility(next ? VISIBLE : INVISIBLE);
        update();
    }

    private void update() {
        boolean run = active && isAttachedToWindow() && getWindowVisibility() == VISIBLE
                && ValueAnimator.areAnimatorsEnabled();
        if (run && !motion.isStarted()) motion.start();
        else if (!run && motion.isStarted()) motion.cancel();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        update();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        update();
    }

    @Override protected void onDetachedFromWindow() {
        motion.cancel();
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas canvas) {
        float width = getWidth();
        // With animations turned off in Android, a full still line carries the same meaning.
        float from = motion.isStarted() ? (motion.getAnimatedFraction() * (1 + SEGMENT) - SEGMENT) * width : 0;
        float to = motion.isStarted() ? from + SEGMENT * width : width;
        if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) {
            float left = width - to;
            to = width - from;
            from = left;
        }
        float half = getHeight() / 2f;
        canvas.drawRoundRect(Math.max(0, from), 0, Math.min(width, to), getHeight(), half, half, paint);
    }

    static int height(Context context) { return Math.max(2, dp(context, 2)); }
}
