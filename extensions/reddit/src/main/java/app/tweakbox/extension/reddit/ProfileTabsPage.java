package app.tweakbox.extension.reddit;

import android.app.Activity;
import android.widget.LinearLayout;

/** Extra features › Profile and Search tabs: search behavior plus per-audience tab order and visibility. */
final class ProfileTabsPage {
    private ProfileTabsPage() {}

    static void fill(SettingsPage page, LinearLayout column) {
        final Activity activity = page.activity;
        page.section(column, SettingsPage.string(activity, "tabs_search_section"));
        column.addView(page.toggle("keep_search_tab", ExtraFeatures.KEEP_SEARCH_TAB));
        column.addView(page.toggle("empty_search", ExtraFeatures.EMPTY_SEARCH));

        final String owner = PersonalLists.owner();
        if (owner == null) {
            page.section(column, SettingsPage.string(activity, "list_unavailable"));
            return;
        }
        page.section(column, SettingsPage.string(activity, "tabs_self_section"));
        new ProfileOrderEditor(page, column, activity, owner, true);
        page.section(column, SettingsPage.string(activity, "tabs_others_section"));
        new ProfileOrderEditor(page, column, activity, owner, false);
    }
}
