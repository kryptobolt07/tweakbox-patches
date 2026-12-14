package app.tweakbox.extension.reddit;

import android.app.AlertDialog;
import android.content.Context;
import android.text.format.Formatter;

import java.util.Set;

import static app.tweakbox.extension.reddit.ChatSearchUi.string;

/** One storage choice per account and explicit, scoped deletion from either search screen. */
final class ChatStorageDialog {
    private final Context context;
    private final ChatDirectory directory;
    private final Object session;
    private AlertDialog dialog;

    ChatStorageDialog(Context context, ChatDirectory directory, Object session) {
        this.context = context;
        this.directory = directory;
        this.session = session;
    }

    void dismiss() {
        if (dialog != null) dialog.dismiss();
        dialog = null;
    }

    void show(String room, Set<String> searchAfter) {
        dismiss();
        ChatStorage storage = directory.storage;
        AlertDialog.Builder prompt = new AlertDialog.Builder(context)
                .setTitle(string(context, "storage_title"))
                .setNegativeButton(android.R.string.cancel, null);
        if (directory.snapshot == null || directory.preparing) {
            prompt.setMessage(string(context, "storage_wait"));
        } else if (!storage.enabled && !storage.error) {
            prompt.setMessage(context.getString(string(context, "storage_consent")) + summary())
                    .setPositiveButton(string(context, searchAfter == null ? "storage_enable" : "storage_search"),
                            (d, which) -> directory.configure(session, true, null, searchAfter));
            if (searchAfter == null) refresh(prompt);
            else prompt.setNeutralButton(string(context, "storage_once"), (d, which) -> {
                storage.decided = true;
                directory.toggle(session, searchAfter);
            });
        } else {
            prompt.setMessage(context.getString(string(context, storage.error ? "storage_error" : "storage_size"),
                            Formatter.formatShortFileSize(context, storage.bytes)) + summary())
                    .setPositiveButton(string(context, "storage_disable"), (d, which) -> confirm(null));
            if (storage.error) {
                prompt.setNeutralButton(string(context, "retry_action"),
                        (d, which) -> directory.configure(session, true, null, searchAfter));
            } else if (room != null) {
                prompt.setNeutralButton(string(context, "storage_room"), (d, which) -> confirm(room));
            } else refresh(prompt);
        }
        dialog = prompt.show();
    }

    private void refresh(AlertDialog.Builder prompt) {
        prompt.setNeutralButton(string(context, "directory_refresh"), (d, which) -> directory.retry(context, session));
    }

    /** Totals by type, status and source. They let a user compare the list without sharing any chat. */
    private String summary() {
        ChatRooms.Report counts = directory.report;
        if (counts == null) return "";
        return "\n\n" + context.getString(string(context, counts.complete ? "directory_complete" : "directory_partial"),
                counts.displayed, counts.readable)
                + "\n\n" + context.getString(string(context, "directory_types"),
                counts.type(ChatRooms.Type.DIRECT), counts.type(ChatRooms.Type.GROUP),
                counts.type(ChatRooms.Type.MODMAIL), counts.type(ChatRooms.Type.COMMUNITY),
                counts.type(ChatRooms.Type.UNKNOWN))
                + "\n\n" + context.getString(string(context, "directory_statuses"),
                counts.status(ChatRooms.Status.JOINED), counts.status(ChatRooms.Status.REQUEST),
                counts.status(ChatRooms.Status.LEFT), counts.status(ChatRooms.Status.BANNED),
                counts.status(ChatRooms.Status.UNKNOWN), counts.hidden, counts.unnamed, counts.denied)
                + "\n\n" + context.getString(string(context, "directory_sources"),
                counts.sdk, counts.listed, counts.both, counts.mappedOnly, counts.pinnedOnly, counts.savedOnly);
    }

    private void confirm(String room) {
        dialog = new AlertDialog.Builder(context)
                .setTitle(string(context, room == null ? "storage_disable" : "storage_room"))
                .setMessage(string(context, room == null ? "storage_clear_all" : "storage_clear_room"))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(string(context, "storage_delete"),
                        (d, which) -> directory.configure(session, false, room, null))
                .show();
    }
}
