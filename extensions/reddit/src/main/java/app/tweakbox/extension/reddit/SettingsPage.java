package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ChatSearchUi.attribute;
import static app.tweakbox.extension.reddit.ChatSearchUi.color;
import static app.tweakbox.extension.reddit.ChatSearchUi.dp;
import static app.tweakbox.extension.reddit.ChatSearchUi.icon;
import static app.tweakbox.extension.reddit.ChatSearchUi.text;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.lang.ref.WeakReference;

/**
 * The page behind "Extra features" in Reddit's settings. It is laid out like Reddit's own settings screens: a top bar
 * with Back, upper-case section titles and Reddit's own switch rows. Only installed features appear.
 */
final class SettingsPage {
    private static final int ENTER_MS = 200, EXIT_MS = 150;
    private static final String PREFIX = "tweakbox_reddit_settings_";
    private static final String CHAT = ChatSearchUi.PREFIX + "settings_section";
    private static final String RECOVERY = "tweakbox_reddit_recovery_settings_section";
    private static final String SIGNED_OUT = "tweakbox_reddit_signed_out_settings_section";
    private static final String UPDATES = "tweakbox_reddit_updates_settings_section";

    private static WeakReference<SettingsPage> open = new WeakReference<>(null);

    private final Activity activity;
    private final FrameLayout root;
    private final ChatBackGuard back;
    private ChatSettings history;
    private boolean closing;

