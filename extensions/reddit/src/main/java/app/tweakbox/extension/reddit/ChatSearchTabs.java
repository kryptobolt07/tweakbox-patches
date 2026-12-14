package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ChatSearchUi.accent;
import static app.tweakbox.extension.reddit.ChatSearchUi.attribute;
import static app.tweakbox.extension.reddit.ChatSearchUi.color;
import static app.tweakbox.extension.reddit.ChatSearchUi.dp;
import static app.tweakbox.extension.reddit.ChatSearchUi.text;

import android.app.Activity;
import android.animation.ValueAnimator;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

final class ChatSearchTabs {
    static <T> void render(Activity activity, HorizontalScrollView tabScroller, LinearLayout tabStrip,
                           TextView singleTabHeading, List<T> tabs, T activeTab, boolean reveal,
                           Function<T, String> tabLabel, Consumer<T> selectTab) {
        if (tabs.size() <= 1) {
            tabScroller.setVisibility(View.GONE);
            singleTabHeading.setVisibility(View.VISIBLE);
            singleTabHeading.setText(tabs.isEmpty() ? "" : tabLabel.apply(tabs.get(0)));
            return;
        }
        singleTabHeading.setVisibility(View.GONE);
        tabScroller.setVisibility(View.VISIBLE);
        boolean reuse = tabStrip.getChildCount() == tabs.size();
        for (int i = 0; reuse && i < tabs.size(); i++) {
            reuse = tabStrip.getChildAt(i).getTag() == tabs.get(i);
        }
        if (!reuse) tabStrip.removeAllViews();

        tabScroller.setFillViewport(false);
        tabStrip.setPaddingRelative(dp(activity, 8), 0, dp(activity, 20), 0);

        int brand = accent(activity);
        int fg = color(activity, "rdt_body_text_color");
        int muted = color(activity, "rdt_meta_text_color");
        View selectedView = null;

        for (int i = 0; i < tabs.size(); i++) {
            T tab = tabs.get(i);
            TabItem item;
            if (reuse) {
                item = (TabItem) tabStrip.getChildAt(i);
            } else {
                item = new TabItem(activity);
                item.setTag(tab);
                item.setOnClickListener(v -> selectTab.accept(tab));
                tabStrip.addView(item, new LinearLayout.LayoutParams(-2, dp(activity, 48)));
            }
            boolean selected = tab == activeTab;
            item.update(tabLabel.apply(tab), selected, selected ? fg : muted, brand);
            if (selected) selectedView = item;
        }

        final View revealTarget = selectedView;
        if (reveal && revealTarget != null) {
            tabScroller.post(() -> {
                if (!tabStrip.isAttachedToWindow() || revealTarget.getParent() != tabStrip) return;
                int targetLeft = revealTarget.getLeft();
                int targetRight = revealTarget.getRight();
                int scrollX = tabScroller.getScrollX();
                int width = tabScroller.getWidth();
                if (width <= 0) return;
                if (targetLeft < scrollX) {
                    tabScroller.smoothScrollTo(Math.max(0, targetLeft - dp(activity, 16)), 0);
                } else if (targetRight > scrollX + width) {
                    tabScroller.smoothScrollTo(targetRight - width + dp(activity, 24), 0);
                }
            });
        }
    }

    private static final class TabItem extends LinearLayout {
        private final TextView label;
        private final View bar;
        private final GradientDrawable indicator = new GradientDrawable();
        private final int minimum;
        private final int extra;
        private ValueAnimator resize;

        TabItem(Activity activity) {
            super(activity);
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER_HORIZONTAL);
            int pad = dp(activity, 12);
            setPaddingRelative(pad, 0, pad, 0);
            setBackgroundResource(attribute(activity, android.R.attr.selectableItemBackground));
            minimum = dp(activity, 68);
            extra = dp(activity, 8);
            label = text(activity, "Body.Small");
            label.setTypeface(label.getTypeface(), Typeface.BOLD);
            label.setSingleLine(true);
            label.setHorizontallyScrolling(false);
            label.setPadding(0, 0, 0, 0);
            addView(label, new LayoutParams(-1, 0, 1));
            bar = new View(activity);
            indicator.setCornerRadius(dp(activity, 2));
            bar.setBackground(indicator);
            addView(bar, new LayoutParams(minimum, dp(activity, 3)));
        }

        void update(String title, boolean selected, int color, int brand) {
            setSelected(selected);
            label.setTextColor(color);
            indicator.setColor(selected ? brand : Color.TRANSPARENT);
            if (title.contentEquals(label.getText())) return;
            if (resize != null) resize.cancel();
            int suffix = title.lastIndexOf(" (");
            int base = (int) Math.ceil(label.getPaint().measureText(suffix < 0 ? title : title.substring(0, suffix)));
            int width = Math.max(minimum, base + extra);
            int end = width + (int) Math.ceil(label.getPaint().measureText(title)) - base;
            label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            label.setPaddingRelative((width - base) / 2, 0, 0, 0);
            label.setText(title);
            int start = bar.getLayoutParams().width;
            if (!isLaidOut() || !ValueAnimator.areAnimatorsEnabled() || start == end) {
                resizeTo(end);
                return;
            }
            resize = ValueAnimator.ofInt(start, end);
            resize.setDuration(160);
            resize.addUpdateListener(a -> resizeTo((int) a.getAnimatedValue()));
            resize.start();
        }

        private void resizeTo(int width) {
            bar.getLayoutParams().width = width;
            label.getLayoutParams().width = width;
            requestLayout();
        }
    }
}
