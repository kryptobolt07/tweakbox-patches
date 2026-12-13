package app.tweakbox.extension.reddit;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.lang.ref.WeakReference;

/**
 * Runtime preference storage and native-themed Tweakbox Settings sheet attached to
 * Reddit's {@code UserSettingsScreen}.
 */
@SuppressWarnings("unused")
public final class SignedOutSettings {
    private static final String LOG_TAG = "TweakboxSignedOut";
    private static final String PREFS_NAME = "tweakbox_signed_out_prefs";
    private static final String KEY_AUTO_OPEN_MATURE = "auto_open_mature_signed_out";
    private static final String USER_SETTINGS_SCREEN =
        "com.reddit.screen.settings.usersettings.UserSettingsScreen";
    private static final String ENTRY_TAG = "tweakbox_settings_entry_button";

    private static volatile Boolean cachedAutoOpenMature;
    private static volatile WeakReference<Dialog> activeSheet = new WeakReference<>(null);

    private SignedOutSettings() {}

    /** True when the user enabled auto-opening mature (18+) posts in signed-out view. */
    public static boolean isAutoOpenMatureEnabled(Context context) {
        Boolean cached = cachedAutoOpenMature;
        if (cached != null) return cached;
        Context ctx = context != null ? context.getApplicationContext() : SignedOutSession.appContext();
        if (ctx == null) return false;
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        boolean enabled = prefs.getBoolean(KEY_AUTO_OPEN_MATURE, false);
        cachedAutoOpenMature = enabled;
        return enabled;
    }