    private SettingsPage(Activity activity) {
        this.activity = activity;
        back = new ChatBackGuard(activity, this::close);
        root = new FrameLayout(activity);
        // Reddit's settings use the page background, white or black. Canvas is the grey under feed cards.
        root.setBackgroundColor(color(activity, "rdt_ds_color_rpl_neutral_background"));
        root.setClickable(true);
        root.setTranslationZ(dp(activity, 16));

        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(0, SignedOutEntry.statusBarHeight(activity), 0, 0);
        column.addView(topBar(), new LinearLayout.LayoutParams(-1, dp(activity, 56)));

        ScrollView scroll = new ScrollView(activity);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, 0, 0, dp(activity, 32));
        fill(list);
        scroll.addView(list, new FrameLayout.LayoutParams(-1, -2));
        column.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        root.addView(column, new FrameLayout.LayoutParams(-1, -1));
    }

    static void show(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        SettingsPage current = open.get();
        if (current != null && !current.closing && current.root.isAttachedToWindow()) return;
        ViewGroup content = activity.findViewById(android.R.id.content);
        if (content == null) return;
        SettingsPage page = new SettingsPage(activity);
        open = new WeakReference<>(page);
        content.addView(page.root, new FrameLayout.LayoutParams(-1, -1));
        page.back.register(page.root);
        page.enter();
    }

    /** Reddit's settings screen left, for example through the system's own Back on another layer. */
    static void dismiss() {
        SettingsPage current = open.get();
        if (current != null) current.finish();
    }

    private void enter() {
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        root.setTranslationX(dp(activity, 48) * (rtl() ? -1 : 1));
        root.setAlpha(0f);
        root.animate().translationX(0f).alpha(1f).setDuration(ENTER_MS)
                .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f)).start();
    }

    private void close() {
        if (closing) return;
        closing = true;
        back.unregister();
        if (!ValueAnimator.areAnimatorsEnabled()) {
            finish();
            return;
        }
        root.animate().translationX(dp(activity, 48) * (rtl() ? -1 : 1)).alpha(0f).setDuration(EXIT_MS)
                .setInterpolator(new PathInterpolator(0.3f, 0f, 0.8f, 0.15f)).withEndAction(this::finish).start();
    }

    private void finish() {
        closing = true;
        back.unregister();
        root.animate().cancel();
        if (history != null) history.close();
        history = null;
        ViewGroup parent = (ViewGroup) root.getParent();
        if (parent != null) parent.removeView(root);
    }

    private boolean rtl() { return root.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL; }

    private View topBar() {
        LinearLayout bar = new LinearLayout(activity);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPaddingRelative(dp(activity, 4), 0, dp(activity, 16), 0);
        ImageView arrow = new ImageView(activity);
        arrow.setImageResource(icon(activity, "icon_arrow_back_24"));
        arrow.setColorFilter(color(activity, "rdt_ds_color_tone1"));
        arrow.setScaleType(ImageView.ScaleType.CENTER);
        arrow.setBackgroundResource(attribute(activity, android.R.attr.selectableItemBackgroundBorderless));
        arrow.setContentDescription(activity.getString(string(activity, "back")));
        arrow.setOnClickListener(v -> close());
        bar.addView(arrow, new LinearLayout.LayoutParams(dp(activity, 48), dp(activity, 48)));
        TextView title = text(activity, "Body.H4");
        title.setText(string(activity, "title"));
        title.setTextColor(color(activity, "rdt_ds_color_tone1"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setTypeface(title.getTypeface(), Typeface.BOLD);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1f);
        params.setMarginStart(dp(activity, 8));
        bar.addView(title, params);
        return bar;
    }

    private void fill(LinearLayout list) {
        if (installed(activity, CHAT)) {
            section(list, ChatSearchUi.resource(activity, "string", CHAT));
            list.addView(toggle("chat_search", ExtraFeatures.SEARCH));
            list.addView(toggle("reddit_slide", ExtraFeatures.REDDIT_SLIDE));
            section(list, string(activity, "history_section"));
            history = new ChatSettings(activity);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.setMarginStart(dp(activity, 16));
            params.setMarginEnd(dp(activity, 16));
            list.addView(history.view, params);
        }
        if (installed(activity, RECOVERY)) {
            section(list, ChatSearchUi.resource(activity, "string", RECOVERY));
            list.addView(toggle("archive", ExtraFeatures.ARCHIVE));
            list.addView(toggle("recover_threads", ExtraFeatures.RECOVER_THREADS));
            list.addView(toggle("recover_profiles", ExtraFeatures.RECOVER_PROFILES));
            list.addView(toggle("recover_communities", ExtraFeatures.COMMUNITIES));
            list.addView(toggle("recovery_shapes", ExtraFeatures.SHAPES));
        }
        if (installed(activity, SIGNED_OUT)) {
            section(list, ChatSearchUi.resource(activity, "string", SIGNED_OUT));
            View row = SignedOutCompose.settingsRow(activity);
            list.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        if (installed(activity, UPDATES)) {
            section(list, ChatSearchUi.resource(activity, "string", UPDATES));
            list.addView(toggle("hide_update_prompt", ExtraFeatures.HIDE_UPDATE_PROMPT));
        }
    }

    private View toggle(String name, String key) {
        Context context = activity;
        String title = context.getString(string(context, name));
        String summary = context.getString(string(context, name + "_summary"));
        return SettingsToggle.create(context, c -> SettingsToggle.label(c, title, summary),
                c -> ExtraFeatures.enabled(c, key), (c, value) -> ExtraFeatures.set(c, key, value));
    }

    /** Upper-case section titles, as in Reddit's settings. */
    private void section(LinearLayout list, int name) {
        TextView label = text(activity, "Body.Small");
        label.setText(name);
        label.setAllCaps(true);
        label.setTextColor(color(activity, "rdt_ds_color_tone2"));
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        label.setTypeface(label.getTypeface(), Typeface.BOLD);
        label.setPaddingRelative(dp(activity, 16), dp(activity, 20), dp(activity, 16), dp(activity, 8));
        list.addView(label, new LinearLayout.LayoutParams(-1, -2));
    }

    private static boolean installed(Context context, String name) {
        return context.getResources().getIdentifier(name, "string", context.getPackageName()) != 0;
    }

    private static int string(Context context, String suffix) {
        return ChatSearchUi.resource(context, "string", PREFIX + suffix);
    }
}
