package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ChatSearchUi.attribute;
import static app.tweakbox.extension.reddit.ChatSearchUi.color;
import static app.tweakbox.extension.reddit.ChatSearchUi.dp;
import static app.tweakbox.extension.reddit.ChatSearchUi.icon;
import static app.tweakbox.extension.reddit.ChatSearchUi.string;
import static app.tweakbox.extension.reddit.ChatSearchUi.text;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Round buttons under the name for what people open a chat's details for. */
final class ChatDetailsActions extends LinearLayout implements ChatDetails.Block {
    private final Action search, mute, media;
    private ChatDetails.Target target;
    private Boolean notifications;

    ChatDetailsActions(Context context) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER);
        setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 4));
        setVisibility(GONE);
        search = add("icon_search_24", "details_search", () -> open(null));
        mute = add("icon_notifications_24", "details_mute", this::toggle);
        media = add("icon_image", "tab_media", () -> open("MEDIA"));
    }

    private Action add(String icon, String label, Runnable click) {
        Action action = new Action(getContext(), click);
        action.show(icon, label);
        LayoutParams params = new LayoutParams(dp(getContext(), 84), -2);
        addView(action, params);
        return action;
    }

    private void open(String section) {
        if (target != null) target.leave(ChatErrand.search(target.room, section));
    }

    private void toggle() {
        if (target == null || notifications == null) return;
        target.mute(notifications);
    }

    @Override public void bind(ChatDetails.Target next, Boolean enabled) {
        target = next;
        notifications = enabled;
        setVisibility(next == null ? GONE : VISIBLE);
        boolean muted = Boolean.FALSE.equals(enabled);
        mute.show(muted ? "icon_notifications_off" : "icon_notifications_24", muted ? "details_unmute" : "details_mute");
        mute.setEnabled(enabled != null);
        mute.setAlpha(enabled == null ? 0.38f : 1f);
    }

    private static final class Action extends LinearLayout {
        private final ImageView image;
        private final TextView label;

        Action(Context context, Runnable click) {
            super(context);
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER_HORIZONTAL);
            setOnClickListener(v -> click.run());
            image = new ImageView(context);
            image.setScaleType(ImageView.ScaleType.CENTER);
            image.setImageTintList(ColorStateList.valueOf(color(context, "rdt_body_text_color")));
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(color(context, "rdt_field_color"));
            image.setBackground(circle);
            image.setClipToOutline(true);
            image.setForeground(context.getDrawable(attribute(context, android.R.attr.selectableItemBackground)));
            image.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            image.setDuplicateParentStateEnabled(true);
            addView(image, new LayoutParams(dp(context, 48), dp(context, 48)));
            label = text(context, "Meta");
            label.setTextColor(color(context, "rdt_meta_text_color"));
            label.setGravity(Gravity.CENTER);
            label.setSingleLine(true);
            label.setPadding(0, dp(context, 6), 0, dp(context, 4));
            addView(label, new LayoutParams(-1, -2));
        }

        void show(String iconName, String text) {
            image.setImageResource(icon(getContext(), iconName));
            label.setText(string(getContext(), text));
            setContentDescription(label.getText());
        }
    }
}
