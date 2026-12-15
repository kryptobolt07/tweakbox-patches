package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ChatSearchUi.attribute;
import static app.tweakbox.extension.reddit.ChatSearchUi.color;
import static app.tweakbox.extension.reddit.ChatSearchUi.dp;
import static app.tweakbox.extension.reddit.ChatSearchUi.icon;
import static app.tweakbox.extension.reddit.ChatSearchUi.string;
import static app.tweakbox.extension.reddit.ChatSearchUi.text;

import android.content.Context;
import android.content.res.ColorStateList;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/** Reddit's own options for the chat, each shown only when Reddit would show it (contract I08). */
final class ChatDetailsOptions extends LinearLayout {
    private final Row pin, persistent, notifications, leave;
    private final Switch toggle;
    private ChatDetails.Target target;

    ChatDetailsOptions(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setPadding(0, dp(context, 8), 0, dp(context, 8));
        pin = add(() -> target.pin(target.state.canPin));
        toggle = new Switch(context);
        toggle.setClickable(false);
        toggle.setFocusable(false);
        persistent = add(() -> {
            ChatDetailsState.Persistent now = target.state.persistent;
            if (now == ChatDetailsState.Persistent.ON || now == ChatDetailsState.Persistent.OFF) {
                boolean on = now == ChatDetailsState.Persistent.OFF;
                toggle.setChecked(on);
                target.persistent(on);
            }
        });
        persistent.addView(toggle, new LayoutParams(-2, -2));
        notifications = add(() -> target.notificationSettings());
        notifications.show("icon_settings", "details_notifications", null);
        leave = add(() -> target.leave());
        leave.tint(color(context, "rdt_ds_color_danger"));
    }

    private Row add(Runnable click) {
        Row row = new Row(getContext(), () -> { if (target != null) click.run(); });
        addView(row, new LayoutParams(-1, -2));
        return row;
    }

    void bind(ChatDetails.Target next) {
        target = next;
        ChatDetailsState state = next.state;
        pin.setVisibility(state.canPin || state.canUnpin ? VISIBLE : GONE);
        if (state.canPin) pin.show("icon_pin", "details_pin", null);
        else pin.show("icon_unpin", "details_unpin", null);

        ChatDetailsState.Persistent mode = state.persistent;
        persistent.setVisibility(mode == ChatDetailsState.Persistent.HIDDEN ? GONE : VISIBLE);
        boolean editable = mode == ChatDetailsState.Persistent.ON || mode == ChatDetailsState.Persistent.OFF;
        persistent.show("icon_lock", "details_persistent",
                editable || mode == ChatDetailsState.Persistent.LOADING ? "details_persistent_summary"
                        : "details_persistent_other");
        toggle.setChecked(mode == ChatDetailsState.Persistent.ON || mode == ChatDetailsState.Persistent.ON_LOCKED);
        toggle.setEnabled(editable);
        persistent.setEnabled(editable);
        persistent.setAlpha(editable || mode == ChatDetailsState.Persistent.LOADING ? 1f : 0.6f);

        leave.show(next.group ? "icon_logout" : "icon_hide", next.group ? "details_leave" : "details_hide", null);
    }

    private static final class Row extends LinearLayout {
        private final ImageView image;
        private final TextView title, summary;

        Row(Context context, Runnable click) {
            super(context);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(dp(context, 56));
            setPaddingRelative(dp(context, 16), dp(context, 8), dp(context, 16), dp(context, 8));
            setBackgroundResource(attribute(context, android.R.attr.selectableItemBackground));
            setOnClickListener(v -> click.run());
            image = new ImageView(context);
            image.setImageTintList(ColorStateList.valueOf(color(context, "rdt_ds_color_tone1")));
            LayoutParams iconParams = new LayoutParams(dp(context, 24), dp(context, 24));
            iconParams.setMarginEnd(dp(context, 16));
            addView(image, iconParams);
            LinearLayout column = new LinearLayout(context);
            column.setOrientation(VERTICAL);
            title = text(context, "Body");
            title.setTextColor(color(context, "rdt_ds_color_tone1"));
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            column.addView(title);
            summary = text(context, "Body.Small");
            summary.setTextColor(color(context, "rdt_ds_color_tone2"));
            column.addView(summary);
            addView(column, new LayoutParams(0, -2, 1f));
        }

        void show(String iconName, String text, String detail) {
            Context context = getContext();
            image.setImageResource(icon(context, iconName));
            title.setText(string(context, text));
            summary.setVisibility(detail == null ? View.GONE : View.VISIBLE);
            if (detail != null) summary.setText(string(context, detail));
        }

        void tint(int color) {
            image.setImageTintList(ColorStateList.valueOf(color));
            title.setTextColor(color);
        }
    }
}
