package app.tweakbox.extension.reddit;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Build;
import android.view.View;
import android.view.WindowInsets;

/** Short-lived post and comment placeholders. No image requests or per-row views. */
final class SignedOutPostSkeleton extends View {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private final int tone;
    private final int highlight;
    private final ValueAnimator pulse = ValueAnimator.ofFloat(0f, 1f);
    private float top;

    SignedOutPostSkeleton(Context context) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        setBackgroundColor(themed("rdt_ds_color_canvas", dark ? Color.BLACK : Color.WHITE) | 0xff000000);
        tone = themed("rdt_ds_color_tone5", dark ? 0xff25282a : 0xffe9ecee);
        highlight = themed("rdt_ds_color_tone4", dark ? 0xff383d40 : 0xffd6dbde);
        fill.setColor(tone);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        pulse.setDuration(700);
        pulse.setRepeatMode(ValueAnimator.REVERSE);
        pulse.setRepeatCount(ValueAnimator.INFINITE);
        pulse.addUpdateListener(a -> {
            float t = a.getAnimatedFraction() * 0.45f;
            fill.setColor(Color.rgb(mix(16, t), mix(8, t), mix(0, t)));
            invalidate();
        });
    }

    private int themed(String name, int fallback) {
        try {
            return ChatSearchUi.color(getContext(), name);
        } catch (RuntimeException missingTheme) {
            return fallback;
        }
    }

    private int mix(int shift, float fraction) {
        int a = (tone >> shift) & 255;
        return a + Math.round((((highlight >> shift) & 255) - a) * fraction);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (ValueAnimator.areAnimatorsEnabled()) pulse.start();
    }

    @Override protected void onDetachedFromWindow() {
        pulse.cancel();
        super.onDetachedFromWindow();
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        WindowInsets insets = getRootWindowInsets();
        int[] origin = new int[2];
        getLocationInWindow(origin);
        int inset = insets == null ? 0 : Build.VERSION.SDK_INT >= 30
                ? insets.getInsets(WindowInsets.Type.statusBars()).top : insets.getSystemWindowInsetTop();
        top = Math.max(0, inset - origin[1]) / density;
    }

    @Override protected void onDraw(Canvas canvas) {
        float width = getWidth() / density;
        float height = getHeight() / density;
        float span = Math.min(width - 32, 640);
        if (span < 96) return;
        int save = canvas.save();
        canvas.scale(density, density);
        if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) {
            canvas.translate(width, 0);
            canvas.scale(-1, 1);
        }
        canvas.translate((width - span) / 2, top + 16);
        canvas.drawCircle(16, 16, 16, fill);
        bar(canvas, 44, 3, span * .38f, 11);
        bar(canvas, 44, 21, span * .24f, 8);
        bar(canvas, 0, 52, span * .95f, 17);
        bar(canvas, 0, 78, span * .62f, 17);
        bar(canvas, 0, 120, span, 11);
        bar(canvas, 0, 140, span * .85f, 11);
        bar(canvas, 0, 160, span * .48f, 11);
        bar(canvas, 0, 194, span * .28f, 28);
        bar(canvas, span * .31f, 194, span * .21f, 28);
        bar(canvas, span - 28, 194, 28, 28);
        canvas.drawRect(0, 241, span, 242, fill);
        int row = 0;
        for (float y = 262; y < height; y += 112) {
            canvas.drawCircle(12, y + 12, 12, fill);
            bar(canvas, 34, y + 7, span * .32f, 10);
            bar(canvas, 0, y + 38, span * .96f, 11);
            bar(canvas, 0, y + 58, span * (row++ % 2 == 0 ? .57f : .78f), 11);
        }
        canvas.restoreToCount(save);
    }

    private void bar(Canvas canvas, float x, float y, float width, float height) {
        canvas.drawRoundRect(x, y, x + width, y + height, height / 2, height / 2, fill);
    }
}
