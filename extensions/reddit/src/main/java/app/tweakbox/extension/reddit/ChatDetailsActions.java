package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ChatSearchUi.attribute;
import static app.tweakbox.extension.reddit.ChatSearchUi.color;
import static app.tweakbox.extension.reddit.ChatSearchUi.dp;
import static app.tweakbox.extension.reddit.ChatSearchUi.icon;
import static app.tweakbox.extension.reddit.ChatSearchUi.string;
import static app.tweakbox.extension.reddit.ChatSearchUi.text;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The buttons people open a chat's details for, spread evenly in one row (contract I02, I07, I08, I10). They sit on a
 * neutral surface made from the theme's own text colour, so they suit every theme.
 */
final class ChatDetailsActions extends LinearLayout {
    private final Action search, mute, third;
    private ChatDetails.Target target;
    /** Shown at once on a tap, until Reddit's own state agrees. */
    private Boolean pending;

    ChatDetailsActions(Context context) {
        super(context);
        setOrientation(HORIZONTAL);
        setPadding(dp(context, 12), dp(context, 16), dp(context, 12), dp(context, 8));
        search = add(() -> target.leave(ChatErrand.search(target.room, null)));
        search.show("icon_search", "details_search");
        mute = add(this::toggle);
        third = add(() -> {
            if (target.group) target.invite();
            else target.profile();
        });
    }

    private Action add(Runnable click) {
        Action action = new Action(getContext(), () -> { if (target != null) click.run(); });
        addView(action, new LayoutParams(0, -2, 1f));
        return action;
    }

    private void toggle() {
        Boolean muted = muted();
        if (muted == null) return;
        pending = !muted;
        target.mute(pending);
        showMute();
        // Reddit's switch is the truth. If it never agrees, the button goes back to it.
        removeCallbacks(settle);
        postDelayed(settle, SETTLE_MS);
    }

    private static final long SETTLE_MS = 3000;
    private final Runnable settle = () -> {
        pending = null;
        if (target != null) showMute();
    };

    private Boolean muted() { return pending != null ? pending : target.state.muted; }

    void bind(ChatDetails.Target next) {
        target = next;
        if (pending != null && pending.equals(next.state.muted)) pending = null;
        showMute();
        search.setVisibility(ExtraFeatures.search() ? VISIBLE : GONE);
        if (next.group) {
            third.show("icon_add_user", "details_invite");
            third.setVisibility(next.state.canInvite ? VISIBLE : GONE);
        } else {
            third.show("icon_user", "details_profile");
            third.setVisibility(VISIBLE);
        }
    }

    private void showMute() {
        Boolean muted = muted();
        boolean off = Boolean.TRUE.equals(muted);
        mute.show(off ? "icon_notifications_off" : "icon_notifications", off ? "details_unmute" : "details_mute");
        mute.setEnabled(muted != null);
        mute.setAlpha(muted == null ? 0.38f : 1f);
    }

    private static final class Action extends LinearLayout {
        private final ImageView image;
        private final TextView label;

        Action(Context context, Runnable click) {
            super(context);
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER_HORIZONTAL);
            setMinimumHeight(dp(context, 72));
            setOnClickListener(v -> click.run());
            setBackgroundResource(attribute(context, android.R.attr.selectableItemBackgroundBorderless));
            int ink = color(context, "rdt_ds_color_tone1");
            image = new ImageView(context);
            image.setScaleType(ImageView.ScaleType.CENTER);
            image.setImageTintList(ColorStateList.valueOf(ink));
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            // The theme's text colour, faint: grey on white, lighter grey on black, never tinted.
            circle.setColor(Color.argb(0x17, Color.red(ink), Color.green(ink), Color.blue(ink)));
            image.setBackground(circle);
            image.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(image, new LayoutParams(dp(context, 52), dp(context, 52)));
            label = text(context, "Body.Small");
            label.setTextColor(ink);
            label.setTypeface(label.getTypeface(), Typeface.BOLD);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(1);
            label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            LayoutParams params = new LayoutParams(-1, -2);
            params.topMargin = dp(context, 6);
            addView(label, params);
        }

        void show(String iconName, String text) {
            Context context = getContext();
            image.setImageResource(icon(context, iconName));
            label.setText(string(context, text));
            setContentDescription(label.getText());
        }

        @Override public void setEnabled(boolean enabled) {
            super.setEnabled(enabled);
            setImportantForAccessibility(enabled ? View.IMPORTANT_FOR_ACCESSIBILITY_YES
                    : View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }
    }
}
