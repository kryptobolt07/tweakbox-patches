package app.tweakbox.extension.reddit;

/** Independent progress per tab and source. Advance just the newest unfinished stream on Load older. */
final class ActivityStream {
    final boolean comments;
    final ActivityIndex.Source source;
    String after;
    boolean done, started, pending, failed;
    private long oldest = Long.MAX_VALUE;

    ActivityStream(boolean comments, ActivityIndex.Source source) {
        this.comments = comments;
        this.source = source;
    }

    void finish(ActivityIndex.Page page) {
        pending = false;
        failed = page == null;
        if (failed) return;
        done = page.next == null || page.next.isEmpty() || page.next.equals(after);
        after = page.next;
        for (org.json.JSONObject row : page.rows) {
            final long time = row.optLong("created_utc");
            if (time > 0) oldest = Math.min(time, oldest);
        }
    }

    static ActivityStream next(Iterable<ActivityStream> streams, boolean comments) {
        ActivityStream best = null;
        for (ActivityStream stream : streams) {
            if (stream.comments != comments || stream.done || stream.pending) continue;
            if (best == null || (stream.failed && !best.failed)
                    || stream.failed == best.failed && stream.oldest > best.oldest) best = stream;
        }
        return best;
    }
}
