package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ChatSearchUi.accent;
import static app.tweakbox.extension.reddit.ChatSearchUi.attribute;
import static app.tweakbox.extension.reddit.ChatSearchUi.color;
import static app.tweakbox.extension.reddit.ChatSearchUi.dp;
import static app.tweakbox.extension.reddit.ChatSearchUi.icon;
import static app.tweakbox.extension.reddit.ChatSearchUi.text;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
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
import android.widget.ScrollView;
import android.widget.TextView;

import java.lang.ref.WeakReference;

/**
 * One Tweakbox entry on Reddit's settings screen for every installed patch. A patch that is not installed has no
 * strings in the app, and its section is left out.
 */
@SuppressWarnings("unused")
public final class TweakboxSettings {
    private static final String LOG_TAG = "Tweakbox";
    private static final String USER_SETTINGS_SCREEN =
            "com.reddit.screen.settings.usersettings.UserSettingsScreen";
    private static final String ENTRY_TAG = "tweakbox_settings_entry_button";
    private static final String PREFIX = "tweakbox_reddit_settings_";
    private static final String SIGNED_OUT = "tweakbox_reddit_signed_out_settings_section";
    private static final String CHAT = ChatSearchUi.PREFIX + "settings_section";

    private static WeakReference<Dialog> activeSheet = new WeakReference<>(null);

    private TweakboxSettings() {}

    /** Called by patch hook on {@code BaseScreen.onAttach(View)}. */
    public static void onScreenAttached(Object screen, View view) {
        if (screen == null || view == null) return;
        try {
            SignedOutSession.bindContext(view.getContext());
            if (USER_SETTINGS_SCREEN.equals(screen.getClass().getName())) attachButton(view);
        } catch (RuntimeException | LinkageError unavailable) {
            Log.w(LOG_TAG, "Could not add the settings entry", unavailable);
        }
    }

    /** Called by patch hook on {@code BaseScreen.onDetach(View)}. */
    public static void onScreenDetached(Object screen, View view) {
        if (screen == null) return;
        try {
            if (USER_SETTINGS_SCREEN.equals(screen.getClass().getName())) detachButton(view);
        } catch (RuntimeException | LinkageError unavailable) {
            Log.w(LOG_TAG, "Could not remove the settings entry", unavailable);
        }
    }

    private static boolean installed(Context context, String string) {
        return context.getResources().getIdentifier(string, "string", context.getPackageName()) != 0;
    }

    private static int string(Context context, String suffix) {
        return ChatSearchUi.resource(context, "string", PREFIX + suffix);
    }

    private static void attachButton(View screenRoot) {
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

        // Reddit's own Compose chip is only reachable when the signed-out patch connects it.
        View chip = installed(activity, SIGNED_OUT)
                ? SignedOutCompose.badge(activity, "settings_button", false) : button(activity);
        chip.setTag(ENTRY_TAG);
        chip.setOnClickListener(v -> {
            try {
                show(activity);
            } catch (RuntimeException | LinkageError unavailable) {
                Log.w(LOG_TAG, "Could not open Tweakbox settings", unavailable);
                dismissSheet();
            }
        });

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        lp.topMargin = SignedOutEntry.statusBarHeight(activity) + dp(activity, 10);
        lp.setMarginEnd(dp(activity, 12));
        try {
            content.addView(chip, lp);
        } catch (RuntimeException | LinkageError unavailable) {
            content.removeView(chip);
            throw unavailable;
        }
    }

