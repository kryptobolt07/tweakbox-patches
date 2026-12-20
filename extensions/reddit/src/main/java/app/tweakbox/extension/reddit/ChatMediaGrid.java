package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ChatSearchUi.*;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.Function;
import java.util.function.LongFunction;

/** A recycled masonry block. Only the picture flexes when adjacent columns need levelling. */
final class ChatMediaGrid extends ViewGroup {
    private final Object session;
    private final ChatSearchRows.Callback callback;
    private final LongFunction<String> date;
    private final Function<ChatSearchIndex.Message, CharSequence> author;
    private final Function<ChatSearchIndex.Message, String> portrait;
    private final int gap, minWide, details, quality;
    private final int[] heights = new int[ChatMediaRows.BATCH], tops = new int[ChatMediaRows.BATCH];
    private final int[] infoHeights = new int[ChatMediaRows.BATCH];
    private final boolean[] first = new boolean[ChatMediaRows.BATCH];
    private int count;
    private boolean wide, level;

    ChatMediaGrid(Context context, Object session, ChatSearchRows.Callback callback,
                  LongFunction<String> date, Function<ChatSearchIndex.Message, CharSequence> author,
                  Function<ChatSearchIndex.Message, String> portrait) {
        super(context);
        this.session = session;
        this.callback = callback;
        this.date = date;
        this.author = author;
        this.portrait = portrait;
        gap = dp(context, ChatMediaRows.GAP_DP);
        minWide = dp(context, ChatMediaRows.MIN_WIDE_DP);
        details = ChatPreferences.media(context, ChatPreferences.MEDIA_DETAILS);
        quality = ChatPreferences.media(context, ChatPreferences.MEDIA_QUALITY);
        setPaddingRelative(dp(context, 16), 0, dp(context, 16), 0);
    }

    void bind(ChatMediaRows.Row<ChatSearchIndex.Match> row) {
        count = row == null ? 0 : row.cells.size();
        wide = row != null && row.wide;
        level = row != null && row.level;
        int size = dp(getContext(), ChatMediaRows.previewDp(quality, wide));
        while (getChildCount() < count) addView(new Card(getContext()));
        for (int i = 0; i < getChildCount(); i++) {
            Card card = (Card) getChildAt(i);
            if (i < count) card.bind(row.cells.get(i), size);
            else card.clear();
        }
        requestLayout();
    }

