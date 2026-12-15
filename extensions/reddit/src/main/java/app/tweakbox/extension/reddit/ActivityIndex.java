package app.tweakbox.extension.reddit;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/** One profile, with shared first pages for its native tabs and the activity browser. */
final class ActivityIndex {
    enum Source { NATIVE, PUBLIC, ARCHIVE }
    static final class Item {
        final String id, post, text, community;
        final long time;
        final Source source;
        final boolean comment, removed;
        Item(String id, String post, String text, String community, long time, Source source, boolean removed) {
            this.id = id;
            this.post = post;
            this.text = text;
            this.community = community;
            this.time = time;
            this.source = source;
            this.removed = removed;
            comment = id.startsWith("t1_");
        }
    }

    static final class Page {
        final List<JSONObject> rows;
        final String next;
        Page(List<JSONObject> rows, String next) { this.rows = rows; this.next = next; }
    }

    private final Map<String, Item> items = new LinkedHashMap<>();
    private final Map<String, FutureTask<Page>> requests = new LinkedHashMap<>();
    private volatile Runnable watcher;
    private volatile boolean hiddenPosts, hiddenComments;
    volatile boolean filtered, unavailable;

    void watch(Runnable callback) { watcher = callback; }
    void stopWatching(Runnable callback) { if (watcher == callback) watcher = null; }
    void notifyChanged() {
        Runnable callback = watcher;
        if (callback != null) callback.run();
    }

    void hidden(boolean comments, boolean value) {
        if (comments) hiddenComments = value;
        else hiddenPosts = value;
    }

    boolean hidden(boolean comments) { return comments ? hiddenComments : hiddenPosts; }

    volatile String accountId;
    private static final int MAX_ITEMS = 1200;

    /** A concurrent header, feed and search share the read. Never cache failures as empty history. */
    Page once(String key, Callable<Page> fetch) throws Exception {
        FutureTask<Page> task;
        synchronized (requests) {
            task = requests.get(key);
            if (task == null) {
                if (requests.size() >= 8) {
                    java.util.Iterator<FutureTask<Page>> iterator = requests.values().iterator();
                    while (iterator.hasNext()) {
                        if (iterator.next().isDone()) { iterator.remove(); break; }
                    }
                }
                task = new FutureTask<>(fetch);
                requests.put(key, task);
            }
        }
        task.run();
        Page result = null;
        try {
            result = task.get();
            return result;
        } finally {
            if (result == null && task.isDone()) {
                synchronized (requests) { requests.remove(key, task); }
            }
        }
    }

    Page load(Archive session, String name, boolean comments, Source source, String after) throws Exception {
        if (Archive.session() != session || !ExtraFeatures.read(ExtraFeatures.RECOVER_PROFILES)) return null;
        Page page = once(source + "/" + comments + "/" + after, () -> {
            if (source == Source.PUBLIC) {
                ProfileSearch result = ProfileSearch.read(name, comments, after);
                if (result == null) return null;
                result.records.removeIf(row -> !ActivityRows.eligible(row, name, false, accountId));
                return new Page(result.records, result.next);
            }
            if (!session.active()) return null;
            final long before = after == null ? 0 : Long.parseLong(after);
            List<JSONObject> records = session.page(comments ? Archive.Kind.COMMENT : Archive.Kind.POST, name, null, before);
            if (records == null) return null;
            long oldest = Long.MAX_VALUE;
            List<JSONObject> rows = new ArrayList<>();
            for (JSONObject row : records) {
                long time = row.optLong("created_utc");
                if (time <= 0 || (before > 0 && time >= before)) continue;
                oldest = Math.min(oldest, time);
                if (!ActivityRows.eligible(row, name, false, accountId)) continue;
                if (comments ? ProfileRecovery.node(row, null) != null : ActivityRows.post(row, "") != null) rows.add(row);
            }
            String next = records.size() >= Archive.PAGE && oldest != Long.MAX_VALUE ? Long.toString(oldest) : null;
            return new Page(rows, next);
        });
        if (page != null && session == Archive.session()) {
            for (JSONObject row : page.rows) add(row, comments, source);
            notifyChanged();
        }
        return page;
    }

