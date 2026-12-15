package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ChatSearchUi.color;
import static app.tweakbox.extension.reddit.ChatSearchUi.dp;
import static app.tweakbox.extension.reddit.ChatSearchUi.icon;
import static app.tweakbox.extension.reddit.ChatSearchUi.string;
import static app.tweakbox.extension.reddit.ChatSearchUi.text;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.format.DateFormat;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.NumberFormat;
import java.util.Date;

/** Portrait, name and one line about the person or the group. */
final class ChatDetailsHeader extends LinearLayout {
    private final ChatAvatarView avatar;
    private final TextView name, about, blocked;
    private String boundAvatar;

    ChatDetailsHeader(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        setPadding(dp(context, 16), dp(context, 20), dp(context, 16), dp(context, 4));
        avatar = ChatPeople.createAvatarView(context);
        addView(avatar, new LayoutParams(dp(context, 88), dp(context, 96)));

        name = text(context, "Body.H3");
        name.setTextColor(color(context, "rdt_ds_color_tone1"));
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        name.setTypeface(name.getTypeface(), Typeface.BOLD);
        name.setGravity(Gravity.CENTER);
        name.setCompoundDrawablePadding(dp(context, 6));
        LayoutParams nameParams = new LayoutParams(-2, -2);
        nameParams.topMargin = dp(context, 10);
        addView(name, nameParams);

        about = text(context, "Body.Small");
        about.setTextColor(color(context, "rdt_ds_color_tone2"));
        about.setGravity(Gravity.CENTER);
        LayoutParams aboutParams = new LayoutParams(-2, -2);
        aboutParams.topMargin = dp(context, 2);
        addView(about, aboutParams);

        blocked = text(context, "Body.Small");
        blocked.setText(string(context, "details_blocked"));
        blocked.setTextColor(color(context, "rdt_ds_color_danger"));
        blocked.setTypeface(blocked.getTypeface(), Typeface.BOLD);
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(dp(context, 12));
        pill.setStroke(Math.max(1, dp(context, 1)), color(context, "rdt_ds_color_danger"));
        blocked.setBackground(pill);
        blocked.setPadding(dp(context, 10), dp(context, 2), dp(context, 10), dp(context, 2));
        LayoutParams blockedParams = new LayoutParams(-2, -2);
        blockedParams.topMargin = dp(context, 8);
        addView(blocked, blockedParams);
    }

    void bind(ChatDetails.Target target) {
        Context context = getContext();
        ChatDetailsState state = target.state;
        String url = target.group ? "" : !state.snoovatar.isEmpty() ? state.snoovatar : state.avatar;
        if (!url.equals(boundAvatar)) {
            boundAvatar = url;
            ChatPeople.bindAvatar(avatar, target.session, url, target.group);
        }
        if (target.group) {
            name.setText(state.label);
            about.setText(state.joined > 0 ? context.getResources().getQuantityString(
                    ChatSearchUi.resource(context, "plurals", ChatSearchUi.PREFIX + "details_members"),
                    state.joined, state.joined) : "");
            blocked.setVisibility(GONE);
            // The name opens Reddit's rename when the group allows it.
            if (state.canRename) {
                name.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, icon(context, "icon_edit"), 0);
                name.setCompoundDrawableTintList(ColorStateList.valueOf(color(context, "rdt_ds_color_tone2")));
                name.setOnClickListener(v -> target.rename());
                name.setContentDescription(state.label + ", " + context.getString(string(context, "details_rename")));
            } else {
                name.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, 0, 0);
                name.setOnClickListener(null);
                name.setClickable(false);
                name.setContentDescription(null);
            }
        } else {
            name.setText(state.name);
            name.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, 0, 0);
            name.setOnClickListener(null);
            name.setClickable(false);
            about.setText(about(context, state));
            blocked.setVisibility(state.blocked ? VISIBLE : GONE);
        }
        about.setVisibility(about.getText().length() == 0 ? GONE : VISIBLE);
    }

    private static String about(Context context, ChatDetailsState state) {
        StringBuilder line = new StringBuilder();
        if (state.karma > 0) {
            line.append(context.getString(string(context, "details_karma"),
                    NumberFormat.getIntegerInstance().format(state.karma)));
        }
        if (state.cakeday > 0) {
            // Reddit keeps seconds. Milliseconds would already be after the year 2001 in seconds.
            long millis = state.cakeday < 100_000_000_000L ? state.cakeday * 1000 : state.cakeday;
            String date = DateFormat.getMediumDateFormat(context).format(new Date(millis));
            if (line.length() > 0) line.append(" · ");
            line.append(context.getString(string(context, "details_since"), date));
        }
        return line.toString();
    }
}