    private static int exact(int px) { return MeasureSpec.makeMeasureSpec(px, MeasureSpec.EXACTLY); }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int inner = Math.max(1, width - getPaddingLeft() - getPaddingRight());
        int w = wide ? inner : ChatMediaRows.size(inner, gap);
        for (int i = 0; i < count; i++) {
            Card card = (Card) getChildAt(i);
            card.info.measure(exact(w), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            card.resolveMediaSize();
            infoHeights[i] = card.info.getMeasuredHeight();
            heights[i] = infoHeights[i] + (wide
                    ? ChatMediaRows.wideHeight(w, minWide, card.mw, card.mh)
                    : ChatMediaRows.height(w, card.mw, card.mh));
        }
        int height = ChatMediaRows.arrange(heights, tops, first, count, gap, level, infoHeights);
        for (int i = 0; i < count; i++) {
            Card card = (Card) getChildAt(i);
            int h = Math.max(1, heights[i] - infoHeights[i]);
            card.photo.getLayoutParams().height = h;
            card.image.setScaleType(card.sticker || ChatMediaRows.fitInside(w, h, card.mw, card.mh)
                    ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
            card.measure(exact(w), exact(heights[i]));
        }
        setMeasuredDimension(width, height);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        for (int i = 0; i < count; i++) {
            View card = getChildAt(i);
            int w = card.getMeasuredWidth();
            int x = first[i] != (getLayoutDirection() == LAYOUT_DIRECTION_RTL)
                    ? getPaddingLeft() : getWidth() - getPaddingRight() - w;
            card.layout(x, tops[i], x + w, tops[i] + heights[i]);
        }
    }

    private final class Card extends LinearLayout {
        final FrameLayout photo;
        final LinearLayout info;
        final ChatSkeletons.MediaImageView image;
        final GradientDrawable surface, border = new GradientDrawable();
        final TextView badge, stamp;
        ChatAvatarView avatar;
        TextView name, message;
        ChatSearchIndex.Match match;
        String boundUrl, boundAvatar;
        int mw, mh;
        boolean sticker;

        Card(Context c) {
            super(c);
            setOrientation(VERTICAL);
            setForeground(c.getDrawable(attribute(c, android.R.attr.selectableItemBackground)));
            setOnClickListener(v -> { if (match != null) callback.onMediaClick(match); });
            if (Diagnostics.RECORDING) Diagnostics.watch(this, "results.media");
            photo = new FrameLayout(c);
            surface = ChatPeople.createMediaSkeleton(c, 12);
            border.setCornerRadius(dp(c, 12));
            border.setStroke(Math.max(1, dp(c, 1) / 2), color(c, "rdt_line_color"));
            View shimmer = ChatSkeletons.shimmerSurface(c, 12);
            photo.addView(shimmer, -1, -1);
            image = new ChatSkeletons.MediaImageView(c);
            image.attachShimmer(shimmer);
            image.setOnDrawableLoaded(() -> {
                int w = mw, h = mh;
                resolveMediaSize();
                if (w != mw || h != mh) requestLayout();
            });
            photo.addView(image, -1, -1);
            badge = text(c, "Meta");
            badge.setTextColor(Color.WHITE);
            badge.setTypeface(badge.getTypeface(), Typeface.BOLD);
            GradientDrawable pill = new GradientDrawable();
            pill.setColor(Color.argb(184, 0, 0, 0));
            pill.setCornerRadius(dp(c, 4));
            badge.setBackground(pill);
            badge.setPadding(dp(c, 5), dp(c, 1), dp(c, 5), dp(c, 1));
            FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
            int inset = dp(c, 6);
            bp.setMargins(inset, inset, inset, inset);
            photo.addView(badge, bp);

            info = new LinearLayout(c);
            info.setOrientation(VERTICAL);
            info.setPadding(0, details == 1 ? 0 : inset, 0, details == 1 ? inset : 0);
            LinearLayout line = new LinearLayout(c);
            line.setGravity(Gravity.CENTER_VERTICAL);
            info.addView(line, -1, -2);
            stamp = label(c, "Meta", 1);
            stamp.setTextColor(color(c, "rdt_meta_text_color"));
            if (details != 0) {
                avatar = ChatPeople.createAvatarView(c);
                line.addView(avatar, dp(c, ChatAvatarView.ROW_WIDTH_DP / 2), dp(c, ChatAvatarView.ROW_HEIGHT_DP / 2));
                name = label(c, "Meta", 1);
                name.setTypeface(name.getTypeface(), Typeface.BOLD);
                name.setPaddingRelative(inset, 0, inset, 0);
                line.addView(name, new LayoutParams(0, -2, 1));
                message = label(c, "Body", 2);
                info.addView(message, -1, -2);
            }
            line.addView(stamp, -2, -2);
            addView(photo, -1, 1);
            addView(info, details == 1 ? 0 : 1, new LayoutParams(-1, -2));
        }

        private TextView label(Context c, String style, int lines) {
            TextView label = text(c, style);
            label.setTextColor(color(c, "rdt_body_text_color"));
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setMaxLines(lines);
            return label;
        }

        void resolveMediaSize() {
            if (match == null) return;
            mw = match.message.mediaWidth;
            mh = match.message.mediaHeight;
            Drawable d = image.getDrawable();
            if (d != null && ChatMediaRows.preferDecoded(mw, mh, d.getIntrinsicWidth(), d.getIntrinsicHeight())) {
                mw = d.getIntrinsicWidth();
                mh = d.getIntrinsicHeight();
            }
        }

        void bind(ChatSearchIndex.Match next, int size) {
            match = next;
            setVisibility(VISIBLE);
            ChatSearchIndex.Message m = next.message;
            Context c = getContext();
            String day = date.apply(m.timestamp);
            stamp.setText(day);
            CharSequence sender = author.apply(m);
            String caption = details == 0 ? ChatMediaRows.caption(m.body, "") : ChatMediaRows.message(m.body);
            if (details != 0) {
                name.setText(sender);
                message.setText(caption);
                message.setVisibility(caption.isEmpty() ? GONE : VISIBLE);
                String url = portrait.apply(m);
                if (url == null) url = "";
                if (!url.equals(boundAvatar)) {
                    boundAvatar = url;
                    ChatPeople.bindAvatar(avatar, session, url, false);
                }
            }
            setContentDescription(sender + ", " + day + ", " + c.getString(string(c, m.isGif() ? "gif" : "image"))
                    + (caption.isEmpty() ? "" : ", " + caption));
            sticker = "sticker".equals(m.media);
            photo.setBackground(sticker ? null : surface);
            photo.setForeground(sticker ? null : border);
            photo.setClipToOutline(!sticker);
            String url = m.mediaUrl == null ? "" : m.mediaUrl;
            badge.setVisibility(m.isGif() || url.isEmpty() ? VISIBLE : GONE);
            if (badge.getVisibility() == VISIBLE)
                badge.setText(string(c, m.isGif() ? "gif_badge" : sticker ? "sticker_badge" : "image_badge"));
            String key = size + (sticker ? "S:" : "M:") + url;
            if (!key.equals(boundUrl)) {
                boundUrl = key;
                image.prepare(sticker, !url.isEmpty());
                ChatPeople.bindMedia(image, session, url, size,
                        sticker ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
            }
        }

        void clear() {
            if (match == null) return;
            match = null;
            boundUrl = boundAvatar = null;
            setVisibility(GONE);
            setContentDescription(null);
            ChatPeople.cancelImage(image);
            image.setImageDrawable(null);
            if (avatar != null) ChatPeople.cancelImage(avatar);
        }
    }
}
