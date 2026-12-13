package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ChatSearchUi.*;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Build;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Only visible rows need excerpts, formatted times, avatar requests and spans. */
final class ChatSearchRows extends BaseAdapter {
    private final Context context;
    private final Object session;
    private final List<String> recents;
    private final int body, meta, primary, highlight;
    private final Calendar calendar = Calendar.getInstance();
    private final java.text.DateFormat clock;
    private final SimpleDateFormat weekday, date, fullDate;
    private long today, yesterday, week;
    private int year;
    private List<ChatSearchIndex.Match> messages = Collections.emptyList();
    private List<ChatPeople.Member> people = Collections.emptyList();
    private boolean members, combined, initial;
    private String query = "";

    ChatSearchRows(Context context, Object session, List<String> recents) {
        this.context = context;
        this.session = session;
        this.recents = recents;
        body = color(context, "rdt_body_text_color");
        meta = color(context, "rdt_meta_text_color");
        primary = color(context, "rdt_ds_color_primary");
        highlight = ChatSearchHighlight.color(context, false);
        Locale locale = context.getResources().getConfiguration().getLocales().get(0);
        clock = DateFormat.getTimeFormat(context);
        weekday = new SimpleDateFormat("EEEE", locale);
        date = new SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "MMMd"), locale);
        fullDate = new SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "yMMMd"), locale);
    }

    void update(List<ChatSearchIndex.Match> matches, List<ChatPeople.Member> people,
                boolean members, boolean combined, boolean initial, String term) {
        this.messages = matches;
        this.people = people;
        this.members = members;
        this.combined = combined;
        this.initial = initial;
        query = ChatSearchIndex.fold(term);
        calendar.setTimeInMillis(System.currentTimeMillis());
        year = calendar.get(Calendar.YEAR);
        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        today = calendar.getTimeInMillis();
        calendar.add(Calendar.DATE, -1);
        yesterday = calendar.getTimeInMillis();
        calendar.add(Calendar.DATE, -5);
        week = calendar.getTimeInMillis();
        notifyDataSetChanged();
    }

    @Override public int getCount() {
        if (members) return people.size();
        return initial ? recents.size() : messages.size() + peoplePrefix();
    }

    private int peoplePrefix() {
        return combined && !initial ? people.size() : 0;
    }

    int messageIndex(int position) {
        return position - peoplePrefix();
    }

    boolean isPerson(int position) {
        return members || position < peoplePrefix();
    }

    @Override public Object getItem(int position) {
        if (isPerson(position)) return people.get(position);
        return initial ? recents.get(position) : messages.get(messageIndex(position));
    }

    @Override public long getItemId(int position) { return position; }
    @Override public int getViewTypeCount() { return 2; }
    @Override public int getItemViewType(int position) { return !members && initial ? 0 : 1; }

    @Override
    public View getView(int position, View recycled, ViewGroup parent) {
        if (getItemViewType(position) == 0) {
            TextView recent = (TextView) recycled;
            if (recent == null) {
                recent = text(context, "Body");
                recent.setTextColor(body);
                recent.setSingleLine();
                recent.setEllipsize(TextUtils.TruncateAt.END);
                recent.setGravity(Gravity.CENTER_VERTICAL);
                recent.setMinHeight(dp(context, 52));
                recent.setPaddingRelative(dp(context, 16), 0, dp(context, 16), 0);
                recent.setCompoundDrawablePadding(dp(context, 16));
                recent.setCompoundDrawablesRelativeWithIntrinsicBounds(icon(context, "icon_clock"), 0, 0, 0);
                recent.setCompoundDrawableTintList(ColorStateList.valueOf(meta));
            }
            recent.setText(recents.get(position));
            return recent;
        }
        Row row = recycled == null ? new Row(context) : (Row) recycled;
        if (isPerson(position)) {
            ChatPeople.Member person = people.get(position);
            row.heading.setVisibility(View.GONE);
            row.bind(true, person.name, person.avatar, person.host ? context.getString(string(context, "host")) : "",
                    person.room ? context.getString(string(context, "open_chat")) : context.getString(string(context, "username"), person.username));
        } else {
            position = messageIndex(position);
            ChatSearchIndex.Match match = messages.get(position);
            long stamp = match.message.timestamp;
            calendar.setTimeInMillis(stamp);
            String day = calendar.get(Calendar.YEAR) == year ? date.format(stamp) : fullDate.format(stamp);
            String time = stamp >= today ? clock.format(stamp) : day;
            if (stamp < today && stamp >= week) time = weekday.format(stamp) + " " + clock.format(stamp);
            if (stamp >= today) day = context.getString(string(context, "today"));
            else if (stamp >= yesterday) day = context.getString(string(context, "yesterday"));
            else if (stamp >= week) day = weekday.format(stamp);
            int dayOfYear = calendar.get(Calendar.DAY_OF_YEAR);
            int messageYear = calendar.get(Calendar.YEAR);
            if (position > 0) calendar.setTimeInMillis(messages.get(position - 1).message.timestamp);
            boolean first = position == 0 || calendar.get(Calendar.DAY_OF_YEAR) != dayOfYear
                    || calendar.get(Calendar.YEAR) != messageYear;
            row.heading.setVisibility(first ? View.VISIBLE : View.GONE);
            if (first) row.heading.setText(day);
            String sender = match.message.sender;
            if (!match.message.roomName.isEmpty() && !match.message.roomName.equals(sender)) {
                sender = TextUtils.isEmpty(sender) ? match.message.roomName : sender + " · " + match.message.roomName;
            }
            row.bind(false, sender, match.message.avatar, time, match.excerpt());
        }
        return row;
    }

    private final class Row extends LinearLayout {
        final TextView heading, sender, time, excerpt;
        final View avatar;

        Row(Context context) {
            super(context);
            setOrientation(VERTICAL);
            int gap = dp(context, 12);
            setPaddingRelative(dp(context, 16), gap, dp(context, 16), gap);
            heading = text(context, "Body.Small");
            heading.setTypeface(heading.getTypeface(), Typeface.BOLD);
            heading.setTextColor(meta);
            heading.setPadding(0, 0, 0, gap);
            if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
            addView(heading);
            LinearLayout line = new LinearLayout(context);
            addView(line, -1, -2);
            avatar = ChatPeople.avatar(context);
            // AvatarView paints its own backing circle above the View background.
            // Put the fallback inside its image layers so cache misses still show a Snoo.
            ViewGroup images = (ViewGroup) avatar;
            int fallback = icon(context, "default_snoovatar");
            for (int i = 0; i < images.getChildCount(); i++) {
                View child = images.getChildAt(i);
                if (child instanceof android.widget.ImageView) child.setBackgroundResource(fallback);
            }
            avatar.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            avatar.setClickable(false);
            line.addView(avatar, dp(context, 40), dp(context, 40));
            LinearLayout column = new LinearLayout(context);
            column.setOrientation(VERTICAL);
            column.setPaddingRelative(gap, 0, 0, 0);
            line.addView(column, new LayoutParams(0, -2, 1));
            LinearLayout byline = new LinearLayout(context);
            byline.setGravity(Gravity.CENTER_VERTICAL);
            column.addView(byline, -1, -2);
            sender = text(context, "Body.Small");
            sender.setTypeface(sender.getTypeface(), Typeface.BOLD);
            sender.setTextColor(body);
            sender.setSingleLine();
            sender.setEllipsize(TextUtils.TruncateAt.END);
            byline.addView(sender, new LayoutParams(0, -2, 1));
            time = text(context, "Meta");
            byline.addView(time);
            excerpt = text(context, "Body");
            excerpt.setMaxLines(3);
            excerpt.setEllipsize(TextUtils.TruncateAt.END);
            excerpt.setPadding(0, dp(context, 3), 0, 0);
            column.addView(excerpt);
        }

        void bind(boolean person, String name, String url, String stamp, String content) {
            ChatPeople.bindAvatar(avatar, session, url);
            sender.setText(person ? ChatSearchHighlight.mark(name, query, highlight) : name);
            time.setTextColor(person ? primary : meta);
            time.setText(stamp);
            excerpt.setTextColor(person ? meta : body);
            excerpt.setText(ChatSearchHighlight.mark(content, query, highlight));
        }
    }
}
