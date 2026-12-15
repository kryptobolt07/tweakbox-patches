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
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * What a chat shared and, for groups, who is in it (contract I03 to I06, I11). It shows what search has saved and
 * pages through it in place. When nothing is saved yet it can ask for older messages of this chat only.
 */
final class ChatDetailsShared extends LinearLayout
        implements ChatSectionPager.Host, ChatSearchRows.Callback {
    enum Section {
        MEMBERS("tab_members", "no_members", 20), MEDIA("tab_media", "details_no_media", 12),
        PINS("tab_pins", "details_no_pins", 8), LINKS("tab_links", "details_no_links", 8);

        final String title, empty;
        final int page;

        Section(String title, String empty, int page) {
            this.title = title;
            this.empty = empty;
            this.page = page;
        }
    }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final HorizontalScrollView scroller;
    private final ChatSearchTabs.Strip strip;
    private final TextView heading;
    private final ChatSectionPager pager;
    private final Map<Section, LinearLayout> pages = new EnumMap<>(Section.class);
    /** How many items each section shows. Kept while the page shows the same chat. */
    private final Map<Section, Integer> shown = new EnumMap<>(Section.class);
    private final Runnable changed = () -> ui.post(this::load);
    private ChatDetails.Target target;
    private ChatDirectory directory;
    private ChatSearchWorker worker;
    private List<Section> sections = Collections.emptyList();
    private Section active, turnedFrom;
    private ChatCache cache;
    private ChatBrowse shared;
    private List<ChatPeople.Member> members = Collections.emptyList();
    private boolean asking;

    ChatDetailsShared(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setVisibility(GONE);
        scroller = new HorizontalScrollView(context);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setFocusable(false);
        strip = new ChatSearchTabs.Strip(context);
        scroller.addView(strip, new FrameLayout.LayoutParams(-1, -2));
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

    void bind(ChatDetails.Target next) {
        // Sections need a chat that search has seen.
        if (next != null && next.session == null) next = null;
        if (next == null ? target == null : next.same(target)) {
            target = next;
            return;
        }
        stop();
        target = next;
        setVisibility(next == null ? GONE : VISIBLE);
        pager.removeAllViews();
        pages.clear();
        shown.clear();
        cache = null;
        shared = null;
        members = Collections.emptyList();
        if (next == null) return;
        sections = sections(false);
        active = turnedFrom = null;
        select(sections.get(0), 0);
        if (isAttachedToWindow()) start();
    }

    /** Pins only when the chat has any. Reddit lets people pin messages, and most chats never do. */
    private List<Section> sections(boolean pins) {
        List<Section> out = new ArrayList<>();
        if (target.group) out.add(Section.MEMBERS);
        out.add(Section.MEDIA);
        out.add(Section.LINKS);
        if (pins) out.add(Section.PINS);
        return out;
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
        if (directory != null) {
            directory.unwatch(changed);
            if (asking) directory.demand(this, null, 0);
        }
        asking = false;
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
                        ? hostsFirst(mine.findRoomMembers(model, loaded, "")) : Collections.emptyList();
                ui.post(() -> {
                    if (worker != mine) return;
                    cache = loaded;
                    shared = found;
                    members = people;
                    List<Section> next = sections(!found.pins.isEmpty());
                    if (!next.equals(sections)) {
                        sections = next;
                        if (!sections.contains(active)) select(sections.get(0), 0);
                        else renderTabs(false);
                    }
                    for (Section section : pages.keySet()) fill(section);
                });
            } catch (InterruptedException closed) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException exception) {
                ChatSearch.logFailure("Could not list what a chat shared", exception);
            }
        });
    }

    private static List<ChatPeople.Member> hostsFirst(List<ChatPeople.Member> all) {
        List<ChatPeople.Member> out = new ArrayList<>(all);
        Collections.sort(out, (a, b) -> a.host != b.host ? a.host ? -1 : 1 : a.name.compareToIgnoreCase(b.name));
        return out;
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
        renderTabs(true);
        pager.show(page, step);
    }

    private void renderTabs(boolean reveal) {
        ChatSearchTabs.render(ChatSearchMode.activity(getContext()), scroller, strip, heading, sections, active, reveal,
                section -> getContext().getString(string(getContext(), section.title)), this::tapped, true);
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

    private int limit(Section section) {
        Integer known = shown.get(section);
        return known == null ? section.page : known;
    }

    /** All items of a section, and whether there are more than it shows. */
    private List<ChatSearchRows.Item> rows(Section section, boolean[] more) {
        List<ChatSearchRows.Item> out = new ArrayList<>();
        int room = limit(section);
        switch (section) {
            case MEMBERS:
                for (ChatPeople.Member member : members) if (out.size() < room) out.add(ChatSearchRows.Item.person(member));
                more[0] = members.size() > room;
                break;
            case MEDIA:
                out.addAll(ChatSearchRows.Item.media(shared.media.subList(0, Math.min(room, shared.media.size()))));
                more[0] = shared.media.size() > room;
                break;
            case PINS:
                for (ChatSearchIndex.Match pin : shared.pins) if (out.size() < room) out.add(ChatSearchRows.Item.pin(pin));
                more[0] = shared.pins.size() > room;
                break;
            case LINKS:
                int links = 0;
                for (ChatSearchIndex.Match match : shared.links) {
                    for (ChatQuery.LinkHit link : match.message.links) {
                        if (links++ < room) out.add(ChatSearchRows.Item.link(match, link, false));
                    }
                }
                more[0] = links > room;
                break;
        }
        return out;
    }

    private void fill(Section section) {
        LinearLayout page = pages.get(section);
        page.removeAllViews();
        Context context = getContext();
        if (shared == null) {
            page.addView(section == Section.MEDIA ? ChatSkeletons.mediaRow(context) : ChatSkeletons.chatRow(context));
            return;
        }
        boolean[] more = {false};
        ChatSearchRows rows = new ChatSearchRows(context, target.session, this);
        rows.setIdentityContext(cache.currentUserId, cache.roomById, cache);
        rows.update(rows(section, more), Collections.emptyList());
        for (int i = 0; i < rows.getCount(); i++) {
            ChatSearchRows.Item item = rows.getItem(i);
            View row = rows.getView(i, null, page);
            if (item.type != ChatSearchRows.TYPE_MEDIA_ROW) {
                row.setForeground(context.getDrawable(attribute(context, android.R.attr.selectableItemBackground)));
                row.setOnClickListener(v -> clicked(item));
            }
            page.addView(row, new LayoutParams(-1, -2));
        }
        if (more[0]) {
            page.addView(link(context, "details_show_more", () -> {
                shown.put(section, limit(section) + section.page);
                fill(section);
            }), new LayoutParams(-1, -2));
        }
        if (section == Section.MEMBERS && target.state.canSeeMembers) {
            page.addView(link(context, "details_member_list", target::members), new LayoutParams(-1, -2));
        }
        if (rows.getCount() > 0 || section == Section.MEMBERS) return;
        TextView empty = text(context, "Body.Small");
        empty.setText(string(context, section.empty));
        empty.setTextColor(color(context, "rdt_ds_color_tone2"));
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(context, 16), dp(context, 24), dp(context, 16), dp(context, 4));
        page.addView(empty, new LayoutParams(-1, -2));
        boolean loading = asking && directory != null && directory.progress() == ChatDirectory.Progress.LOADING;
        if (loading) {
            TextView working = text(context, "Body.Small");
            working.setText(string(context, "details_loading_older"));
            working.setTextColor(color(context, "rdt_ds_color_tone2"));
            working.setGravity(Gravity.CENTER);
            working.setMinHeight(dp(context, 48));
            page.addView(working, new LayoutParams(-1, -2));
        } else if (!asking && directory != null && directory.canFetch()) {
            page.addView(link(context, "details_load_older", this::askForOlder), new LayoutParams(-1, -2));
        }
    }

    /** Older messages of this chat only, as search would fetch them. Released when the page goes away. */
    private void askForOlder() {
        if (directory == null || target == null) return;
        asking = true;
        directory.demand(this, ChatDemand.chats("details:" + target.room, Collections.singleton(target.room),
                ChatHistoryCursor.Window.ALL), 0);
        for (Section section : pages.keySet()) fill(section);
    }

    private static TextView link(Context context, String text, Runnable click) {
        TextView view = text(context, "Body.Small");
        view.setText(string(context, text));
        view.setTextColor(color(context, "rdt_ds_color_tone1"));
        view.setTypeface(view.getTypeface(), android.graphics.Typeface.BOLD);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(dp(context, 48));
        view.setForeground(context.getDrawable(attribute(context, android.R.attr.selectableItemBackground)));
        view.setOnClickListener(v -> click.run());
        return view;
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
