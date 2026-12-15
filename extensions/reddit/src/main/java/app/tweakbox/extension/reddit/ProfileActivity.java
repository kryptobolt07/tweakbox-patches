package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ChatSearchUi.*;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Scoped profile search. The original query, navigator and correlation remain available unmodified. */
public final class ProfileActivity {
    private static String username(Object query) { throw new IllegalStateException(); }
    private static void original(Object navigator, Context context, Object query, Object correlation) {
        throw new IllegalStateException();
    }

    public static void open(Object navigator, Context context, Object query, Object correlation) {
        try {
            if (ExtraFeatures.enabled(context, ExtraFeatures.RECOVER_PROFILES)) {
                Activity activity = SignedOutEntry.findActivity(context);
                String name = username(query);
                if (activity != null && name != null && !activity.isFinishing() && !activity.isDestroyed()) {
                    name = name.replaceFirst("^u/", "");
                    if (name.matches("[a-zA-Z0-9_-]{2,30}")) {
                        new ProfileActivity(activity, name, () -> original(navigator, context, query, correlation)).show();
                        return;
                    }
                }
            }
        } catch (RuntimeException | LinkageError failure) {
            android.util.Log.w("TweakboxRecover", "Using Reddit profile search", failure);
        }
        original(navigator, context, query, correlation);
    }

    private final Activity host;
    private final Dialog dialog;
    private final String name;
    private final Archive session = Archive.session();
    private final ActivityIndex index;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService work = Executors.newFixedThreadPool(2);
    private final ExecutorService filter = Executors.newSingleThreadExecutor();
    private final List<ActivityStream> sources = new ArrayList<>();
    private final List<TextView> tabs = new ArrayList<>();
    private final EditText field;
    private final ListView list;
    private final TextView status;
    private final Rows adapter = new Rows();
    private boolean closed;
    private final Runnable nativeChange = () -> {
        if (!closed) render(false);
    };
    private final Runnable notifyChange = () -> {
        ui.removeCallbacks(nativeChange);
        ui.postDelayed(nativeChange, 32);
    };
    private final Runnable refresh = () -> render(true);
    private int tab, revision;
    private boolean resetPending;

