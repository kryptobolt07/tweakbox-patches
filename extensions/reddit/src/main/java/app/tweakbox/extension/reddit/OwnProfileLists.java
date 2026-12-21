package app.tweakbox.extension.reddit;

import android.content.Context;
import android.os.Bundle;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Adds native own-profile tabs for Hidden, Upvoted, and Downvoted, each backed by Reddit's
 * {@code HistoryFeedScreen} pinned to a fixed sort without mutating shared preferences. Also adds Reddit's own
 * History tab for accounts whose server settings leave it out.
 */
public final class OwnProfileLists {
    public static final String KEY_HIDDEN = "hidden_index";
    public static final String KEY_UPVOTED = "upvoted_index";
    public static final String KEY_DOWNVOTED = "downvoted_index";

    public static final String PANE_HIDDEN = "profile_hidden";
    public static final String PANE_UPVOTED = "profile_upvoted";
    public static final String PANE_DOWNVOTED = "profile_downvoted";

    private static final String PANE_HISTORY = "profile_history";

    public static final String ARG_SORT = "tweakbox_history_sort";
    /** Marks the History page as opened by the profile's own tab, whatever Reddit's server flag says. */
    static final String ARG_TAB = "tweakbox_history_tab";

    private static final String TAG = "Tweakbox";
    private static final String LABEL_PREFIX = "tweakbox_reddit_settings_";

    private static final Map<Object, String> SORT_PROVIDERS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Object, String> DATA_SOURCES =
            Collections.synchronizedMap(new WeakHashMap<>());

    /** Data sources of History pages opened by the profile's own tab. */
    private static final Set<Object> TAB_SOURCES =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private OwnProfileLists() {}

    private static String paneName(Object tab) { return null; }
    public static void arrangeTabs(List<Object> list, boolean own) {
        try {
            final String owner = PersonalLists.owner();
            if (list == null || owner == null || SignedOutEntry.isLoggedOut()) return;
            final boolean custom = PersonalListOptions.custom(owner, own);
            if (!own && !custom) return;
            final List<String> order = PersonalListOptions.tabs(owner, own);
            if (own) {
                final boolean supplied = addHistory(list, OwnProfileLists::paneName,
                        PersonalListOptions.active(owner, PersonalLists.HISTORY), OwnProfileLists::historyTab);
                PersonalListOptions.setNativeHistory(owner, supplied);
            }
            if (own) for (String key : profileTabKeys(order)) {
                if (KEY_HIDDEN.equals(key)) {
                    addIfEnabled(list, KEY_HIDDEN, "search_hidden", "Hidden", PANE_HIDDEN);
                } else if (KEY_UPVOTED.equals(key)) {
                    addIfEnabled(list, KEY_UPVOTED, "search_upvoted", "Upvoted", PANE_UPVOTED);
                } else if (KEY_DOWNVOTED.equals(key)) {
                    addIfEnabled(list, KEY_DOWNVOTED, "search_downvoted", "Downvoted", PANE_DOWNVOTED);
                }
            }
            if (custom) {
                final Set<String> hidden = PersonalListOptions.hiddenTabs(owner, own);
                filterHidden(list, hidden, tab -> ProfileTabOrder.profileKey(paneName(tab)));
                ProfileTabOrder.arrange(list, order, tab -> ProfileTabOrder.profileKey(paneName(tab)));
            }
        } catch (RuntimeException | LinkageError failure) {
            Log.w(TAG, "Failed to arrange profile tabs", failure);
        }
    }

    /** Adds Reddit's History tab before About when it is wanted and missing. True when Reddit supplied it itself. */
    static <T> boolean addHistory(List<T> list, Function<T, String> pane, boolean wanted, Supplier<T> tab) {
        for (T item : list) if (PANE_HISTORY.equals(pane.apply(item))) return true;
        final T history = wanted ? tab.get() : null;
        if (history != null) list.add(Math.max(0, list.size() - 1), history);
        return false;
    }

    static List<String> profileTabKeys(List<String> order) {
        if (order == null || order.isEmpty()) return Collections.emptyList();
        final List<String> result = new ArrayList<>(3);
        for (String key : order) {
            if ((KEY_HIDDEN.equals(key) || KEY_UPVOTED.equals(key) || KEY_DOWNVOTED.equals(key))
                    && !result.contains(key)) {
                result.add(key);
            }
        }
        return result;
    }

    static <T> boolean filterHidden(List<T> list, Set<String> hidden, Function<T, String> key) {
        if (list == null || hidden == null || hidden.isEmpty()) return false;
        final List<T> kept = new ArrayList<>(list.size());
        for (T item : list) {
            final String k = key.apply(item);
            if (k == null || !hidden.contains(k)) kept.add(item);
        }
        if (kept.isEmpty() || kept.size() == list.size()) return false;
        list.clear();
        list.addAll(kept);
        return true;
    }

    private static void addIfEnabled(
            List<Object> list,
            String optionKey,
            String labelSuffix,
            String fallbackLabel,
            String paneName
    ) {
        if (!PersonalListOptions.active(optionKey)) return;
        final Object tab = newTab(label(labelSuffix, fallbackLabel), paneName);
        if (tab != null) list.add(Math.max(0, list.size() - 1), tab);
    }

    public static String sortForPane(String paneName) {
        if (PANE_HIDDEN.equals(paneName)) return "HIDDEN";
        if (PANE_UPVOTED.equals(paneName)) return "UPVOTED";
        if (PANE_DOWNVOTED.equals(paneName)) return "DOWNVOTED";
        return null;
    }

