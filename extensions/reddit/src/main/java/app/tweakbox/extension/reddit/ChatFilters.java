package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ChatSearchUi.*;

import android.app.DatePickerDialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class ChatFilters extends HorizontalScrollView {
    private final LinearLayout strip;
    private final Runnable changed;
    private final Map<String, String> selected = new LinkedHashMap<>();
    private final TextView scope;
    private List<String> senders = Collections.emptyList();
    private boolean global;
    private PopupMenu popup;
    private DatePickerDialog picker;

    ChatFilters(Context context, Runnable changed) {
        super(context);
        this.changed = changed;
        setHorizontalScrollBarEnabled(false);
        strip = new LinearLayout(context);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setPaddingRelative(dp(context, 12), 0, dp(context, 12), 0);
        addView(strip);
        scope = chip("this_chat");
        scope.setOnClickListener(v -> {
            global = !global;
            if (!global && !"link".equals(selected.get("has"))) selected.remove("has");
            senders = Collections.emptyList();
            refresh();
            changed.run();
        });
        refresh();
    }

    boolean global() { return global; }

    Map<String, String> snapshot() { return new LinkedHashMap<>(selected); }

    String expression(String words) {
        StringBuilder query = new StringBuilder(words);
        for (Map.Entry<String, String> filter : selected.entrySet()) {
            query.append(' ').append(filter.getKey()).append(":\"").append(filter.getValue()).append('"');
        }
        return query.toString().trim();
    }

    void setSenders(List<String> names) { senders = names; }

    private TextView chip(String key) {
        Context context = getContext();
        TextView label = text(context, "Body.Small");
        label.setText(string(context, key));
        label.setPaddingRelative(dp(context, 12), 0, dp(context, 12), 0);
        label.setGravity(Gravity.CENTER);
        label.setMaxWidth(dp(context, 220));
        label.setSingleLine();
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        label.setMinHeight(dp(context, 48));
        label.setForeground(context.getDrawable(attribute(context, android.R.attr.selectableItemBackground)));
        strip.addView(label);
        return label;
    }

    private void style(TextView label, boolean active) {
        Context context = getContext();
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color(context, active ? "rdt_ds_color_primary" : "rdt_field_color"));
        shape.setCornerRadius(dp(context, 18));
        label.setTextColor(active ? android.graphics.Color.WHITE : color(context, "rdt_body_text_color"));
        label.setSelected(active);
        int space = dp(context, 3);
        label.setBackground(new android.graphics.drawable.InsetDrawable(shape, space, dp(context, 7), space, dp(context, 7)));
    }

    private void refresh() {
        strip.removeViews(1, strip.getChildCount() - 1);
        scope.setText(string(getContext(), global ? "all_chats" : "this_chat"));
        scope.setCompoundDrawablesRelativeWithIntrinsicBounds(icon(getContext(), global ? "icon_chat_group" : "icon_chat"), 0, 0, 0);
        scope.setCompoundDrawablePadding(dp(getContext(), 6));
        style(scope, global);
        scope.setCompoundDrawableTintList(scope.getTextColors());
        for (String key : new String[]{"from", "has", "date"}) {
            TextView label = chip(key);
            String value = selected.get(key);
            style(label, value != null);
            if (value != null) {
                label.setText(label.getText() + " " + value + " ×");
                label.setOnClickListener(view -> select(key, null));
            } else label.setOnClickListener(view -> menu(view, key));
        }
        for (String key : new String[]{"before", "after", "on"}) {
            if (selected.containsKey(key)) {
                TextView date = chip(key);
                date.setText(date.getText() + " " + selected.get(key) + " ×");
                style(date, true);
                date.setOnClickListener(view -> select(key, null));
            }
        }
    }

    private void select(String key, String value) {
        if (value == null) selected.remove(key);
        else selected.put(key, value);
        refresh();
        changed.run();
        if (value != null) post(() -> fullScroll(FOCUS_RIGHT));
    }

    private void menu(View anchor, String key) {
        Context context = getContext();
        popup = new PopupMenu(context, anchor);
        if ("from".equals(key)) {
            if (senders.isEmpty()) {
                Toast.makeText(context, string(context, "no_senders"), Toast.LENGTH_SHORT).show();
                return;
            }
            for (String name : senders) {
                popup.getMenu().add(name).setOnMenuItemClickListener(item -> {
                    select(key, name);
                    return true;
                });
            }
        } else {
            boolean date = "date".equals(key);
            String[] options = date ? new String[]{"on", "before", "after"}
                    : new String[]{"link", "image", "gif", "video", "audio", "file"};
            for (String option : options) {
                popup.getMenu().add(string(context, option)).setOnMenuItemClickListener(item -> {
                    if (date) chooseDate(option);
                    else {
                        if (!"link".equals(option)) global = true;
                        select(key, option);
                    }
                    return true;
                });
            }
        }
        popup.show();
    }

    private void chooseDate(String key) {
        LocalDate today = LocalDate.now();
        picker = new DatePickerDialog(getContext(), (view, year, month, day) -> {
            if ("on".equals(key)) {
                selected.remove("before");
                selected.remove("after");
            } else selected.remove("on");
            select(key, LocalDate.of(year, month + 1, day).toString());
        }, today.getYear(), today.getMonthValue() - 1, today.getDayOfMonth());
        picker.show();
    }

    @Override protected void onDetachedFromWindow() {
        if (popup != null) popup.dismiss();
        if (picker != null) picker.dismiss();
        super.onDetachedFromWindow();
    }
}
