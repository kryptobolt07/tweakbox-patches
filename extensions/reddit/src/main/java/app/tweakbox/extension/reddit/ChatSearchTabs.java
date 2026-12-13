package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ChatSearchUi.accent;
import static app.tweakbox.extension.reddit.ChatSearchUi.attribute;
import static app.tweakbox.extension.reddit.ChatSearchUi.color;
import static app.tweakbox.extension.reddit.ChatSearchUi.dp;
import static app.tweakbox.extension.reddit.ChatSearchUi.text;

import android.app.Activity;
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
        tabStrip.removeAllViews();

        boolean equalFullWidth = tabs.size() <= 4;
        tabScroller.setFillViewport(equalFullWidth);
        tabStrip.setPaddingRelative(equalFullWidth ? 0 : dp(activity, 8), 0, equalFullWidth ? 0 : dp(activity, 20), 0);

        int brand = accent(activity);
        int fg = color(activity, "rdt_body_text_color");
        int muted = color(activity, "rdt_meta_text_color");
        int uniformMinWidth = dp(activity, 92);
        View selectedView = null;

        for (T tab : tabs) {
            boolean selected = tab == activeTab;
            LinearLayout item = new LinearLayout(activity);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            item.setMinimumHeight(dp(activity, 48));
            if (!equalFullWidth) item.setMinimumWidth(uniformMinWidth);
            item.setPaddingRelative(dp(activity, 12), 0, dp(activity, 12), 0);
            item.setBackgroundResource(attribute(activity, android.R.attr.selectableItemBackground));
            item.setSelected(selected);
            item.setOnClickListener(v -> selectTab.accept(tab));

            TextView label = text(activity, "Body.Small");
            label.setText(tabLabel.apply(tab));
            label.setTypeface(label.getTypeface(), Typeface.BOLD);
            label.setTextColor(selected ? fg : muted);
            label.setSingleLine(true);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            label.setPadding(0, 0, 0, 0);
            label.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, 0, 1);
            item.addView(label, lp);

            int textWidth = (int) Math.ceil(label.getPaint().measureText(label.getText().toString()));
            int barWidth = Math.max(dp(activity, 68), textWidth + dp(activity, 8));
            View underline = new View(activity) {
                @Override protected void onMeasure(int widthSpec, int heightSpec) {
                    setMeasuredDimension(resolveSize(barWidth, widthSpec), MeasureSpec.getSize(heightSpec));
                }
            };
            GradientDrawable barBg = new GradientDrawable();
            barBg.setCornerRadius(dp(activity, 2));
            barBg.setColor(selected ? brand : Color.TRANSPARENT);
            underline.setBackground(barBg);
            LinearLayout.LayoutParams bar = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(activity, 3));
            bar.gravity = Gravity.CENTER_HORIZONTAL;
            item.addView(underline, bar);

            LinearLayout.LayoutParams tabLp = equalFullWidth
                    ? new LinearLayout.LayoutParams(0, dp(activity, 48), 1f)
                    : new LinearLayout.LayoutParams(-2, dp(activity, 48));
            tabStrip.addView(item, tabLp);
            if (selected) selectedView = item;
        }

        final View revealTarget = selectedView;
        if (reveal && revealTarget != null && !equalFullWidth) {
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
}
