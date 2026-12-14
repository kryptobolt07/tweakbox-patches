package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ChatSearchUi.color;
import static app.tweakbox.extension.reddit.ChatSearchUi.dp;
import static app.tweakbox.extension.reddit.ChatSearchUi.icon;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.ImageView;

/**
 * Single-slot chat avatar view matching Reddit's native chat avatar presentation:
 * - Peeking Snoovatar ({@code /snoovatar/} without {@code -headshot}): bottom-aligned
 *   {@code rdt_ds_color_tone5} circle with {@code TopCrop} framing and {@code FullyRoundedBottom}
 *   clipping so hats/ears peek above the circle while legs clip cleanly at the bottom arc.
 * - Circular avatar (profile icon or {@code avatar_default_N.png}): crisp bottom-aligned circle
 *   matching the peeking circle diameter so every row's circles align vertically.
 * - Missing/group fallback: clean circular backing with a centered muted vector icon.
 */
final class ChatAvatarView extends ImageView {
    static final int ROW_WIDTH_DP = 44;
    static final int ROW_HEIGHT_DP = 58;

    enum Mode { CIRCLE, PEEKING_SNOOVATAR, PLACEHOLDER }

    private final Paint circlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clipPath = new Path();
    private final RectF circleRect = new RectF();
    private final RectF imageFrame = new RectF();
    private final Matrix drawMatrix = new Matrix();
    private final int circleSizePx;
    private final int placeholderIconPx;
    private final int metaColor;
    private Mode mode = Mode.CIRCLE;
    private Drawable placeholderDrawable;

    ChatAvatarView(Context context) {
        super(context);
        this.circleSizePx = dp(context, 40);
        this.placeholderIconPx = dp(context, 20);
        this.metaColor = color(context, "rdt_meta_text_color");
        this.circlePaint.setColor(color(context, "rdt_ds_color_tone5"));
        this.circlePaint.setStyle(Paint.Style.FILL);
        setBackground(null);
        setClipToOutline(false);
        setScaleType(ScaleType.FIT_CENTER);
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        setClickable(false);
    }

    void setPeekingSnoovatarMode() {
        mode = Mode.PEEKING_SNOOVATAR;
        placeholderDrawable = null;
        // Glide's FIT_CENTER downscales tall artwork before our top crop.
        setScaleType(ScaleType.CENTER);
        rebuildGeometry(getWidth(), getHeight());
        invalidate();
    }

    void setCircleMode() {
        mode = Mode.CIRCLE;
        placeholderDrawable = null;
        // Keep FIT_CENTER so Glide never pre-crops square icons to the non-square peeking slot.
        setScaleType(ScaleType.FIT_CENTER);
        rebuildGeometry(getWidth(), getHeight());
        invalidate();
    }

    void setPlaceholderMode(boolean group) {
        mode = Mode.PLACEHOLDER;
        setImageDrawable(null);
        Drawable d = getContext().getDrawable(icon(getContext(), group ? "icon_chat_group" : "icon_user_fill"));
        if (d != null) {
            d = d.mutate();
            d.setTint(metaColor);
        }
        placeholderDrawable = d;
        rebuildGeometry(getWidth(), getHeight());
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        rebuildGeometry(w, h);
    }

    private void rebuildGeometry(int w, int h) {
        clipPath.reset();
        if (w <= 0 || h <= 0) return;

        float cx = w * 0.5f;
        if (mode == Mode.PEEKING_SNOOVATAR) {
            // Preserve the portrait frame even inside a square filter pill.
            float width = Math.min(w, h * (float) ROW_WIDTH_DP / ROW_HEIGHT_DP);
            float radius = width * 0.5f;
            imageFrame.set(cx - radius, 0f, cx + radius, h);
            float backing = width * 36f / ROW_WIDTH_DP;
            circleRect.set(cx - backing / 2f, h - backing, cx + backing / 2f, h);
            clipPath.moveTo(imageFrame.left, 0f);
            clipPath.lineTo(imageFrame.right, 0f);
            clipPath.arcTo(imageFrame.left, h - width, imageFrame.right, h, 0f, 180f, false);
            clipPath.close();
        } else {
            float radius = Math.min(circleSizePx, Math.min(w, h)) * 0.5f;
            // Rows sit slightly low to line up with peeking avatars. A small chip is simply centred.
            float cy = Math.min(h - radius, h * 0.5f + (h > circleSizePx ? dp(getContext(), 3) : 0));
            circleRect.set(cx - radius, cy - radius, cx + radius, cy + radius);
            clipPath.addOval(circleRect, Path.Direction.CW);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (circleRect.isEmpty()) rebuildGeometry(w, h);

        // Always paint the soft native tone5 circle backdrop behind peeking Snoovatars and loading circles.
        canvas.drawOval(circleRect, circlePaint);

        if (mode == Mode.PLACEHOLDER) {
            if (placeholderDrawable != null) {
                int half = Math.round(Math.min(placeholderIconPx, circleRect.width() * 0.6f) / 2);
                int cx = Math.round(circleRect.centerX());
                int cy = Math.round(circleRect.centerY());
                placeholderDrawable.setBounds(cx - half, cy - half, cx + half, cy + half);
                placeholderDrawable.draw(canvas);
            }
            return;
        }

        Drawable drawable = getDrawable();
        if (drawable == null) return;
        int dw = drawable.getIntrinsicWidth();
        int dh = drawable.getIntrinsicHeight();
        if (dw <= 0 || dh <= 0) {
            int save = canvas.save();
            canvas.clipPath(clipPath);
            drawable.setBounds(
                    Math.round(circleRect.left), Math.round(circleRect.top),
                    Math.round(circleRect.right), Math.round(circleRect.bottom));
            drawable.draw(canvas);
            canvas.restoreToCount(save);
            return;
        }

        int save = canvas.save();
        canvas.clipPath(clipPath);
        drawMatrix.reset();

        if (mode == Mode.PEEKING_SNOOVATAR) {
            float scale = Math.max(imageFrame.width() / dw, imageFrame.height() / dh);
            float dx = (w - dw * scale) * 0.5f;
            drawMatrix.setScale(scale, scale);
            drawMatrix.postTranslate(dx, 0f);
        } else {
            // Center-crop cleanly inside the 40dp circle.
            float cw = circleRect.width();
            float ch = circleRect.height();
            float scale = Math.max(cw / dw, ch / dh);
            float dx = circleRect.left + (cw - dw * scale) * 0.5f;
            float dy = circleRect.top + (ch - dh * scale) * 0.5f;
            drawMatrix.setScale(scale, scale);
            drawMatrix.postTranslate(dx, dy);
        }

        canvas.concat(drawMatrix);
        drawable.setBounds(0, 0, dw, dh);
        drawable.draw(canvas);
        canvas.restoreToCount(save);
    }
}
