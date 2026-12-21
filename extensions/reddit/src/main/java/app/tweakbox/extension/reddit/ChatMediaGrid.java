package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ChatSearchUi.*;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.Function;
import java.util.function.LongFunction;

/**
 * A recycled block of one day's media in two columns, like Reddit Search's Media tab. Each picture keeps its own
 * proportions. The sender sits above the picture and the message below it, as chosen in settings.
 */
final class ChatMediaGrid extends ViewGroup {
    private final Object session;
    private final ChatSearchRows.Callback callback;
    private final LongFunction<String> date;
    private final Function<ChatSearchIndex.Message, CharSequence> author;
    private final Function<ChatSearchIndex.Message, String> portrait;
    private final int gutter, rowGap, minWide, labels, quality;
    private final int[] heights = new int[ChatMediaRows.BATCH], tops = new int[ChatMediaRows.BATCH];
    private final boolean[] first = new boolean[ChatMediaRows.BATCH];
    private int count;
    private boolean wide;

    ChatMediaGrid(Context context, Object session, ChatSearchRows.Callback callback,
                  LongFunction<String> date, Function<ChatSearchIndex.Message, CharSequence> author,
                  Function<ChatSearchIndex.Message, String> portrait) {
        super(context);
        this.session = session;
        this.callback = callback;
        this.date = date;
        this.author = author;
        this.portrait = portrait;
        gutter = dp(context, ChatMediaRows.GUTTER_DP);
        rowGap = dp(context, ChatMediaRows.ROW_GAP_DP);
        minWide = dp(context, ChatMediaRows.MIN_WIDE_DP);
        labels = ChatPreferences.media(context, ChatPreferences.MEDIA_LABELS);
        quality = ChatPreferences.media(context, ChatPreferences.MEDIA_QUALITY);
        int side = dp(context, ChatMediaRows.SIDE_DP);
        setPaddingRelative(side, 0, side, 0);
    }

    void bind(ChatMediaRows.Row<ChatSearchIndex.Match> row) {
        count = row == null ? 0 : row.cells.size();
        wide = row != null && row.wide;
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
        int w = wide ? inner : ChatMediaRows.size(inner, gutter);
        int open = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        for (int i = 0; i < count; i++) {
            Card card = (Card) getChildAt(i);
            card.resolveMediaSize();
            int h = wide ? ChatMediaRows.wideHeight(w, minWide, card.mw, card.mh)
                    : ChatMediaRows.height(w, card.mw, card.mh);
            card.photo.getLayoutParams().height = h;
            card.image.place(card.sticker || ChatMediaRows.fitInside(w, h, card.mw, card.mh)
                    ? ImageView.ScaleType.FIT_CENTER
                    : ChatMediaRows.isTall(card.mw, card.mh) ? ImageView.ScaleType.MATRIX
                    : ImageView.ScaleType.CENTER_CROP);
            card.measure(exact(w), open);
            heights[i] = card.getMeasuredHeight();
        }
        int height = ChatMediaRows.arrange(heights, tops, first, count, rowGap);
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
        final ChatSkeletons.MediaImageView image;
        final GradientDrawable surface, border = new GradientDrawable();
        final TextView badge;
        LinearLayout byline;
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

            if (ChatMediaRows.sender(labels)) {
                byline = new LinearLayout(c);
                byline.setGravity(Gravity.CENTER_VERTICAL);
                byline.setPadding(0, 0, 0, dp(c, 6));
                avatar = ChatPeople.createAvatarView(c);
                byline.addView(avatar, dp(c, ChatAvatarView.ROW_WIDTH_DP / 2), dp(c, ChatAvatarView.ROW_HEIGHT_DP / 2));
                name = text(c, "Body.Small");
                name.setTextColor(color(c, "rdt_body_text_color"));
                name.setTypeface(name.getTypeface(), Typeface.BOLD);
                name.setSingleLine();
                name.setEllipsize(TextUtils.TruncateAt.END);
                name.setPaddingRelative(dp(c, 6), 0, 0, 0);
                byline.addView(name, new LayoutParams(0, -2, 1));
                addView(byline, new LayoutParams(-1, -2));
            }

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
            addView(photo, new LayoutParams(-1, 1));

            if (ChatMediaRows.message(labels)) {
                message = text(c, "Body");
                message.setTextColor(color(c, "rdt_body_text_color"));
                message.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                message.setMaxLines(2);
                message.setEllipsize(TextUtils.TruncateAt.END);
                message.setPadding(0, dp(c, 6), 0, 0);
                addView(message, new LayoutParams(-1, -2));
            }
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
            CharSequence sender = author.apply(m);
            String caption = ChatMediaRows.message(m.body);
            if (name != null) {
                name.setText(sender);
                String url = portrait.apply(m);
                if (url == null) url = "";
                if (!url.equals(boundAvatar)) {
                    boundAvatar = url;
                    ChatPeople.bindAvatar(avatar, session, url, false);
                }
            }
            if (message != null) {
                message.setText(caption);
                message.setVisibility(caption.isEmpty() ? GONE : VISIBLE);
            }
            setContentDescription(sender + ", " + date.apply(m.timestamp) + ", "
                    + c.getString(string(c, m.isGif() ? "gif" : "image"))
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
