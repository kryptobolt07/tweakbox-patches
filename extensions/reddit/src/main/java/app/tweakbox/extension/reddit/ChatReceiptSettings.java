package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ChatSearchUi.accent;
import static app.tweakbox.extension.reddit.ChatSearchUi.attribute;
import static app.tweakbox.extension.reddit.ChatSearchUi.color;
import static app.tweakbox.extension.reddit.ChatSearchUi.dp;
import static app.tweakbox.extension.reddit.ChatSearchUi.text;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.format.Formatter;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.NumberFormat;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Configuration block for Read receipts shown under the Read receipts switch on Extra features -> Chats.
 * Controls indicator style, seen-time display, local history persistence, and saved-data clearing.
 */
final class ChatReceiptSettings {
    private static final int INSET_DP = 16;
    private static final int CARD_RADIUS_DP = 12;
    private static final int CARD_PAD_X_DP = 14;
    private static final int CARD_PAD_TOP_DP = 10;
    private static final int CARD_PAD_BOTTOM_DP = 8;
    private static final int ACTION_ROW_MIN_DP = 44;

    private static final ChatReceiptPrefs.Style[] STYLES = {
            ChatReceiptPrefs.Style.EYE,
            ChatReceiptPrefs.Style.TICK,
            ChatReceiptPrefs.Style.TEXT,
    };

    final LinearLayout view;
    private final Activity activity;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService reader = Executors.newSingleThreadExecutor();
    private final View styleRow;
    private final LinearLayout savedCard;
    private final TextView savedValue;
    private final TextView clear;
    private ChoiceSheet picker;
    private AlertDialog dialog;
    private long lastBytes;
    private boolean closed;

    ChatReceiptSettings(Activity activity) {
        this.activity = activity;
        view = new LinearLayout(activity);
        view.setOrientation(LinearLayout.VERTICAL);

        styleRow = RedditCompose.create(activity);
        if (Diagnostics.RECORDING) Diagnostics.delegated(styleRow, "receipts.style");
        bindStyle();
        view.addView(styleRow, new LinearLayout.LayoutParams(-1, -2));

        String showTimeTitle = string("receipt_show_time");
        String showTimeSummary = string("receipt_show_time_summary");
        view.addView(SettingsToggle.create(activity,
                c -> SettingsToggle.label(c, showTimeTitle, showTimeSummary),
                ChatReceiptPrefs::showTime,
                ChatReceiptPrefs::showTime),
                new LinearLayout.LayoutParams(-1, -2));

        String saveTitle = string("receipt_save_times");
        String saveSummary = string("receipt_save_times_summary");
        view.addView(SettingsToggle.create(activity,
                c -> SettingsToggle.label(c, saveTitle, saveSummary),
                ChatReceiptPrefs::saveHistory,
                (c, value) -> {
                    ChatReceiptPrefs.saveHistory(c, value);
                    updateSavedVisibility();
                    refresh();
                }),
                new LinearLayout.LayoutParams(-1, -2));

        savedCard = buildSavedCard();
        savedValue = savedCard.findViewWithTag("value");
        clear = savedCard.findViewWithTag("clear");
        int inset = dp(activity, INSET_DP);
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
        cardParams.setMarginStart(inset);
        cardParams.setMarginEnd(inset);
        cardParams.topMargin = dp(activity, 6);
        cardParams.bottomMargin = dp(activity, 8);
        view.addView(savedCard, cardParams);

        updateSavedVisibility();
    }

    void setVisible(boolean visible) {
        view.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (visible) {
            bindStyle();
            updateSavedVisibility();
            refresh();
        } else {
            if (picker != null) picker.dismiss();
            dismissDialog();
            ui.removeCallbacksAndMessages(null);
        }
    }

    void close() {
        closed = true;
        ui.removeCallbacksAndMessages(null);
        reader.shutdownNow();
        if (picker != null) picker.dismiss();
        dismissDialog();
    }

    private LinearLayout buildSavedCard() {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(activity, CARD_PAD_X_DP), dp(activity, CARD_PAD_TOP_DP),
                dp(activity, CARD_PAD_X_DP), dp(activity, CARD_PAD_BOTTOM_DP));
        GradientDrawable background = new GradientDrawable();
        background.setCornerRadius(dp(activity, CARD_RADIUS_DP));
        background.setColor(color(activity, "rdt_field_color"));
        card.setBackground(background);

        LinearLayout factRow = new LinearLayout(activity);
        factRow.setGravity(Gravity.CENTER_VERTICAL);
        factRow.setMinimumHeight(dp(activity, 28));
        TextView label = text(activity, "Body.Small");
        label.setText(SettingsPage.string(activity, "receipt_saved_count"));
        label.setTextColor(color(activity, "rdt_ds_color_tone2"));
        factRow.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView value = text(activity, "Body.Small");
        value.setTag("value");
        value.setTextColor(color(activity, "rdt_ds_color_tone1"));
        value.setTypeface(value.getTypeface(), Typeface.BOLD);
        value.setText("…");
        factRow.addView(value);
        card.addView(factRow, new LinearLayout.LayoutParams(-1, -2));

        TextView note = text(activity, "Meta");
        note.setText(SettingsPage.string(activity, "receipt_saved_note"));
        note.setTextColor(color(activity, "rdt_ds_color_tone2"));
        note.setPadding(0, dp(activity, 6), 0, dp(activity, 8));
        card.addView(note, new LinearLayout.LayoutParams(-1, -2));

