package app.tweakbox.extension.reddit;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Objects;

import static app.tweakbox.extension.reddit.ChatSearchUi.*;

/** Lightweight receipt at the end of the latest seen outgoing message. Never splits a run of messages. */
final class ChatReaderRow extends LinearLayout {
    private final ImageView icon;
    private final TextView label;
    private ChatReceipts.Readers currentReaders;
    private ChatReceiptPrefs.Style currentStyle;
    private boolean currentShowTime;
    private boolean currentGroup;
    private String currentTimeText;

    private ChatReaderRow(Context context) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        setPaddingRelative(dp(context, 16), dp(context, 1), dp(context, 16), dp(context, 3));
        int metaColor = color(context, "rdt_meta_text_color");

        icon = new ImageView(context);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setImageTintList(ColorStateList.valueOf(metaColor));
        icon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        int iconSize = dp(context, 14);
        addView(icon, new LayoutParams(iconSize, iconSize));

        label = text(context, "Meta");
        label.setTextColor(metaColor);
        addView(label, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
    }

    static void render(Object composer, Object session, boolean group, ChatReceipts.Readers readers) {
        ChatSearch.renderFullWidthAndroidView(ChatReaderRow::new, view -> {
            ((ChatReaderRow) view).bind(session, group, readers);
            return null;
        }, composer);
    }

    private void bind(Object session, boolean group, ChatReceipts.Readers readers) {
        Context context = getContext();
        ChatReceiptPrefs.Style style = ChatReceiptPrefs.style(context);
        boolean showTime = ChatReceiptPrefs.showTime(context);
        String timeText = showTime && readers.time > 0
                ? ChatReceipts.formatTime(context, readers.time, System.currentTimeMillis())
                : null;
        if (currentReaders == readers && currentStyle == style && currentShowTime == showTime
                && currentGroup == group && Objects.equals(currentTimeText, timeText)) return;
        currentReaders = readers;
        currentStyle = style;
        currentShowTime = showTime;
        currentGroup = group;
        currentTimeText = timeText;

        while (getChildCount() > 2) {
            ChatPeople.cancelImage((ChatAvatarView) getChildAt(2));
            removeViewAt(2);
        }

        int count = readers.people.size();
        boolean isGroup = group || count > 1;
        LayoutParams labelParams = (LayoutParams) label.getLayoutParams();
        if (style == ChatReceiptPrefs.Style.TEXT) {
            icon.setVisibility(GONE);
            label.setVisibility(VISIBLE);
            labelParams.setMarginStart(0);
            if (!isGroup && timeText == null) {
                label.setText(context.getString(string(context, "seen")));
            } else if (!isGroup) {
                label.setText(context.getString(string(context, "seen_at"), timeText));
            } else if (timeText == null) {
                label.setText(context.getString(string(context, "seen_group"), count));
            } else {
                label.setText(context.getString(string(context, "seen_group_at"), count, timeText));
            }
        } else {
            icon.setVisibility(VISIBLE);
            icon.setImageResource(icon(context, style == ChatReceiptPrefs.Style.TICK ? "icon_checkmark" : "icon_show"));
            if (!isGroup && timeText == null) {
                label.setVisibility(GONE);
                labelParams.setMarginStart(0);
            } else if (!isGroup) {
                label.setVisibility(VISIBLE);
                label.setText(timeText);
                labelParams.setMarginStart(dp(context, 4));
            } else if (timeText == null) {
                label.setVisibility(VISIBLE);
                label.setText(String.valueOf(count));
                labelParams.setMarginStart(dp(context, 4));
            } else {
                label.setVisibility(VISIBLE);
                label.setText(context.getString(string(context, "seen_compact_group"), count, timeText));
                labelParams.setMarginStart(dp(context, 4));
            }
        }
        label.setLayoutParams(labelParams);

        if (isGroup && timeText != null) {
            setContentDescription(context.getString(string(context, "seen_group_at"), count, timeText));
        } else if (isGroup) {
            setContentDescription(context.getString(string(context, "seen_indicator_group_desc"), count));
        } else if (timeText != null) {
            setContentDescription(context.getString(string(context, "seen_indicator_at_desc"), timeText));
        } else {
            setContentDescription(context.getString(string(context, "seen_indicator_desc")));
        }

        ChatCache cache = ChatSearch.HOME_STATE.directory.snapshot;
        if (!group || cache == null || !ChatSearch.HOME_STATE.owns(session)) return;
        for (String id : readers.people) {
            String url = ChatCache.lookupUserAvatar(cache.userAvatars, id);
            if (url == null || url.isEmpty()) continue;
            ChatAvatarView avatar = ChatPeople.createAvatarView(context);
            int size = dp(context, 16);
            LayoutParams params = new LayoutParams(size, size);
            params.setMarginStart(dp(context, getChildCount() == 2 ? 6 : -5));
            addView(avatar, params);
            ChatPeople.bindAvatar(avatar, session, url, false);
            if (getChildCount() == 5) break;
        }
    }
}
