package app.tweakbox.extension.reddit;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Log;
import android.view.View;

import kotlin.jvm.functions.Function0;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Says that an outside archive is not answering where a page has nothing without it (ADR 0021). Reddit's own error
 * states draw it: the patch hands their texts and button here while they are composed, and gets them back unchanged
 * unless the archive is why the page is empty.
 */
public final class ArchiveNotice {
    /** The archives cannot answer now, and the page has nothing to show without them. */
    static final class Outage extends Exception {
        Outage() { super("No archive answered"); }
    }

    enum State {
        /** Arctic Shift is silent and PullPush is not allowed yet, so it can be offered. */
        OFFER,
        /** Neither answers. */
        BOTH,
        /** Arctic Shift is silent, and PullPush answered without having this. */
        NOTHING
    }

    private static final class Notice {
        final State state;
        /** Rows are on screen above the error row, which then gets one line only. */
        final boolean below;

        Notice(State state, boolean below) {
            this.state = state;
            this.below = below;
        }
    }

    /** What the last read of each feed ended in. A feed whose last read did not fail on an archive has no entry. */
    private static final Map<String, Notice> FEEDS = Collections.synchronizedMap(
            new LinkedHashMap<String, Notice>(16, 0.75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<String, Notice> eldest) { return size() > 32; }
            });
    /** The feed each operation read last, which is the one a new screen shows. */
    private static final Map<String, String> LATEST = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<Object, String> SCREENS = Collections.synchronizedMap(new WeakHashMap<>());

    private static volatile String lostPost;
    private static volatile State lostState;
    private static WeakReference<Activity> postHost = new WeakReference<>(null);

    // Composition runs on the main thread, one error state at a time.
    private static Notice drawing, refreshing;
    private static Function0<Object> retry;

    private ArchiveNotice() {}

    static State state() {
        return !ArchiveSource.PULLPUSH.enabled() ? State.OFFER
                : ArchiveSource.PULLPUSH.working() ? State.NOTHING : State.BOTH;
    }

    static boolean outage(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) if (cause instanceof Outage) return true;
        return false;
    }

    private static String key(String op, String name) { return op + "/" + name.toLowerCase(Locale.ROOT); }

    /** A feed is being read: whatever was said about it no longer holds. */
    static void begin(String op, String name) {
        if (name == null) return;
        LATEST.put(op, key(op, name));
        FEEDS.remove(key(op, name));
    }

    /** The read failed. Only a page left empty by an archive gets a notice. */
    static void failed(String op, String name, boolean rowsShown, Throwable failure) {
        if (name == null || !outage(failure) && (rowsShown || !ActivityRecovery.Unavailable.complete(failure))) return;
        FEEDS.put(key(op, name), new Notice(state(), rowsShown));
    }

    // For tests.
    static State shown(String op, String name) {
        Notice notice = FEEDS.get(key(op, name));
        return notice == null ? null : notice.state;
    }

    static boolean quiet(String op, String name) { return FEEDS.get(key(op, name)).below; }

    static String lost() { return lostPost; }

    /** A post page is being read. What was said about another post must not show on this one. */
    static void opening(String id) {
        if (id != null && !id.equals(lostPost)) lostPost = null;
    }

    /**
     * The archives were asked for a post Reddit no longer serves. {@code unsure}: not every one of them answered. As
     * for lists, having nothing is the first archive's word to give, so a silent second one is no outage.
     */
    static void post(String id, boolean unsure) {
        if (unsure && !ArchiveSource.ARCTIC.working()) {
            lostState = state();
            lostPost = id;
        } else if (id.equals(lostPost)) {
            lostPost = null;
        }
    }

    // ---- Reddit's feed error state ---------------------------------------------------------------------------------

    /** Called first, with the feed's event callback, whose receiver is the feed's own view model. */
    public static void enter(Object events) {
        drawing = null;
        retry = null;
        try {
            drawing = of(screen(events));
        } catch (RuntimeException | LinkageError unknown) {
            Log.w("TweakboxArchive", "Archive notice unavailable (" + unknown.getClass().getSimpleName() + ")");
        }
    }

    /** The notice for a feed's view model, or null when its last read did not fail on an archive. */
    private static Notice of(Object screen) {
        String op = operation(feedType(screen));
        if (op == null) return null;
        String feed = SCREENS.get(screen);
        if (feed == null) {
            feed = LATEST.get(op);
            if (feed == null) return null;
            SCREENS.put(screen, feed);
        }
        return FEEDS.get(feed);
    }

    /** The feed whose refresh failed. Reddit is about to say so. */
    public static void refreshFailed(Object screen) {
        refreshing = null;
        try {
            refreshing = of(screen);
        } catch (RuntimeException | LinkageError unknown) {
            // Reddit's own message stays.
        }
    }

    /** The message for it. Reddit's blames Reddit, which is wrong when an archive is why. */
    public static int refreshMessage(int reddit) {
        Notice notice = refreshing;
        refreshing = null;
        Context context = notice == null ? null : AppContext.get();
        int ours = context == null ? 0 : context.getResources().getIdentifier("tweakbox_reddit_archive_notice_"
                + titleName(notice.state), "string", context.getPackageName());
        return ours == 0 ? reddit : ours;
    }

    /** Called above the title. Reddit's state starts at the feed's top edge, where the notice needs room. */
    public static void gap(Object composer) {
        if (drawing != null && !drawing.below) space(32, composer);
    }

    private static void space(int dp, Object composer) {
        RedditCompose.renderAndroidView(context -> new View(context) {
            @Override protected void onMeasure(int width, int height) {
                setMeasuredDimension(0, ChatSearchUi.dp(getContext(), dp));
            }
        }, view -> RedditCompose.unit(), composer);
    }

    static String operation(String feedType) {
        if (feedType == null) return null;
        switch (feedType) {
            case "SUBREDDIT": return ActivityRecovery.FEED;
            case "SUBMITTED_POSTS": return ActivityRecovery.POSTS;
            case "SUBMITTED_COMMENTS": return ProfileRecovery.COMMENTS;
            default: return null;
        }
    }

    public static String title(String reddit) {
        Notice notice = drawing;
        return notice == null ? reddit : notice.below ? text("more") : title(notice.state);
    }

    public static String message(String reddit) {
        Notice notice = drawing;
        return notice == null ? reddit : notice.below ? "" : message(notice.state);
    }

    @SuppressWarnings("unchecked")
    public static Object retry(Object reddit) {
        if (drawing == null) return reddit;
        final Function0<Object> again = (Function0<Object>) reddit;
        retry = again;
        return (Function0<Object>) () -> {
            Archive.probe();
            return again.invoke();
        };
    }

    /** Called after Reddit's button, inside the same column. */
    public static void offer(Object composer) {
        final Function0<Object> again = retry;
        Notice notice = drawing;
        drawing = null;
        retry = null;
        if (notice == null || again == null || notice.below || notice.state != State.OFFER) return;
        space(8, composer);
        button(text("use_pullpush"), RedditCompose.buttonLook("Secondary"), () -> {
            usePullPush();
            return again.invoke();
        }, composer);
    }

    private static void usePullPush() {
        ExtraFeatures.set(AppContext.get(), ExtraFeatures.PULLPUSH, true);
        Archive.probe();
    }

    // ---- Reddit's "Oops" page of a post ----------------------------------------------------------------------------

    public static String postMessage(String reddit) {
        return lostPost == null ? reddit : message(lostState);
    }

    /** Called after the message, inside Reddit's own layout. */
    public static void postActions(Object composer) {
        final String id = lostPost;
        if (id == null) return;
        // The buttons need the screen they leave. The view finds it, and is the gap under the text.
        RedditCompose.renderAndroidView(context -> {
            postHost = new WeakReference<>(SignedOutEntry.findActivity(context));
            return new View(context) {
                @Override protected void onMeasure(int width, int height) { setMeasuredDimension(0, ChatSearchUi.dp(context, 16)); }
            };
        }, view -> RedditCompose.unit(), composer);
        button(RecoveryInterceptor.label("archive_try_again"), RedditCompose.primaryLook(), () -> {
            Archive.probe();
            reopen(id);
            return RedditCompose.unit();
        }, composer);
        if (lostState != State.OFFER) return;
        space(8, composer);
        button(text("use_pullpush"), RedditCompose.buttonLook("Secondary"), () -> {
            usePullPush();
            reopen(id);
            return RedditCompose.unit();
        }, composer);
    }

    @SuppressWarnings("deprecation")
    private static void reopen(String id) {
        Activity activity = postHost.get();
        if (activity == null || activity.isFinishing()) return;
        try {
            activity.onBackPressed();
            activity.startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://www.reddit.com/comments/" + id.replaceFirst("^t3_", "") + "/"))
                    .setPackage(activity.getPackageName()));
        } catch (RuntimeException failed) {
            Log.w("TweakboxArchive", "Cannot open the post again (" + failed.getClass().getSimpleName() + ")");
        }
    }

    // ---- Texts -----------------------------------------------------------------------------------------------------

    private static String titleName(State state) { return state == State.BOTH ? "title_both" : "title"; }

    static String title(State state) { return text(titleName(state)); }

    static String message(State state) {
        return text(state == State.OFFER ? "offer" : state == State.BOTH ? "both" : "nothing");
    }

    private static String text(String name) { return RecoveryInterceptor.label("archive_notice_" + name); }

    private static void button(String label, Object look, Function0<Object> click, Object composer) {
        RedditCompose.renderButton((inner, flags) -> {
            RedditCompose.renderText(label, inner);
            return RedditCompose.unit();
        }, click, look, composer);
    }

    // ---- Patch-replaced bridges ------------------------------------------------------------------------------------

    /** The object a method reference such as {@code viewModel::onEvent} is bound to, or null for another callback. */
    static Object screen(Object events) { throw new AssertionError(); }

    /** The kind of feed a view model shows, or null for another object. */
    static String feedType(Object viewModel) { throw new AssertionError(); }
}