        View rule = new View(activity);
        rule.setBackgroundColor(color(activity, "rdt_line_color"));
        card.addView(rule, new LinearLayout.LayoutParams(-1, Math.max(1, dp(activity, 1) / 2)));

        TextView clearAction = text(activity, "Body");
        clearAction.setTag("clear");
        clearAction.setText(SettingsPage.string(activity, "receipt_saved_clear"));
        clearAction.setTextColor(accent(activity));
        clearAction.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        clearAction.setTypeface(clearAction.getTypeface(), Typeface.BOLD);
        clearAction.setGravity(Gravity.CENTER_VERTICAL);
        clearAction.setMinHeight(dp(activity, ACTION_ROW_MIN_DP));
        clearAction.setForeground(activity.getDrawable(attribute(activity, android.R.attr.selectableItemBackground)));
        clearAction.setEnabled(false);
        clearAction.setAlpha(0.4f);
        if (Diagnostics.RECORDING) Diagnostics.watch(clearAction, "receipts.clear");
        clearAction.setOnClickListener(v -> confirmClear());
        card.addView(clearAction, new LinearLayout.LayoutParams(-1, -2));

        return card;
    }

    private void bindStyle() {
        String title = string("receipt_style");
        String subtitle = styleLabel(ChatReceiptPrefs.style(activity));
        RedditCompose.content(styleRow, (composer, flags) -> {
            RedditCompose.renderEntry(title, subtitle, SettingsIcon.of("icon_show"), () -> {
                if (!closed && styleRow.isShown()) chooseStyle();
                return RedditCompose.unit();
            }, composer);
            return RedditCompose.unit();
        });
    }

    private void chooseStyle() {
        if (picker != null && picker.isOpen()) return;
        ChatReceiptPrefs.Style current = ChatReceiptPrefs.style(activity);
        CharSequence[] labels = new CharSequence[STYLES.length];
        CharSequence[] descriptions = new CharSequence[STYLES.length];
        int selected = 0;
        for (int i = 0; i < STYLES.length; i++) {
            labels[i] = styleLabel(STYLES[i]);
            descriptions[i] = styleSummary(STYLES[i]);
            if (STYLES[i] == current) selected = i;
        }
        picker = ChoiceSheet.show(activity, string("receipt_style"), labels, descriptions, selected, which -> {
            if (closed) return;
            ChatReceiptPrefs.style(activity, STYLES[which]);
            bindStyle();
        });
    }

    private String styleLabel(ChatReceiptPrefs.Style style) {
        switch (style) {
            case TICK: return string("receipt_style_tick");
            case TEXT: return string("receipt_style_text");
            default: return string("receipt_style_eye");
        }
    }

    private String styleSummary(ChatReceiptPrefs.Style style) {
        switch (style) {
            case TICK: return string("receipt_style_tick_summary");
            case TEXT: return string("receipt_style_text_summary");
            default: return string("receipt_style_eye_summary");
        }
    }

    private void confirmClear() {
        if (closed || lastBytes <= 0) return;
        dismissDialog();
        dialog = new AlertDialog.Builder(activity)
                .setTitle(SettingsPage.string(activity, "receipt_saved_clear_title"))
                .setMessage(SettingsPage.string(activity, "receipt_saved_clear_message"))
                .setNegativeButton(ChatSearchUi.string(activity, "cancel"), null)
                .setPositiveButton(SettingsPage.string(activity, "receipt_saved_clear_confirm"), (d, which) -> {
                    if (closed) return;
                    clear.setEnabled(false);
                    clear.setAlpha(0.4f);
                    ChatReceipts.clearSaved(activity, () -> ui.post(() -> {
                        if (!closed) refresh();
                    }));
                })
                .show();
        if (Diagnostics.RECORDING) Diagnostics.dialog(dialog);
    }

    private void dismissDialog() {
        if (dialog != null) {
            dialog.dismiss();
            dialog = null;
        }
    }

    private void updateSavedVisibility() {
        boolean show = ChatReceiptPrefs.saveHistory(activity) || lastBytes > 0;
        savedCard.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void refresh() {
        if (closed || reader.isShutdown()) return;
        try {
            reader.execute(() -> {
                ChatReceiptStore.Stats stats = ChatReceiptStore.stats(activity);
                ui.post(() -> {
                    if (closed) return;
                    bindStats(stats);
                });
            });
        } catch (RejectedExecutionException ignored) {
            // Closed concurrently.
        }
    }

    private void bindStats(ChatReceiptStore.Stats stats) {
        lastBytes = stats != null ? Math.max(0L, stats.bytes) : 0L;
        long messages = stats != null ? Math.max(0L, stats.messages) : 0L;
        if (lastBytes == 0L && messages == 0L) {
            savedValue.setText(SettingsPage.string(activity, "receipt_saved_empty"));
        } else {
            String formattedCount = NumberFormat.getIntegerInstance().format(messages);
            String formattedSize = Formatter.formatShortFileSize(activity, lastBytes);
            savedValue.setText(activity.getString(
                    SettingsPage.string(activity, "receipt_saved_value"), formattedCount, formattedSize));
        }
        boolean hasBytes = lastBytes > 0L;
        clear.setEnabled(hasBytes);
        clear.setAlpha(hasBytes ? 1f : 0.4f);
        updateSavedVisibility();
    }

    private String string(String suffix) {
        return activity.getString(SettingsPage.string(activity, suffix));
    }
}