    private ProfileActivity(Activity activity, String username, Runnable reddit) {
        host = activity;
        name = username;
        index = session.activity.index(name);
        dialog = new Dialog(host, android.R.style.Theme_DeviceDefault_NoActionBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setBackgroundColor(color(host, "rdt_ds_color_rpl_neutral_background"));
        LinearLayout toolbar = new LinearLayout(host);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        int pad = dp(host, 12);
        ImageView back = new ImageView(host);
        back.setImageResource(icon(host, "icon_arrow_back_24"));
        back.setColorFilter(color(host, "rdt_ds_color_tone1"));
        back.setContentDescription(label("back"));
        back.setOnClickListener(v -> dialog.dismiss());
        toolbar.addView(back, dp(host, 48), dp(host, 48));
        field = new EditText(host);
        field.setSingleLine();
        field.setTextSize(16);
        field.setHint(host.getString(res("activity_hint"), name));
        field.setTextColor(color(host, "rdt_body_text_color"));
        field.setHintTextColor(color(host, "rdt_hint_text_color"));
        field.setPaddingRelative(pad, 0, pad, 0);
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(dp(host, 24));
        pill.setColor(color(host, "rdt_field_color"));
        field.setBackground(pill);
        toolbar.addView(field, new LinearLayout.LayoutParams(0, dp(host, 44), 1));
        TextView normal = button("reddit_search");
        normal.setOnClickListener(v -> {
            dialog.dismiss();
            try { reddit.run(); } catch (RuntimeException failure) {
                android.util.Log.w("TweakboxRecover", "Profile navigation failed", failure);
            }
        });
        toolbar.addView(normal);
        body.addView(toolbar, -1, dp(host, 56));
        LinearLayout strip = new LinearLayout(host);
        for (String type : new String[]{"posts", "comments"}) {
            final int section = tabs.size();
            TextView title = button(type);
            title.setOnClickListener(v -> { if (tab != section) { tab = section; load(false); } });
            tabs.add(title);
            strip.addView(title, new LinearLayout.LayoutParams(0, -1, 1));
        }
        body.addView(strip, -1, dp(host, 48));
        list = new ListView(host);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> open(adapter.getItem(position)));
        body.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        status = button("load_older");
        status.setOnClickListener(v -> load(true));
        body.addView(status, -1, -2);
        body.setOnApplyWindowInsetsListener((view, insets) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()
                        | WindowInsets.Type.ime());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            }
            return insets;
        });
        if (android.os.Build.VERSION.SDK_INT >= 30) dialog.getWindow().setDecorFitsSystemWindows(false);
        dialog.setContentView(body);
        dialog.setOnDismissListener(ignored -> {
            closed = true;
            index.stopWatching(notifyChange);
            ui.removeCallbacksAndMessages(null);
            work.shutdownNow();
            filter.shutdownNow();
        });
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) {
                ui.removeCallbacks(refresh);
                ui.postDelayed(refresh, 100);
            }
        });
    }

    private void show() {
        for (boolean comments : new boolean[]{false, true}) {
            if (!index.unavailable) sources.add(new ActivityStream(comments, ActivityIndex.Source.PUBLIC));
            if (session.active()) sources.add(new ActivityStream(comments, ActivityIndex.Source.ARCHIVE));
        }
        dialog.show();
        index.watch(notifyChange);
        load(false);
    }

    private void load(boolean older) {
        if (closed) return;
        final ActivityStream target = older ? ActivityStream.next(sources, tab == 1) : null;
        for (ActivityStream stream : sources) {
            if (older && stream != target) continue;
            if (stream.comments != (tab == 1) || stream.done || stream.pending || (stream.started && !older)) continue;
            stream.started = stream.pending = true;
            work.execute(() -> {
                ActivityIndex.Page result = null;
                try {
                    result = index.load(session, name, stream.comments, stream.source, stream.after);
                } catch (Exception failure) {
                    if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
                }
                final ActivityIndex.Page page = result;
                ui.post(() -> {
                    if (closed) return;
                    stream.finish(page);
                    if (stream.comments == (tab == 1)) render(false);
                });
            });
        }
        render(!older);
    }

    private void render(boolean reset) {
        if (closed) return;
        if (session != Archive.session()) { dialog.dismiss(); return; }
        for (int i = 0; i < tabs.size(); i++) {
            tabs.get(i).setSelected(tab == i);
            tabs.get(i).setTextColor(tab == i ? accent(host) : color(host, "rdt_body_text_color"));
        }
        boolean more = false, waiting = false, failed = false;
        for (ActivityStream stream : sources) if (stream.comments == (tab == 1)) {
            more |= !stream.done;
            waiting |= stream.pending;
            failed |= stream.failed;
        }
        final boolean hasMore = more;
        resetPending |= reset;
        final int token = ++revision;
        final int section = tab;
        final String query = field.getText().toString();
        status.setEnabled(!waiting && more);
        status.setText(label(waiting ? "activity_loading" : failed ? "retry" : "load_older"));
        filter.execute(() -> {
            List<ActivityIndex.Item> rows = index.select(section, query);
            ui.post(() -> {
                if (closed || token != revision || session != Archive.session()) return;
                int first = list.getFirstVisiblePosition();
                View child = list.getChildAt(0);
                String anchor = !resetPending && first > 0 && first < adapter.getCount() ? adapter.getItem(first).id : null;
                adapter.items = rows;
                adapter.notifyDataSetChanged();
                if (resetPending) {
                    resetPending = false;
                    list.setSelection(0);
                }
                else if (anchor != null && child != null) {
                    for (int i = 0; i < rows.size(); i++) if (anchor.equals(rows.get(i).id)) {
                        list.setSelectionFromTop(i, child.getTop());
                        break;
                    }
                }
                if (!hasMore) status.setText(label(rows.isEmpty() ? "activity_empty" : "activity_end"));
            });
        });
    }

    private void open(ActivityIndex.Item row) {
        String path = "https://www.reddit.com/comments/" + row.post + "/" + (row.comment ? "_/" + row.id.substring(3) + "/" : "");
        try {
            host.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(path)).setPackage(host.getPackageName()));
            dialog.dismiss();
        } catch (RuntimeException failure) {
            android.util.Log.w("TweakboxRecover", "Could not open item", failure);
        }
    }

    private int res(String key) { return resource(host, "string", "tweakbox_reddit_" + key); }
    private String label(String key) { return host.getString(res(key)); }

    private TextView button(String key) {
        TextView view = text(host, "Body");
        view.setText(label(key));
        view.setGravity(Gravity.CENTER);
        view.setTextColor(color(host, "rdt_body_text_color"));
        view.setMinimumHeight(dp(host, 48));
        view.setPadding(dp(host, 8), 0, dp(host, 8), 0);
        view.setBackgroundResource(attribute(host, android.R.attr.selectableItemBackground));
        return view;
    }

    private final class Rows extends BaseAdapter {
        private List<ActivityIndex.Item> items = new ArrayList<>();
        @Override public int getCount() { return items.size(); }
        @Override public long getItemId(int position) { return position; }
        @Override public ActivityIndex.Item getItem(int position) { return items.get(position); }
        @Override public View getView(int position, View reused, ViewGroup parent) {
            LinearLayout row = (LinearLayout) reused;
            if (row == null) {
                row = new LinearLayout(host);
                row.setOrientation(LinearLayout.VERTICAL);
                int pad = dp(host, 14);
                row.setPadding(pad, pad, pad, pad);
                TextView metadata = text(host, "Body");
                metadata.setTextColor(color(host, "rdt_hint_text_color"));
                metadata.setTextSize(13);
                row.addView(metadata);
                TextView body = text(host, "Body");
                body.setTextColor(color(host, "rdt_body_text_color"));
                body.setMaxLines(8);
                body.setPadding(0, dp(host, 5), 0, 0);
                row.addView(body);
            }
            ActivityIndex.Item item = getItem(position);
            String info = label(item.comment ? "comment" : "post");
            if (!item.community.isEmpty()) info += " · r/" + item.community;
            if (item.time > 0) info += " · " + java.time.Instant.ofEpochSecond(item.time).toString().substring(0, 10);
            if (item.source == ActivityIndex.Source.PUBLIC) info += " · " + label(index.hidden(tab == 1) ? "hidden" : "public_marker");
            if (item.source == ActivityIndex.Source.ARCHIVE) info += " · " + label(item.removed ? "removed" : "recovered_marker");
            ((TextView) row.getChildAt(0)).setText(info);
            TextView body = (TextView) row.getChildAt(1);
            body.setTypeface(Typeface.DEFAULT, item.comment ? Typeface.NORMAL : Typeface.BOLD);
            body.setText(item.text);
            return row;
        }
    }
}