    /** Persists the auto-open mature posts toggle. */
    public static void setAutoOpenMatureEnabled(Context context, boolean enabled) {
        cachedAutoOpenMature = enabled;
        Context ctx = context != null ? context.getApplicationContext() : SignedOutSession.appContext();
        if (ctx != null) {
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_AUTO_OPEN_MATURE, enabled)
                .apply();
        }
        Log.i(LOG_TAG, "Set auto_open_mature_signed_out=" + enabled);
    }

    /** Called by patch hook on {@code BaseScreen.onAttach(View)}. */
    public static void onScreenAttached(Object screen, View view) {
        if (view != null) {
            SignedOutSession.bindContext(view.getContext());
        }
        if (screen == null || view == null) return;
        if (USER_SETTINGS_SCREEN.equals(screen.getClass().getName())) {
            attachSettingsButton(view);
        }
    }

    /** Called by patch hook on {@code BaseScreen.onDetach(View)}. */
    public static void onScreenDetached(Object screen, View view) {
        if (screen == null) return;
        if (USER_SETTINGS_SCREEN.equals(screen.getClass().getName())) {
            detachSettingsButton(view);
        }
    }

    private static void attachSettingsButton(View screenRoot) {
        Activity activity = SignedOutEntry.findActivity(screenRoot.getContext());
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        ViewGroup content = activity.findViewById(android.R.id.content);
        if (content == null) return;
        View existing = content.findViewWithTag(ENTRY_TAG);
        if (existing != null) {
            existing.setVisibility(View.VISIBLE);
            existing.bringToFront();
            return;
        }

        int padH = ChatSearchUi.dp(activity, 12);
        int padV = ChatSearchUi.dp(activity, 7);
        int iconSize = ChatSearchUi.dp(activity, 16);

        LinearLayout chip = new LinearLayout(activity);
        chip.setTag(ENTRY_TAG);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(padH, padV, padH, padV);
        chip.setElevation(ChatSearchUi.dp(activity, 2));

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(ChatSearchUi.dp(activity, 18));
        bg.setColor(ChatSearchUi.color(activity, "rdt_ds_color_canvas"));
        bg.setStroke(ChatSearchUi.dp(activity, 1), ChatSearchUi.color(activity, "rdt_ds_color_tone5"));
        chip.setBackground(bg);

        ImageView icon = new ImageView(activity);
        icon.setImageResource(ChatSearchUi.icon(activity, "icon_incognito"));
        icon.setColorFilter(ChatSearchUi.accent(activity));
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(iconSize, iconSize);
        iconLp.rightMargin = ChatSearchUi.dp(activity, 6);
        chip.addView(icon, iconLp);

        TextView label = ChatSearchUi.text(activity, "Body.Small");
        label.setText(SignedOutEntry.stringId(activity, "settings_button"));
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        label.setTypeface(label.getTypeface(), Typeface.BOLD);
        label.setTextColor(ChatSearchUi.color(activity, "rdt_ds_color_tone1"));
        chip.addView(label);

        chip.setContentDescription(activity.getString(SignedOutEntry.stringId(activity, "settings_button")));
        chip.setOnClickListener(v -> showSettingsSheet(activity));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP | Gravity.END
        );
        lp.topMargin = SignedOutEntry.statusBarHeight(activity) + ChatSearchUi.dp(activity, 10);
        lp.rightMargin = ChatSearchUi.dp(activity, 12);
        content.addView(chip, lp);
    }

    private static void detachSettingsButton(View screenRoot) {
        dismissSheet();
        if (screenRoot == null) return;
        Activity activity = SignedOutEntry.findActivity(screenRoot.getContext());
        if (activity == null) return;
        ViewGroup content = activity.findViewById(android.R.id.content);
        if (content == null) return;
        View existing = content.findViewWithTag(ENTRY_TAG);
        if (existing != null) {
            content.removeView(existing);
        }
    }

    private static void dismissSheet() {
        Dialog prev = activeSheet.get();
        if (prev != null && prev.isShowing()) {
            try {
                prev.dismiss();
            } catch (Throwable ignored) {
                // Activity may already be torn down.
            }
        }
        activeSheet = new WeakReference<>(null);
    }

    private static void showSettingsSheet(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        dismissSheet();

        int canvas = ChatSearchUi.color(activity, "rdt_ds_color_canvas");
        int tone1 = ChatSearchUi.color(activity, "rdt_ds_color_tone1");
        int tone2 = ChatSearchUi.color(activity, "rdt_ds_color_tone2");
        int tone5 = ChatSearchUi.color(activity, "rdt_ds_color_tone5");
        int accent = ChatSearchUi.accent(activity);

        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout sheet = new LinearLayout(activity);
        sheet.setOrientation(LinearLayout.VERTICAL);
        int padH = ChatSearchUi.dp(activity, 20);
        sheet.setPadding(padH, ChatSearchUi.dp(activity, 12), padH, ChatSearchUi.dp(activity, 24));

        GradientDrawable sheetBg = new GradientDrawable();
        float radius = ChatSearchUi.dp(activity, 20);
        sheetBg.setCornerRadii(new float[] {radius, radius, radius, radius, 0f, 0f, 0f, 0f});
        sheetBg.setColor(canvas);
        sheet.setBackground(sheetBg);

        // Drag handle
        View handle = new View(activity);
        GradientDrawable handleBg = new GradientDrawable();
        handleBg.setCornerRadius(ChatSearchUi.dp(activity, 2));
        handleBg.setColor(tone5);
        handle.setBackground(handleBg);
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(
            ChatSearchUi.dp(activity, 36), ChatSearchUi.dp(activity, 4)
        );
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handleLp.bottomMargin = ChatSearchUi.dp(activity, 16);
        sheet.addView(handle, handleLp);

        // Header row: icon + title + Done button
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams headerLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        headerLp.bottomMargin = ChatSearchUi.dp(activity, 16);

        ImageView headerIcon = new ImageView(activity);
        headerIcon.setImageResource(ChatSearchUi.icon(activity, "icon_incognito"));
        headerIcon.setColorFilter(accent);
        LinearLayout.LayoutParams hiLp = new LinearLayout.LayoutParams(
            ChatSearchUi.dp(activity, 22), ChatSearchUi.dp(activity, 22)
        );
        hiLp.rightMargin = ChatSearchUi.dp(activity, 10);
        header.addView(headerIcon, hiLp);

        TextView title = ChatSearchUi.text(activity, "Body.H4");
        title.setText(SignedOutEntry.stringId(activity, "settings_title"));
        title.setTextColor(tone1);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setTypeface(title.getTypeface(), Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView done = ChatSearchUi.text(activity, "Button");
        done.setText(SignedOutEntry.stringId(activity, "settings_close"));
        done.setTextColor(accent);
        done.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        done.setTypeface(done.getTypeface(), Typeface.BOLD);
        done.setPadding(ChatSearchUi.dp(activity, 8), ChatSearchUi.dp(activity, 4), 0, ChatSearchUi.dp(activity, 4));
        done.setOnClickListener(v -> dialog.dismiss());
        header.addView(done);
        sheet.addView(header, headerLp);

        // Section label
        TextView section = ChatSearchUi.text(activity, "Body.Small");
        section.setText(SignedOutEntry.stringId(activity, "settings_section"));
        section.setTextColor(tone2);
        section.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        section.setTypeface(section.getTypeface(), Typeface.BOLD);
        section.setAllCaps(true);
        LinearLayout.LayoutParams secLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        secLp.bottomMargin = ChatSearchUi.dp(activity, 10);
        sheet.addView(section, secLp);

        // Toggle row: Open mature posts signed out
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, ChatSearchUi.dp(activity, 8), 0, ChatSearchUi.dp(activity, 8));

        LinearLayout textCol = new LinearLayout(activity);
        textCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        colLp.rightMargin = ChatSearchUi.dp(activity, 12);

        TextView rowTitle = ChatSearchUi.text(activity, "Body");
        rowTitle.setText(SignedOutEntry.stringId(activity, "auto_mature_title"));
        rowTitle.setTextColor(tone1);
        rowTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        rowTitle.setTypeface(rowTitle.getTypeface(), Typeface.BOLD);
        textCol.addView(rowTitle);

        TextView rowSummary = ChatSearchUi.text(activity, "Body.Small");
        rowSummary.setText(SignedOutEntry.stringId(activity, "auto_mature_summary"));
        rowSummary.setTextColor(tone2);
        rowSummary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        LinearLayout.LayoutParams sumLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        sumLp.topMargin = ChatSearchUi.dp(activity, 3);
        textCol.addView(rowSummary, sumLp);
        row.addView(textCol, colLp);

        Switch toggle = new Switch(activity);
        toggle.setChecked(isAutoOpenMatureEnabled(activity));
        int[][] states = new int[][] {
            new int[] {android.R.attr.state_checked},
            new int[] {}
        };
        int trackOff = Color.argb(90, Color.red(tone2), Color.green(tone2), Color.blue(tone2));
        int trackOn = Color.argb(120, Color.red(accent), Color.green(accent), Color.blue(accent));
        toggle.setThumbTintList(new ColorStateList(states, new int[] {accent, canvas}));
        toggle.setTrackTintList(new ColorStateList(states, new int[] {trackOn, trackOff}));
        toggle.setOnCheckedChangeListener((btn, checked) -> setAutoOpenMatureEnabled(activity, checked));
        row.addView(toggle);
        row.setOnClickListener(v -> toggle.toggle());
        sheet.addView(row);

        dialog.setContentView(sheet);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            WindowManager.LayoutParams wlp = window.getAttributes();
            wlp.gravity = Gravity.BOTTOM;
            window.setAttributes(wlp);
        }
        dialog.setCanceledOnTouchOutside(true);
        activeSheet = new WeakReference<>(dialog);
        dialog.show();
    }
}
