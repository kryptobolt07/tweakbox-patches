package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ChatSearchUi.color;
import static app.tweakbox.extension.reddit.ChatSearchUi.dp;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/**
 * The whole page below Reddit's top bar: who, what to do, Reddit's options and what the chat shared. It scrolls as
 * one column; the sections inside only turn sideways (contract I04).
 */
final class ChatDetailsPage extends ScrollView implements ChatDetails.Block {
    private final ChatDetailsHeader header;
    private final ChatDetailsActions actions;
    private final ChatDetailsOptions options;
    private final ChatDetailsShared shared;

    ChatDetailsPage(Context context) {
        super(context);
        setVerticalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(0, 0, 0, dp(context, 24));
        header = new ChatDetailsHeader(context);
        column.addView(header, new LinearLayout.LayoutParams(-1, -2));
        actions = new ChatDetailsActions(context);
        column.addView(actions, new LinearLayout.LayoutParams(-1, -2));
        column.addView(divider(context), new LinearLayout.LayoutParams(-1, Math.max(1, dp(context, 1) / 2)));
        options = new ChatDetailsOptions(context);
        column.addView(options, new LinearLayout.LayoutParams(-1, -2));
        column.addView(divider(context), new LinearLayout.LayoutParams(-1, Math.max(1, dp(context, 1) / 2)));
        shared = new ChatDetailsShared(context);
        LinearLayout.LayoutParams sharedParams = new LinearLayout.LayoutParams(-1, -2);
        sharedParams.topMargin = dp(context, 8);
        column.addView(shared, sharedParams);
        addView(column, new FrameLayout.LayoutParams(-1, -2));
    }

    private static View divider(Context context) {
        View line = new View(context);
        line.setBackgroundColor(color(context, "rdt_line_color"));
        return line;
    }

    @Override public void bind(ChatDetails.Target target) {
        setVisibility(target == null ? GONE : VISIBLE);
        if (target == null) return;
        header.bind(target);
        actions.bind(target);
        options.bind(target);
        // Sections and Search run on search's saved messages, so they leave with it.
        shared.bind(ExtraFeatures.search() ? target : null);
    }
}
