package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ChatSearchUi.accent;
import static app.tweakbox.extension.reddit.ChatSearchUi.dp;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ProgressBar;

/** The end of the search field: the clear button while there is text, inside a turning ring while search works. */
final class ChatClearButton extends FrameLayout {
    /** A quick answer needs no ring. */
    private static final long DELAY_MS = 180;
    private final View clear;
    private final ProgressBar ring;
    private final Runnable show = () -> turn(true);
    private boolean text, busy;

    ChatClearButton(Context context, View clear) {
        super(context);
        this.clear = clear;
        ring = new ProgressBar(context);
        ring.setIndeterminateTintList(ColorStateList.valueOf(accent(context)));
        ring.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        ring.setVisibility(GONE);
        addView(ring, new LayoutParams(dp(context, 32), dp(context, 32), Gravity.CENTER));
        addView(clear, new LayoutParams(-1, -1));
        setText(false);
    }

    void setText(boolean present) {
        text = present;
        clear.setVisibility(present ? VISIBLE : GONE);
        float scale = present ? 1f : 0.6f;
        ring.setScaleX(scale);
        ring.setScaleY(scale);
        update();
    }

    void setBusy(boolean next) {
        if (busy == next) return;
        busy = next;
        removeCallbacks(show);
        if (next) postDelayed(show, DELAY_MS);
        else turn(false);
    }

    private void turn(boolean on) {
        ring.setVisibility(on ? VISIBLE : GONE);
        update();
    }

    private void update() { setVisibility(text || ring.getVisibility() == VISIBLE ? VISIBLE : GONE); }
}
