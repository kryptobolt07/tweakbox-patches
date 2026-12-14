package app.tweakbox.extension.reddit;

import static app.tweakbox.extension.reddit.ChatSearchUi.attribute;
import static app.tweakbox.extension.reddit.ChatSearchUi.color;
import static app.tweakbox.extension.reddit.ChatSearchUi.dp;
import static app.tweakbox.extension.reddit.ChatSearchUi.string;
import static app.tweakbox.extension.reddit.ChatSearchUi.text;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * The newest media, pins and links of a chat, and the members of a group. It shows what search has and requests
 * nothing. "See all" opens the same section in search, which loads the rest.
 */
final class ChatDetailsShared extends LinearLayout
        implements ChatDetails.Block, ChatSectionPager.Host, ChatSearchRows.Callback {
    /** Named like the sections of search. */
    enum Section {
        MEMBERS("tab_members", "no_members", 6), MEDIA("tab_media", "details_no_media", 9),
        PINS("tab_pins", "empty_pins", 4), LINKS("tab_links", "details_no_links", 4);

        final String title, empty;
        final int shown;

        Section(String title, String empty, int shown) {
            this.title = title;
            this.empty = empty;
            this.shown = shown;
        }
    }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final HorizontalScrollView scroller;
    private final ChatSearchTabs.Strip strip;
    private final TextView heading;
    private final ChatSectionPager pager;
    private final Map<Section, LinearLayout> pages = new EnumMap<>(Section.class);
    private final Runnable changed = () -> ui.post(this::load);
    private ChatDetails.Target target;
    private ChatDirectory directory;
    private ChatSearchWorker worker;
    private List<Section> sections = Collections.emptyList();
    private Section active, turnedFrom;
    private ChatCache cache;
    private ChatBrowse shared;
    private List<ChatPeople.Member> members = Collections.emptyList();

    ChatDetailsShared(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setPadding(0, dp(context, 16), 0, 0);
        setVisibility(GONE);
        scroller = new HorizontalScrollView(context);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setFocusable(false);
        strip = new ChatSearchTabs.Strip(context);
        scroller.addView(strip, new FrameLayout.LayoutParams(-2, -2));
        addView(scroller, new LayoutParams(-1, -2));
        heading = text(context, "Body.Small");
        heading.setVisibility(GONE);
        addView(heading);
        View line = new View(context);
        line.setBackgroundColor(color(context, "rdt_line_color"));
        addView(line, new LayoutParams(-1, Math.max(1, dp(context, 1) / 2)));
        pager = new ChatSectionPager(context, this);
        addView(pager, new LayoutParams(-1, -2));
    }

    @Override public void bind(ChatDetails.Target next, Boolean notifications) {
        if (next == null ? target == null : next.same(target)) return;
        stop();
        target = next;
        setVisibility(next == null ? GONE : VISIBLE);
        pager.removeAllViews();
        pages.clear();
        cache = null;
        shared = null;
        members = Collections.emptyList();
        if (next == null) return;
        sections = next.group ? Arrays.asList(Section.values())
                : Arrays.asList(Section.MEDIA, Section.PINS, Section.LINKS);
        active = turnedFrom = null;
        select(sections.get(0), 0);
        if (isAttachedToWindow()) start();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        ChatDetails.shown(this);
        start();
    }

    @Override protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    private void start() {
        if (target == null || worker != null) return;
        ChatSearch.HOME_STATE.syncSession(target.session);
        directory = ChatSearch.HOME_STATE.directory;
        directory.prepare(getContext(), target.session);
        directory.watch(changed);
        worker = new ChatSearchWorker();
        load();
    }

    private void stop() {
        ui.removeCallbacksAndMessages(null);
        if (directory != null) directory.unwatch(changed);
        if (worker != null) worker.close();
        directory = null;
        worker = null;
    }

    private void load() {
        if (worker == null) return;
        ChatSearchWorker mine = worker;
        ChatDetails.Target chat = target;
        ChatCache known = directory.snapshot;
        Object model = ChatSearch.model(chat.session, chat.room);
        Context context = getContext();
        mine.cancel(false);
        mine.submit(() -> {
            try {
                ChatCache loaded = mine.load(context, chat.session, false, chat.room, "",
                        Collections.emptyList(), model, known);
                ChatQuery all = new ChatQuery("", ChatQuery.FilterSpec.EMPTY,
                        chat.group ? ChatQuery.ScopeKind.GROUP : ChatQuery.ScopeKind.DIRECT, chat.room, "");
                ChatBrowse found = new ChatBrowse(loaded.search(all, chat.room, () -> Thread.currentThread().isInterrupted()));
                List<ChatPeople.Member> people = chat.group
                        ? mine.findRoomMembers(model, loaded, "") : Collections.emptyList();
                ui.post(() -> {
                    if (worker != mine) return;
                    cache = loaded;
                    shared = found;
                    members = people;
                    for (Section section : pages.keySet()) fill(section);
                });
            } catch (InterruptedException closed) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException exception) {
                ChatSearch.logFailure("Could not list what a chat shared", exception);
            }
        });
    }

    private void select(Section next, int step) {
        active = next;
        LinearLayout page = pages.get(next);
        if (page == null) {
            page = new LinearLayout(getContext());
            page.setOrientation(VERTICAL);
            page.setPadding(0, dp(getContext(), 8), 0, dp(getContext(), 8));
            pages.put(next, page);
            pager.addView(page, new FrameLayout.LayoutParams(-1, -2));
            fill(next);
        }
        ChatSearchTabs.render(ChatSearchMode.activity(getContext()), scroller, strip, heading, sections, active, true,
                section -> getContext().getString(string(getContext(), section.title)), this::tapped);
        pager.show(page, step);
    }

    private void tapped(Section next) {
        pager.settleNow();
        if (next == active) return;
        turnedFrom = active;
        select(next, Integer.signum(sections.indexOf(next) - sections.indexOf(active)));
    }

    @Override public boolean turn(int step) {
        int next = sections.indexOf(active) + step;
        if (next < 0 || next >= sections.size()) return false;
        turnedFrom = active;
        select(sections.get(next), step);
        return true;
    }

    @Override public void turned(boolean stayed) {
        if (!stayed && turnedFrom != null) select(turnedFrom, 0);
        turnedFrom = null;
    }

    @Override public void moved(float remaining) { strip.move(turnedFrom, remaining); }

    private List<ChatSearchRows.Item> rows(Section section) {
        List<ChatSearchRows.Item> out = new ArrayList<>();
        int room = section.shown;
        switch (section) {
            case MEMBERS:
                for (ChatPeople.Member member : members) if (out.size() < room) out.add(ChatSearchRows.Item.person(member));
                break;
            case MEDIA:
                int end = Math.min(room, shared.media.size());
                for (int i = 0; i < end; i += 3) {
                    out.add(ChatSearchRows.Item.mediaRow(shared.media.subList(i, Math.min(end, i + 3))));
                }
                break;
            case PINS:
                for (ChatSearchIndex.Match pin : shared.pins) if (out.size() < room) out.add(ChatSearchRows.Item.pin(pin));
                break;
            case LINKS:
                for (ChatSearchIndex.Match match : shared.links) {
                    for (ChatQuery.LinkHit link : match.message.links) {
                        if (out.size() < room) out.add(ChatSearchRows.Item.link(match, link, false));
                    }
                }
                break;
        }
        return out;
    }

    private void fill(Section section) {
        LinearLayout page = pages.get(section);
        page.removeAllViews();
        if (shared == null) {
            page.addView(section == Section.MEDIA ? ChatSkeletons.mediaRow(getContext())
                    : ChatSkeletons.chatRow(getContext()));
            return;
        }
        ChatSearchRows rows = new ChatSearchRows(getContext(), target.session, this);
        rows.setIdentityContext(cache.currentUserId, cache.roomById, cache);
        rows.update(rows(section), Collections.emptyList());
        for (int i = 0; i < rows.getCount(); i++) {
            ChatSearchRows.Item item = rows.getItem(i);
            View row = rows.getView(i, null, page);
            if (item.type != ChatSearchRows.TYPE_MEDIA_ROW) {
                row.setForeground(getContext().getDrawable(
                        attribute(getContext(), android.R.attr.selectableItemBackground)));
                row.setOnClickListener(v -> clicked(item));
            }
            page.addView(row, new LayoutParams(-1, -2));
        }
        if (rows.getCount() == 0) {
            TextView empty = text(getContext(), "Body.Small");
            empty.setText(string(getContext(), section.empty));
            empty.setTextColor(color(getContext(), "rdt_meta_text_color"));
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(getContext(), 16), dp(getContext(), 24), dp(getContext(), 16), dp(getContext(), 8));
            page.addView(empty, new LayoutParams(-1, -2));
        }
        TextView more = text(getContext(), "Body.Small");
        more.setText(string(getContext(), rows.getCount() == 0 ? "details_look" : "details_see_all"));
        more.setTextColor(ChatSearchUi.accent(getContext()));
        more.setTypeface(more.getTypeface(), android.graphics.Typeface.BOLD);
        more.setGravity(Gravity.CENTER);
        more.setMinHeight(dp(getContext(), 48));
        more.setForeground(getContext().getDrawable(attribute(getContext(), android.R.attr.selectableItemBackground)));
        more.setOnClickListener(v -> target.leave(ChatErrand.search(target.room, section.name())));
        page.addView(more, new LayoutParams(-1, -2));
    }

    private void clicked(ChatSearchRows.Item item) {
        if (item.match != null) show(item.match);
        else if (item.person != null) {
            ChatPeople.openProfile(ChatSearch.model(target.session, target.room), target.room, item.person);
        }
    }

    private void show(ChatSearchIndex.Match match) {
        String event = match.message.id;
        target.leave(ChatErrand.show(target.room, event, ChatJump.later(cache, target.room, event)));
    }

    @Override public void onMediaClick(ChatSearchIndex.Match match) { show(match); }
    @Override public void onClearRecents() {}
    @Override public void onRecentClick(String query) {}
    @Override public void onActionClick(String actionId) {}
}
