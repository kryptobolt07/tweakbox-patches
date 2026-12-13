package app.tweakbox.extension.reddit;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Session probe, link readers and the floating status pill for viewing Reddit posts signed out
 * inside Reddit's own native {@code PostDetailPagerScreen}. The manual three-dot entry point has
 * been removed: mature posts are routed automatically by {@link SignedOutSession}.
 */
@SuppressWarnings("unused")
public final class SignedOutEntry {
    private static final String STRING_PREFIX = "tweakbox_reddit_signed_out_";
    private static final String BADGE_TAG = "tweakbox_signed_out_badge";

    private static final AtomicReference<Object> FEED_SESSION = new AtomicReference<>();
    private static final AtomicReference<View> BADGE_VIEW = new AtomicReference<>();
    private static volatile boolean lastKnownLoggedOut;

    private SignedOutEntry() {}

    static int stringId(Context context, String suffix) {
        return ChatSearchUi.resource(context, "string", STRING_PREFIX + suffix);
    }

    /** Observes the active Session from Reddit's OAuth header helper so logged-out state is always current. */
    public static void observeSession(Object session) {
        if (session == null) return;
        FEED_SESSION.set(session);
        try {
            lastKnownLoggedOut = isSessionLoggedOut(session);
        } catch (Throwable ignored) {
            // Keep prior logged-out state if probe fails.
        }
    }

    /** True when the active Reddit session is known to be logged out / Anonymous Browsing. */
    static boolean isLoggedOut() {
        Object session = FEED_SESSION.get();
        if (session != null) {
            try {
                boolean loggedOut = isSessionLoggedOut(session);
                lastKnownLoggedOut = loggedOut;
                return loggedOut;
            } catch (Throwable ignored) {
                // Fall back to cached flag.
            }
        }
        return lastKnownLoggedOut;
    }

    /** Attaches a compact, dismissible native-themed "Signed-out view" pill onto the Activity content root. */
    static void attachBadge(View screenRoot) {
        if (screenRoot == null) return;
        Activity activity = findActivity(screenRoot.getContext());
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        ViewGroup content = activity.findViewById(android.R.id.content);
        if (content == null) return;
        View existing = content.findViewWithTag(BADGE_TAG);
        if (existing != null) {
            BADGE_VIEW.set(existing);
            existing.setVisibility(View.VISIBLE);
            existing.bringToFront();
            return;
        }

        int padH = ChatSearchUi.dp(activity, 12);
        int padV = ChatSearchUi.dp(activity, 6);
        int iconSize = ChatSearchUi.dp(activity, 16);

        LinearLayout pill = new LinearLayout(activity);
        pill.setTag(BADGE_TAG);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(padH, padV, padH, padV);
        pill.setElevation(ChatSearchUi.dp(activity, 8));

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(ChatSearchUi.dp(activity, 18));
        bg.setColor(ChatSearchUi.accent(activity));
        pill.setBackground(bg);

        ImageView icon = new ImageView(activity);
        icon.setImageResource(ChatSearchUi.icon(activity, "icon_incognito"));
        icon.setColorFilter(0xFFFFFFFF);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(iconSize, iconSize);
        iconLp.rightMargin = ChatSearchUi.dp(activity, 6);
        pill.addView(icon, iconLp);

        TextView label = ChatSearchUi.text(activity, "Body.Small");
        label.setText(stringId(activity, "badge"));
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        label.setTypeface(label.getTypeface(), Typeface.BOLD);
        label.setTextColor(0xFFFFFFFF);
        pill.addView(label);

        pill.setContentDescription(activity.getString(stringId(activity, "badge")));
        pill.setOnClickListener(v -> v.setVisibility(View.GONE));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP | Gravity.CENTER_HORIZONTAL
        );
        lp.topMargin = statusBarHeight(activity) + ChatSearchUi.dp(activity, 56);
        content.addView(pill, lp);
        BADGE_VIEW.set(pill);

        // Safety net for transitions/pops where the screen lifecycle hook is missed.
        screenRoot.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {}

            @Override
            public void onViewDetachedFromWindow(View v) {
                v.removeOnAttachStateChangeListener(this);
                if (BADGE_VIEW.get() == pill) hideBadge();
            }
        });
    }

    /** Removes the pill regardless of which Context attached it (used when leaving the screen). */
    static void hideBadge() {
        View pill = BADGE_VIEW.getAndSet(null);
        if (pill == null) return;
        ViewParent parent = pill.getParent();
        if (parent instanceof ViewGroup) {
            ((ViewGroup) parent).removeView(pill);
        } else {
            pill.setVisibility(View.GONE);
        }
    }

    /** Removes the floating "Signed-out view" pill when leaving the signed-out Post Detail screen. */
    static void detachBadge(View screenRoot) {
        if (screenRoot == null) return;
        Activity activity = findActivity(screenRoot.getContext());
        if (activity == null) return;
        ViewGroup content = activity.findViewById(android.R.id.content);
        if (content == null) return;
        View existing = content.findViewWithTag(BADGE_TAG);
        if (existing != null) {
            content.removeView(existing);
        }
        BADGE_VIEW.set(null);
    }

    static int statusBarHeight(Context ctx) {
        int id = ctx.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id != 0 ? ctx.getResources().getDimensionPixelSize(id) : ChatSearchUi.dp(ctx, 28);
    }

    static Activity findActivity(Context ctx) {
        while (ctx instanceof ContextWrapper) {
            if (ctx instanceof Activity) return (Activity) ctx;
            ctx = ((ContextWrapper) ctx).getBaseContext();
        }
        return null;
    }

    // --- Patch-replaced bridge stubs (wired by SignedOutPatch.kt) ---

    private static boolean isSessionLoggedOut(Object session) { throw new IllegalStateException(); }
    static boolean isLinkPromoted(Object link) { throw new IllegalStateException(); }
    static boolean isLinkOver18(Object link) { throw new IllegalStateException(); }
}
