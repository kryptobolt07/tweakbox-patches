package app.tweakbox.extension.reddit;

import android.view.View;
import android.widget.LinearLayout;

/**
 * The feature areas listed on the first "Extra features" page. An area appears only when its patch is installed,
 * and each opens a page with that area's switches.
 */
final class SettingsCategories {
    private static final String CHAT = ChatSearchUi.PREFIX + "settings_section";
    private static final String RECOVERY = "tweakbox_reddit_recovery_settings_section";
    private static final String SIGNED_OUT = "tweakbox_reddit_signed_out_settings_section";
    private static final String BLOCKED = "tweakbox_reddit_blocked_settings_section";
    private static final String DOCK = "tweakbox_reddit_dock_settings_section";
    private static final String UPDATES = "tweakbox_reddit_updates_settings_section";

    private SettingsCategories() {}

    static void fillMain(SettingsPage page, LinearLayout list) {
        add(page, list, SettingsPage.installed(page.activity, CHAT) ? CHAT : ChatSpeedSettings.MARKER, "page_chats", "icon_chat", SettingsCategories::chats);
        add(page, list, RECOVERY, "page_recovery", "icon_hide", SettingsCategories::recovery);
        add(page, list, SIGNED_OUT, "page_signed_out", "icon_incognito", SettingsCategories::signedOut);
        add(page, list, BLOCKED, "page_blocked", "icon_block", SettingsCategories::blocked);
        add(page, list, DOCK, "page_dock", "icon_menu", DockPage::fill);
        add(page, list, UPDATES, "page_updates", "icon_download", SettingsCategories::updates);
    }

    private static void add(SettingsPage page, LinearLayout list, String marker, String name, String icon,
                            SettingsPage.Content content) {
        if (!SettingsPage.installed(page.activity, marker)) return;
        String title = page.activity.getString(SettingsPage.string(page.activity, name));
        list.addView(page.navigation(title, icon, content), new LinearLayout.LayoutParams(-1, -2));
    }

    private static void chats(SettingsPage page, LinearLayout list) {
        if (SettingsPage.installed(page.activity, ChatSpeedSettings.MARKER)) ChatSpeedSettings.fill(page, list);
        if (!SettingsPage.installed(page.activity, CHAT)) return;
        if (SettingsPage.installed(page.activity, ChatSpeedSettings.MARKER)) page.section(list, SettingsPage.string(page.activity, "chat_search"));
        list.addView(page.toggle("chat_search", ExtraFeatures.SEARCH));
        list.addView(page.toggle("reddit_slide", ExtraFeatures.REDDIT_SLIDE));
        page.section(list, SettingsPage.string(page.activity, "history_section"));
        ChatSettings history = new ChatSettings(page.activity);
        page.onFinish(history::close);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMarginStart(ChatSearchUi.dp(page.activity, 16));
        params.setMarginEnd(ChatSearchUi.dp(page.activity, 16));
        list.addView(history.view, params);
    }

    private static void recovery(SettingsPage page, LinearLayout list) {
        list.addView(page.toggle("recover_profiles", ExtraFeatures.RECOVER_PROFILES));
        list.addView(page.toggle("recover_threads", ExtraFeatures.RECOVER_THREADS));
        list.addView(page.toggle("archive", ExtraFeatures.ARCHIVE));
        list.addView(page.toggle("recover_communities", ExtraFeatures.COMMUNITIES));
        list.addView(page.toggle("recovery_shapes", ExtraFeatures.SHAPES));
    }

    private static void signedOut(SettingsPage page, LinearLayout list) {
        View row = SignedOutCompose.settingsRow(page.activity);
        list.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    private static void blocked(SettingsPage page, LinearLayout list) {
        list.addView(page.toggle("open_blocked", ExtraFeatures.OPEN_BLOCKED));
    }

    private static void updates(SettingsPage page, LinearLayout list) {
        list.addView(page.toggle("hide_update_prompt", ExtraFeatures.HIDE_UPDATE_PROMPT));
    }
}
