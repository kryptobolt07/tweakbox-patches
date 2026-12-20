package app.tweakbox.extension.reddit;

import android.content.Context;
import android.content.res.ColorStateList;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import kotlin.jvm.functions.Function1;

import static app.tweakbox.extension.reddit.ChatSearchUi.*;

/** Read-receipt info row matching Reddit's native message action sheet geometry (16dp pad, 20dp icon, 48dp row). */
final class ChatReceiptSheetRow extends LinearLayout {
    private static final Function1<Context, View> CREATE = new Function1<Context, View>() {
        @Override
        public View invoke(Context context) {
            return new ChatReceiptSheetRow(context);
        }
    };

    private final ImageView icon;
    private final TextView primary;
    private final TextView secondary;
    private final TextView trailing;

    private static final class ReaderEntry {
        final String name;
        final long time;

        ReaderEntry(String name, long time) {
            this.name = name;
            this.time = time;
        }
    }

    private ChatReceiptSheetRow(Context context) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setMinimumHeight(dp(context, 48));
        setPaddingRelative(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 12));

        icon = new ImageView(context);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        LayoutParams iconParams = new LayoutParams(dp(context, 20), dp(context, 20));
        iconParams.setMarginEnd(dp(context, 16));
        addView(icon, iconParams);

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(VERTICAL);
        addView(texts, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        primary = text(context, "Body");
        primary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        texts.addView(primary, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        secondary = text(context, "Body.Small");
        secondary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        secondary.setTextColor(color(context, "rdt_ds_color_tone2"));
        secondary.setMaxLines(2);
        secondary.setEllipsize(TextUtils.TruncateAt.END);
        secondary.setVisibility(GONE);
        LayoutParams secondaryParams = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        secondaryParams.topMargin = dp(context, 2);
        texts.addView(secondary, secondaryParams);

        trailing = text(context, "Body.Small");
        trailing.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        trailing.setTextColor(color(context, "rdt_ds_color_tone2"));
        trailing.setSingleLine(true);
        trailing.setVisibility(GONE);
        LayoutParams trailingParams = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        trailingParams.setMarginStart(dp(context, 12));
        addView(trailing, trailingParams);
    }

    static void render(Object composer, Object session, boolean group, ChatReceipts.Inspection info) {
        ChatSearch.renderFullWidthAndroidView(CREATE, new Function1<View, Void>() {
            @Override
            public Void invoke(View view) {
                ((ChatReceiptSheetRow) view).bind(session, group, info);
                return null;
            }
        }, composer);
    }

    private void bind(Object session, boolean group, ChatReceipts.Inspection info) {
        Context context = getContext();
        int tone1 = color(context, "rdt_ds_color_tone1");
        int tone2 = color(context, "rdt_ds_color_tone2");

        if (info == null || info.status == ChatReceipts.Status.UNAVAILABLE) {
            bindMuted(context, tone2, string(context, "seen_unavailable"));
            return;
        }
        if (info.status == ChatReceipts.Status.NOT_SEEN) {
            bindMuted(context, tone2, string(context, "seen_not_yet"));
            return;
        }
        ChatReceipts.Readers readers = info.readers;
        if (readers == null || readers.people.isEmpty()) {
            bindMuted(context, tone2, string(context, "seen_unavailable"));
            return;
        }

        ChatReceiptPrefs.Style style = ChatReceiptPrefs.style(context);
        icon.setImageResource(icon(context, style == ChatReceiptPrefs.Style.TICK ? "icon_checkmark" : "icon_show"));
        icon.setImageTintList(ColorStateList.valueOf(tone1));
        primary.setTextColor(tone1);

        long now = System.currentTimeMillis();
        int count = readers.people.size();
        if (!group && count <= 1) {
            primary.setText(context.getString(string(context, "seen")));
            bindTime(context, readers.time, now);
            secondary.setVisibility(GONE);
            return;
        }

        ChatCache cache = ChatSearch.HOME_STATE.owns(session) ? ChatSearch.HOME_STATE.directory.snapshot : null;
        if (count == 1) {
            String userId = readers.people.iterator().next();
            long userTime = lookupTime(readers, userId);
            String rawName = cache != null && cache.names != null ? cache.names.get(userId) : null;
            primary.setText(context.getString(string(context, "seen_group"), 1));
            bindTime(context, userTime, now);
            if (rawName != null && !rawName.isEmpty()) {
                secondary.setText(context.getString(string(context, "username"), rawName));
                secondary.setVisibility(VISIBLE);
            } else {
                secondary.setVisibility(GONE);
            }
            return;
        }

        primary.setText(context.getString(string(context, "seen_group"), count));
        bindTime(context, readers.time, now);

        List<ReaderEntry> named = new ArrayList<>();
        if (cache != null && cache.names != null) {
            for (String userId : readers.people) {
                String rawName = cache.names.get(userId);
                if (rawName == null || rawName.isEmpty()) continue;
                named.add(new ReaderEntry(context.getString(string(context, "username"), rawName),
                        lookupTime(readers, userId)));
            }
        }
        if (named.isEmpty()) {
            secondary.setVisibility(GONE);
            return;
        }
        named.sort((a, b) -> {
            int cmp = Long.compare(b.time, a.time);
            return cmp != 0 ? cmp : a.name.compareToIgnoreCase(b.name);
        });
        int shown = Math.min(3, named.size());
        StringBuilder summary = new StringBuilder();
        for (int i = 0; i < shown; i++) {
            if (i > 0) summary.append(", ");
            ReaderEntry entry = named.get(i);
            summary.append(entry.name);
            if (entry.time > 0) {
                summary.append(" (").append(ChatReceipts.formatTime(context, entry.time, now)).append(')');
            }
        }
        if (count > 3 && count > shown) {
            summary.append(", +").append(count - shown);
        }
        secondary.setText(summary.toString());
        secondary.setVisibility(VISIBLE);
    }

    private void bindMuted(Context context, int tone2, int labelRes) {
        icon.setImageResource(icon(context, "icon_clock"));
        icon.setImageTintList(ColorStateList.valueOf(tone2));
        primary.setTextColor(tone2);
        primary.setText(labelRes);
        secondary.setVisibility(GONE);
        trailing.setVisibility(GONE);
    }

    private void bindTime(Context context, long ts, long now) {
        if (ts > 0) {
            trailing.setText(ChatReceipts.formatTime(context, ts, now));
            trailing.setVisibility(VISIBLE);
        } else {
            trailing.setVisibility(GONE);
        }
    }

    private static long lookupTime(ChatReceipts.Readers readers, String userId) {
        if (readers.times != null) {
            Long value = readers.times.get(userId);
            if (value != null && value > 0) return value;
        }
        return readers.time;
    }
}