    private synchronized void put(Item item) {
        Item old = items.get(item.id);
        if (old != null) {
            final Item winner = old.source.ordinal() <= item.source.ordinal() ? old : item;
            final Item other = winner == old ? item : old;
            item = new Item(winner.id, winner.post, winner.text,
                    winner.community.isEmpty() ? other.community : winner.community,
                    winner.time == 0 ? other.time : winner.time, winner.source, winner.removed);
        }
        if (old == null && items.size() >= MAX_ITEMS) return;
        items.put(item.id, item);
    }

    void add(JSONObject row, boolean comment, Source source) {
        String raw = Archive.bare(row.optString("id", null), comment ? "t1_" : "t3_");
        String post = comment ? Archive.bare(row.optString("link_id", null), "t3_") : raw;
        String text = row.optString(comment ? "body" : "title", "");
        if (raw == null || post == null || row.isNull(comment ? "body" : "title") || !ThreadRecovery.usable(text)) return;
        String body = row.optString("selftext", "");
        if (!comment && !row.isNull("selftext") && ThreadRecovery.usable(body)) text += "\n" + body;
        put(new Item((comment ? "t1_" : "t3_") + raw, post, text, row.optString("subreddit"),
                row.optLong("created_utc"), source, !row.isNull("removed_by_category") || row.optBoolean("is_removed")));
    }

    /** Capture the untouched native nodes before adding any recovered rows. */
    void nativeRow(JSONObject node, boolean comments) {
        if (node == null || !ThreadRecovery.allowed(node)) return;
        JSONObject post = comments ? node.optJSONObject("postInfo") : node.optJSONObject("post");
        if (post == null && !comments) post = node;
        if (post == null || post.optBoolean("isNsfw") || post.optBoolean("isSpoiler")) return;
        String id = post.optString("groupId", post.optString("id"));
        if (!id.matches("t3_[a-z0-9]{1,13}")) return;
        String key = comments ? node.optString("id") : id;
        if (comments && !key.matches("t1_[a-z0-9]{1,13}")) return;
        JSONObject content = node.optJSONObject("content");
        String text = comments ? (content == null ? "" : content.optString("preview")) : post.optString("title");
        JSONArray cells = node.optJSONArray("cells");
        for (int i = 0; cells != null && i < cells.length(); i++) {
            JSONObject cell = cells.optJSONObject(i);
            if (cell == null) continue;
            if ("TitleCell".equals(cell.optString("__typename"))) text = cell.optString("title");
            if ("PreviewTextCell".equals(cell.optString("__typename"))) text += "\n" + cell.optString("text");
        }
        if (!ThreadRecovery.usable(text) || node.optBoolean("isRemoved") || !node.isNull("removedByCategory")) return;
        long time = 0;
        try { time = Instant.parse((comments ? node : post).optString("createdAt")).getEpochSecond(); }
        catch (java.time.DateTimeException missing) { /* Compact SDUI cells omit the timestamp. */ }
        JSONObject sub = post.optJSONObject("subreddit");
        put(new Item(key, id.substring(3), text, sub == null ? "" : sub.optString("prefixedName").replaceFirst("^r/", ""),
                time, Source.NATIVE, false));
        notifyChanged();
    }

    synchronized List<Item> select(int tab, String query) {
        String term = query.toLowerCase(Locale.ROOT).trim();
        List<Item> result = new ArrayList<>();
        for (Item item : items.values()) {
            if (item.comment != (tab == 1)) continue;
            if (term.isEmpty() || item.text.toLowerCase(Locale.ROOT).contains(term)
                    || item.community.toLowerCase(Locale.ROOT).contains(term)) result.add(item);
        }
        result.sort(Comparator.comparingLong((Item item) -> item.time).reversed().thenComparing(item -> item.id));
        return result;
    }
}
