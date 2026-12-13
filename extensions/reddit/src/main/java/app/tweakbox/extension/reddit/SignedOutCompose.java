package app.tweakbox.extension.reddit;

import android.app.Activity;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import kotlin.jvm.functions.Function1;
import kotlin.jvm.functions.Function2;

/** Patch-time bindings to the installed Reddit UI runtime. No navigation or data loading. */
final class SignedOutCompose {
    private SignedOutCompose() {}

    static View badge(Activity activity, String key, boolean brand) {
        String text = activity.getString(SignedOutEntry.stringId(activity, key));
        FrameLayout target = new FrameLayout(activity);
        target.setMinimumHeight(ChatSearchUi.dp(activity, 44));
        target.setContentDescription(text);
        View view = create(activity);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        content(view, (composer, flags) -> {
            renderBadge(text, brand, composer);
            return unit();
        });
        target.addView(view, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        return target;
    }

    // Dialog windows do not inherit the Activity's tree owners.
    static void inheritOwners(Activity activity, View root) {
        View decor = activity.getWindow().getDecorView();
        for (String key : new String[]{"view_tree_lifecycle_owner", "view_tree_saved_state_registry_owner",
                "view_tree_view_model_store_owner", "view_tree_on_back_pressed_dispatcher_owner"}) {
            int id = ChatSearchUi.resource(activity, "id", key);
            root.setTag(id, decor.getTag(id));
        }
    }

    static View settingsRow(Activity activity) {
        View view = create(activity);
        Function2<Object, Integer, Object> label = (composer, flags) -> {
            renderLabel(SignedOutSettings::label, ignored -> unit(), composer);
            return unit();
        };
        bindRow(view, label, SignedOutSettings.isAutoOpenMatureEnabled(activity));
        return view;
    }

    private static void bindRow(View view, Function2<Object, Integer, Object> label, boolean checked) {
        Function1<Boolean, Object> change = value -> {
            if (view.isAttachedToWindow() && value != SignedOutSettings.isAutoOpenMatureEnabled(view.getContext())) {
                SignedOutSettings.setAutoOpenMatureEnabled(view.getContext(), value);
                bindRow(view, label, value);
            }
            return unit();
        };
        content(view, (composer, flags) -> {
            renderRow(label, checked, change, composer);
            return unit();
        });
    }

    static Object unit() { throw new AssertionError(); }
    static View create(Context context) { throw new AssertionError(); }
    static void content(View host, Function2<Object, Integer, Object> slot) { throw new AssertionError(); }
    private static void renderBadge(String text, boolean brand, Object composer) { throw new AssertionError(); }
    private static void renderRow(Function2<Object, Integer, Object> title, boolean checked,
            Function1<Boolean, Object> change, Object composer) { throw new AssertionError(); }
    private static void renderLabel(Function1<Context, View> factory, Function1<View, Object> update,
            Object composer) { throw new AssertionError(); }
}
