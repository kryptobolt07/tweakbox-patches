package app.tweakbox.extension.reddit;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;

import java.util.Set;

import static app.tweakbox.extension.reddit.ChatSearchUi.*;

/** A single themed action for both room and global history. */
final class ChatHistoryAction {
    final TextView view;
    final ChatStorageDialog storageDialog;
    private final ChatDirectory directory;
    private final Object session;
    private Set<String> scope;

    ChatHistoryAction(Context context, ChatDirectory directory, Object session) {
        this.directory = directory;
        storageDialog = new ChatStorageDialog(context, directory, session);
        this.session = session;
        view = text(context, "Body.Small");
        view.setMinHeight(dp(context, 48));
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setPaddingRelative(dp(context, 16), dp(context, 4), dp(context, 16), dp(context, 4));
        view.setBackgroundResource(attribute(context, android.R.attr.selectableItemBackground));
        view.setCompoundDrawablePadding(dp(context, 8));
        view.setTextColor(color(context, "rdt_body_text_color"));
        view.setVisibility(View.GONE);
        view.setOnClickListener(v -> {
            if (directory.incomplete) directory.retry(context, session);
            else if (!directory.running && (!directory.storage.decided || directory.storage.error)) {
                storageDialog.show(null, scope);
            } else directory.toggle(session, scope);
            update(scope, false);
        });
    }

    private final Runnable refresh = () -> update(scope, false);
    private String lastSymbol;

    void update(Set<String> selected, boolean hide) {
        view.removeCallbacks(refresh);
        scope = selected;
        if (hide || (!directory.incomplete && !directory.running && !directory.storage.error && !directory.available(scope))) {
            view.setVisibility(View.GONE);
            return;
        }
        Context context = view.getContext();
        boolean retry = directory.incomplete || directory.failed || directory.storage.error;
        long cooldown = directory.cooldown();
        boolean waiting = directory.incomplete && directory.preparing;
        String key = cooldown > 0 ? "history_wait" : waiting ? "directory_loading"
                : directory.storage.error && !directory.running && !directory.incomplete ? "storage_failed"
                : directory.running && directory.total == 0 ? "history_start" : directory.incomplete ? "directory_retry" : directory.limited ? "history_limit"
                : directory.running ? "history_pause" : directory.failed ? "history_retry"
                : directory.resumable ? "history_continue" : "history_search";
        view.setText(context.getString(string(context, key), directory.total - directory.remaining, directory.total));
        view.setEnabled(!waiting && cooldown == 0 && (!directory.limited || directory.incomplete || directory.storage.error));
        if (cooldown > 0) view.postDelayed(refresh, cooldown);
        String symbol = retry ? "icon_refresh" : directory.running ? "icon_pause_24" : "icon_clock";
        view.setVisibility(View.VISIBLE);
        if (symbol.equals(lastSymbol)) return;
        lastSymbol = symbol;
        Drawable image = context.getDrawable(icon(context, symbol)).mutate();
        image.setTint(color(context, "rdt_meta_text_color"));
        image.setBounds(0, 0, dp(context, 18), dp(context, 18));
        view.setCompoundDrawablesRelative(image, null, null, null);
    }
}