    /**
     * Creates the History page of an own-profile tab: pinned for a list of ours, or marked as a tab for History itself.
     * Reddit's page asks its server flag instead, and with that off draws the toolbar it has when opened on its own.
     */
    public static Object createPinnedScreen(String paneName) {
        try {
            final String sortName = sortForPane(paneName);
            if (sortName == null && !PANE_HISTORY.equals(paneName)) return null;
            final Bundle args = new Bundle();
            if (sortName != null) args.putString(ARG_SORT, sortName);
            else args.putBoolean(ARG_TAB, true);
            return newHistoryScreen(args);
        } catch (RuntimeException | LinkageError failure) {
            Log.w(TAG, "Failed to create pinned profile tab screen", failure);
            return null;
        }
    }

    public static String pinnedSortOfScreen(Object screen) {
        if (screen == null) return null;
        try {
            final Bundle args = screenArgs(screen);
            return args == null ? null : args.getString(ARG_SORT);
        } catch (RuntimeException | LinkageError failure) {
            return null;
        }
    }

    public static boolean isPinnedScreen(Object screen) {
        return pinnedSortOfScreen(screen) != null;
    }

    private static boolean isTabScreen(Object screen) {
        try {
            final Bundle args = screen == null ? null : screenArgs(screen);
            return args != null && args.getBoolean(ARG_TAB);
        } catch (RuntimeException | LinkageError failure) {
            return false;
        }
    }

    /** True for a History page inside a profile, which has no toolbar of its own. */
    public static boolean isTab(Object screen) {
        return isPinnedScreen(screen) || isTabScreen(screen);
    }

    /** Whether History's rows start as in Reddit's own tab: a menu beside the buttons, then its privacy note. */
    public static boolean startsAsTab(Object dataSource) {
        return TAB_SOURCES.contains(dataSource) || tabFlag(dataSource);
    }

    public static void bindSortProvider(Object screen, Object sortProvider) {
        try {
            bindSortProviderWithSort(sortProvider, pinnedSortOfScreen(screen));
        } catch (RuntimeException | LinkageError failure) {
            Log.w(TAG, "Failed to bind pinned sort provider", failure);
        }
    }

    public static Object overrideSortState(Object sortProvider) {
        final String sortName = sortOfProvider(sortProvider);
        if (sortName == null) return null;
        try {
            return makeSortState(sortName);
        } catch (RuntimeException | LinkageError failure) {
            Log.w(TAG, "Failed to build pinned sort state", failure);
            return null;
        }
    }

    public static void bindDataSource(Object screen, Object dataSource) {
        try {
            bindDataSourceWithSort(dataSource, pinnedSortOfScreen(screen));
            if (dataSource != null && isTabScreen(screen)) TAB_SOURCES.add(dataSource);
        } catch (RuntimeException | LinkageError failure) {
            Log.w(TAG, "Failed to bind pinned data source", failure);
        }
    }

    public static boolean isPinnedDataSource(Object dataSource) {
        return dataSource != null && DATA_SOURCES.containsKey(dataSource);
    }

    static String pinnedSortOfDataSource(Object dataSource) {
        return dataSource == null ? null : DATA_SOURCES.get(dataSource);
    }

    /** Pinned tabs keep Reddit's sort header when Extra post filters is on: its tap opens the filter sheet. */
    public static boolean skipsHeaders(Object dataSource) {
        return isPinnedDataSource(dataSource) && !FilterPills.enabled();
    }

    public static boolean skipsHeadersOnScreen(Object screen) {
        return isPinnedScreen(screen) && !FilterPills.enabled();
    }

    /**
     * Number of non-post header elements a pinned screen keeps (0 when headers are hidden, 1 when the Feed Options
     * pill header is shown without the History visibility banner), 2 for our History tab, or -1 for Reddit's own page.
     */
    public static int expectedHeaderCount(Object screen) {
        if (isTabScreen(screen)) return 2;
        if (!isPinnedScreen(screen)) return -1;
        return FilterPills.enabled() ? 1 : 0;
    }

    static void bindSortProviderWithSort(Object sortProvider, String sortName) {
        if (sortProvider != null && sortName != null) {
            SORT_PROVIDERS.put(sortProvider, sortName);
        }
    }

    static String sortOfProvider(Object sortProvider) {
        return sortProvider == null ? null : SORT_PROVIDERS.get(sortProvider);
    }

    static boolean isPinnedSortProvider(Object sortProvider) {
        return sortOfProvider(sortProvider) != null;
    }

    static void bindDataSourceWithSort(Object dataSource, String sortName) {
        if (dataSource != null && sortName != null) {
            DATA_SOURCES.put(dataSource, sortName);
        }
    }

    static void clearBindingsForTest() {
        SORT_PROVIDERS.clear();
        DATA_SOURCES.clear();
    }

    private static String label(String suffix, String fallback) {
        final Context context = AppContext.get();
        if (context == null) return fallback;
        final int id = context.getResources().getIdentifier(
                LABEL_PREFIX + suffix, "string", context.getPackageName());
        return id == 0 ? fallback : context.getString(id);
    }

    private static Object newTab(String label, String paneName) {
        return null;
    }

    /** Reddit's own History tab. Its pager opens the History screen for it whether or not the server offers it. */
    private static Object historyTab() {
        return null;
    }

    /** Reddit's server flag for the History tab. */
    private static boolean tabFlag(Object dataSource) {
        return false;
    }

    private static Object newHistoryScreen(Bundle args) {
        return null;
    }

    private static Bundle screenArgs(Object screen) {
        return null;
    }

    private static Object makeSortState(String sortName) {
        return null;
    }
}