    private static View button(Context context) {
        TextView view = text(context, "Body.Small");
        view.setText(string(context, "title"));
        view.setTextColor(color(context, "rdt_ds_color_tone1"));
        view.setTypeface(view.getTypeface(), Typeface.BOLD);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(dp(context, 36));
        view.setPaddingRelative(dp(context, 14), 0, dp(context, 14), 0);
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(context, 18));
        shape.setColor(color(context, "rdt_field_color"));
        view.setBackground(shape);
        view.setForeground(context.getDrawable(attribute(context, android.R.attr.selectableItemBackground)));
        view.setClipToOutline(true);
        return view;
    }

    private static void detachButton(View screenRoot) {
        dismissSheet();
        if (screenRoot == null) return;
        Activity activity = SignedOutEntry.findActivity(screenRoot.getContext());
        ViewGroup content = activity == null ? null : activity.findViewById(android.R.id.content);
        View existing = content == null ? null : content.findViewWithTag(ENTRY_TAG);
        if (existing != null) content.removeView(existing);
    }

    private static void dismissSheet() {
        Dialog previous = activeSheet.get();
        if (previous != null && previous.isShowing()) {
            try {
                previous.dismiss();
            } catch (RuntimeException ignored) {
                // Activity may already be torn down.
            }
        }
        activeSheet = new WeakReference<>(null);
    }

    private static void show(Activity activity) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        dismissSheet();
        int accent = accent(activity);

        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout sheet = new LinearLayout(activity);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(activity, 20), dp(activity, 12), dp(activity, 20), dp(activity, 24));

        View handle = new View(activity);
        GradientDrawable handleShape = new GradientDrawable();
        handleShape.setCornerRadius(dp(activity, 2));
        handleShape.setColor(color(activity, "rdt_ds_color_tone5"));
        handle.setBackground(handleShape);
        LinearLayout.LayoutParams handleParams = new LinearLayout.LayoutParams(dp(activity, 36), dp(activity, 4));
        handleParams.gravity = Gravity.CENTER_HORIZONTAL;
        handleParams.bottomMargin = dp(activity, 16);
        sheet.addView(handle, handleParams);

        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView headerIcon = new ImageView(activity);
        headerIcon.setImageResource(icon(activity, "icon_filter_24"));
        headerIcon.setColorFilter(accent);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(activity, 22), dp(activity, 22));
        iconParams.setMarginEnd(dp(activity, 10));
        header.addView(headerIcon, iconParams);

        TextView title = text(activity, "Body.H4");
        title.setText(string(activity, "title"));
        title.setTextColor(color(activity, "rdt_ds_color_tone1"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setTypeface(title.getTypeface(), Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView done = text(activity, "Button");
        done.setText(string(activity, "close"));
        done.setTextColor(accent);
        done.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        done.setTypeface(done.getTypeface(), Typeface.BOLD);
        done.setGravity(Gravity.CENTER);
        done.setMinHeight(dp(activity, 44));
        done.setPaddingRelative(dp(activity, 12), 0, 0, 0);
        done.setOnClickListener(v -> dialog.dismiss());
        header.addView(done);
        sheet.addView(header, new LinearLayout.LayoutParams(-1, -2));

        if (installed(activity, CHAT)) {
            section(activity, sheet, CHAT);
            ChatSettings chat = new ChatSettings(activity);
            sheet.addView(chat.view);
            dialog.setOnDismissListener(closed -> chat.close());
        }
        if (installed(activity, SIGNED_OUT)) {
            section(activity, sheet, SIGNED_OUT);
            sheet.addView(SignedOutCompose.settingsRow(activity));
            SignedOutCompose.inheritOwners(activity, dialog.getWindow().getDecorView());
        }

        ScrollView scroll = new ScrollView(activity);
        GradientDrawable shape = new GradientDrawable();
        float radius = dp(activity, 20);
        shape.setCornerRadii(new float[] {radius, radius, radius, radius, 0f, 0f, 0f, 0f});
        shape.setColor(color(activity, "rdt_ds_color_canvas"));
        scroll.setBackground(shape);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(sheet, new FrameLayout.LayoutParams(-1, -2));
        dialog.setContentView(scroll);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            WindowManager.LayoutParams params = window.getAttributes();
            params.gravity = Gravity.BOTTOM;
            window.setAttributes(params);
        }
        dialog.setCanceledOnTouchOutside(true);
        activeSheet = new WeakReference<>(dialog);
        dialog.show();
    }

    private static void section(Context context, LinearLayout sheet, String name) {
        TextView label = text(context, "Body.Small");
        label.setText(ChatSearchUi.resource(context, "string", name));
        label.setTextColor(color(context, "rdt_ds_color_tone2"));
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        label.setTypeface(label.getTypeface(), Typeface.BOLD);
        label.setAllCaps(true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(context, 16);
        params.bottomMargin = dp(context, 8);
        sheet.addView(label, params);
    }
}
