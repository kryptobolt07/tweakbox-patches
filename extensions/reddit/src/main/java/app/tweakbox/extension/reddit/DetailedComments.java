package app.tweakbox.extension.reddit;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;
import kotlin.jvm.functions.Function2;
import okhttp3.Interceptor;
import okhttp3.Request;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Optional detailed card layout for profile Comments (I12–I14).
 * Enriches SubmittedComments responses in-memory with full markdown, community icons, parent reply targets,
 * permalink, and vote/archive state, and handles native UpdateCommentVoteState mutations with optimistic UI feedback.
 */
public final class DetailedComments {
    static final long ENRICH_TIMEOUT_MS = 2600L;

    private static final String LOG_TAG = "TweakboxDetailed";
    private static final int MAX_CACHE = 300;

    private static final Object CACHE_LOCK = new Object();
    private static volatile Object cacheSession;
    private static final Map<String, DetailedComments.Entry> CACHE =
            new LinkedHashMap<String, DetailedComments.Entry>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, DetailedComments.Entry> eldest) {
            return size() > MAX_CACHE;
        }
    };
    private static final Map<String, VoteOverride> VOTE_OVERRIDES = new HashMap<>();
    private static final Set<String> VOTE_IN_FLIGHT = new LinkedHashSet<>();
    /** Saves and unsaves on their way to Reddit, shown at once and dropped when it answers. */
    private static final Map<String, Boolean> SAVE_PENDING = new HashMap<>();
    private static volatile Object voteTickState;
    private static volatile int voteTickCounter;
    private static volatile int iconCommentRes;
    private static volatile int iconShareRes;
    private static volatile int iconMoreRes;
    private static volatile java.lang.ref.WeakReference<Activity> hostActivity = new java.lang.ref.WeakReference<>(null);

    static Activity currentActivity() {
        Activity active = FeedCalendar.activity();
        if (active != null && !active.isFinishing() && !active.isDestroyed()) return active;
        Activity cached = hostActivity.get();
        if (cached != null && !cached.isFinishing() && !cached.isDestroyed()) return cached;
        return null;
    }

    private static final class VoteOverride {
        final String voteState;
        final int score;
        final boolean hasScore;

        VoteOverride(String voteState, int score, boolean hasScore) {
            this.voteState = CommentMarkdown.normalizeVoteState(voteState);
            this.score = score;
            this.hasScore = hasScore;
        }
    }

    private static volatile Request voteTemplate;
    private static volatile Object voteSession;

    private static final ExecutorService ENRICH_POOL = daemonPool("tweakbox-comment-enrich", 3);
    private static final ExecutorService VOTE_POOL = daemonPool("tweakbox-comment-vote", 2);
    private static final class MainThread {
        static final Handler HANDLER = new Handler(Looper.getMainLooper());
    }

    private DetailedComments() {}

    enum MediaKind {
        NONE,
        IMAGE,
        GIF,
        VIDEO
    }

    static final class MediaPreview {
        final String url;
        final int width;
        final int height;
        final MediaKind kind;
        final int count;

        MediaPreview(String url, int width, int height, MediaKind kind, int count) {
            this.url = url;
            this.width = width;
            this.height = height;
            this.kind = kind == null ? MediaKind.NONE : kind;
            this.count = Math.max(count, url == null || url.isEmpty() ? 0 : 1);
        }
    }

    static final class Entry {
        final String commentId;
        final String postId;
        final String author;
        final String parentId;
        final String parentAuthor;
        final String subreddit;
        final String subredditIcon;
        final String bodyMarkdown;
        final String mediaUrl;
        final MediaKind mediaKind;
        final int mediaWidth;
        final int mediaHeight;
        final int mediaCount;
        final String permalink;
        final int score;
        final boolean hasScore;
        final String voteState;
        final boolean archived;
        final boolean locked;
        final boolean saved;
        final boolean isOP;

        Entry(String commentId, String postId, String author, String parentId, String parentAuthor,
              String subreddit, String subredditIcon, String bodyMarkdown, String mediaUrl, String permalink,
              int score, boolean hasScore, String voteState, boolean archived, boolean locked, boolean saved) {
            this(commentId, postId, author, parentId, parentAuthor, subreddit, subredditIcon, bodyMarkdown,
                    mediaUrl, mediaUrl == null || mediaUrl.isEmpty() ? MediaKind.NONE : MediaKind.IMAGE,
                    0, 0, mediaUrl == null || mediaUrl.isEmpty() ? 0 : 1,
                    permalink, score, hasScore, voteState, archived, locked, saved, false);
        }

        Entry(String commentId, String postId, String author, String parentId, String parentAuthor,
              String subreddit, String subredditIcon, String bodyMarkdown, String mediaUrl, MediaKind mediaKind,
              int mediaWidth, int mediaHeight, int mediaCount, String permalink,
              int score, boolean hasScore, String voteState, boolean archived, boolean locked, boolean saved,
              boolean isOP) {
            this.commentId = commentId;
            this.postId = postId;
            this.author = author;
            this.parentId = parentId;
            this.parentAuthor = parentAuthor;
            this.subreddit = subreddit;
            this.subredditIcon = subredditIcon;
            this.bodyMarkdown = bodyMarkdown;
            this.mediaUrl = mediaUrl;
            this.mediaKind = mediaKind == null ? MediaKind.NONE : mediaKind;
            this.mediaWidth = Math.max(0, mediaWidth);
            this.mediaHeight = Math.max(0, mediaHeight);
            this.mediaCount = Math.max(0, mediaCount);
            this.permalink = permalink;
            this.score = score;
            this.hasScore = hasScore;
            this.voteState = CommentMarkdown.normalizeVoteState(voteState);
            this.archived = archived;
            this.locked = locked;
            this.saved = saved;
            this.isOP = isOP;
        }

        Entry withVote(String nextVoteState, int nextScore) {
            return new Entry(commentId, postId, author, parentId, parentAuthor, subreddit, subredditIcon,
                    bodyMarkdown, mediaUrl, mediaKind, mediaWidth, mediaHeight, mediaCount, permalink,
                    nextScore, hasScore, nextVoteState, archived, locked, saved, isOP);
        }

        Entry withSaved(boolean nextSaved) {
            return new Entry(commentId, postId, author, parentId, parentAuthor, subreddit, subredditIcon,
                    bodyMarkdown, mediaUrl, mediaKind, mediaWidth, mediaHeight, mediaCount, permalink,
                    score, hasScore, voteState, archived, locked, nextSaved, isOP);
        }
    }

    static final class CardModel {
        final String postId;
        final String commentId;
        final String postTitle;
        final String subreddit;
        final String subredditIcon;
        final String author;
        final boolean isOP;
        final String parentAuthor;
        final boolean topLevel;
        final String timePosted;
        final String bodyMarkdown;
        final String mediaUrl;
        final MediaKind mediaKind;
        final int mediaWidth;
        final int mediaHeight;
        final int mediaCount;
        final String permalink;
        final int score;
        final boolean hasScore;
        final String scoreText;
        final String voteState;
        final boolean archived;
        final boolean canVote;
        final boolean saved;

        CardModel(String postId, String commentId, String postTitle, String subreddit, String subredditIcon,
                  String author, boolean isOP, String parentAuthor, boolean topLevel, String timePosted, String bodyMarkdown,
                  String mediaUrl, MediaKind mediaKind, int mediaWidth, int mediaHeight, int mediaCount,
                  String permalink, int score, boolean hasScore, String scoreText, String voteState,
                  boolean archived, boolean canVote, boolean saved) {
            this.postId = postId;
            this.commentId = commentId;
            this.postTitle = postTitle;
            this.subreddit = subreddit;
            this.subredditIcon = subredditIcon;
            this.author = author;
            this.isOP = isOP;
            this.parentAuthor = parentAuthor;
            this.topLevel = topLevel;
            this.timePosted = timePosted;
            this.bodyMarkdown = bodyMarkdown;
            this.mediaUrl = mediaUrl;
            this.mediaKind = mediaKind == null ? MediaKind.NONE : mediaKind;
            this.mediaWidth = Math.max(0, mediaWidth);
            this.mediaHeight = Math.max(0, mediaHeight);
            this.mediaCount = Math.max(0, mediaCount);
            this.permalink = permalink;
            this.score = score;
            this.hasScore = hasScore;
            this.scoreText = scoreText;
            this.voteState = CommentMarkdown.normalizeVoteState(voteState);
            this.archived = archived;
            this.canVote = canVote;
            this.saved = saved;
        }
    }

    interface VoteCallback {
        void onResult(boolean ok);
    }

    /** True when the user selected Detailed comment layout. Defaults to false (Reddit layout). */
    public static boolean enabled() {
        return ExtraFeatures.read(ExtraFeatures.DETAILED_COMMENTS);
    }

    static void clear() {
        synchronized (CACHE_LOCK) {
            CACHE.clear();
            VOTE_OVERRIDES.clear();
            VOTE_IN_FLIGHT.clear();
            SAVE_PENDING.clear();
            shared = null;
            cacheSession = null;
        }
        voteTemplate = null;
        voteSession = null;
    }

    private static void syncSession(Object session) {
        synchronized (CACHE_LOCK) {
            if (cacheSession != session) {
                CACHE.clear();
                VOTE_OVERRIDES.clear();
                VOTE_IN_FLIGHT.clear();
                SAVE_PENDING.clear();
                cacheSession = session;
            }
        }
    }

    static Entry cached(String commentId) {
        if (commentId == null || commentId.isEmpty()) return null;
        syncSession(Archive.session());
        synchronized (CACHE_LOCK) {
            return CACHE.get(commentId);
        }
    }

    static void putEntries(Map<String, Entry> entries) {
        if (entries == null || entries.isEmpty()) return;
        syncSession(Archive.session());
        synchronized (CACHE_LOCK) {
            CACHE.putAll(entries);
        }
    }

    static void captureTemplate(Request request) {
        if (request == null || !request.url().isHttps()) return;
        String auth = request.header("Authorization");
        if (auth == null || auth.isEmpty()) return;
        voteTemplate = request;
        voteSession = Archive.session();
    }

    /** True when voting is allowed for this entry and signed-in state. */
    static boolean canVote(Entry entry, boolean signedIn) {
        if (!signedIn) return false;
        if (entry != null && entry.archived) return false;
        return true;
    }

    /** Computes an updated Entry after changing voteState; returns null if immutable. */
    static Entry resolveVoteState(Entry entry, String targetVoteState, boolean signedIn) {
        if (entry == null || !canVote(entry, signedIn)) return null;
        String next = CommentMarkdown.nextVoteState(entry.voteState, targetVoteState);
        int delta = CommentMarkdown.voteDelta(entry.voteState, next);
        return entry.withVote(next, entry.score + delta);
    }

    /**
     * Called by RecoveryInterceptor on SubmittedComments responses when Detailed layout is enabled.
     * Runs bounded parallel enrichment before returning the response so cards bind with zero layout jump.
     */
    static void enrich(Interceptor.Chain chain, Request request, JSONObject vars, JSONObject data) {
        if (!enabled() || data == null || chain == null || request == null) return;
        Archive session = Archive.session();
        syncSession(session);
        captureTemplate(request);

        try {
            String authorHint = ProfileRecovery.username(vars);
            List<String> commentIds = new ArrayList<>();
            Set<String> postIds = new LinkedHashSet<>();
            CommentProjection.collectIds(data, commentIds, postIds);
            if (commentIds.isEmpty()) return;

            Map<String, String> knownParents = new HashMap<>();
            Map<String, JSONObject> cachedArchive = session.knownComments(commentIds);
            if (cachedArchive != null) {
                for (Map.Entry<String, JSONObject> item : cachedArchive.entrySet()) {
                    JSONObject row = item.getValue();
                    String parent = row == null ? "" : row.optString("parent_id", "");
                    if (!parent.isEmpty()) knownParents.put(item.getKey(), parent);
                }
            }

            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(ENRICH_TIMEOUT_MS);
            Future<JSONObject> liveFuture = submit(ENRICH_POOL, () -> fetchLiveComments(chain, request, commentIds));
            Future<JSONObject> postsFuture = postIds.isEmpty() ? null
                    : submit(ENRICH_POOL, () -> fetchPosts(chain, request, postIds));
            boolean needsParentLookup = authorHint != null && knownParents.size() < commentIds.size();
            Future<JSONObject> searchFuture = !needsParentLookup ? null
                    : submit(ENRICH_POOL, () -> fetchSearchComments(chain, request, authorHint));

            JSONObject liveComments = await(liveFuture, deadline);
            JSONObject postsData = await(postsFuture, deadline);
            JSONObject searchData = await(searchFuture, deadline);

            Set<String> parentCommentIds = CommentProjection.collectParentCommentIds(commentIds, searchData, knownParents);
            JSONObject parentComments = null;
            if (!parentCommentIds.isEmpty() && System.nanoTime() < deadline) {
                Future<JSONObject> parentFuture = submit(ENRICH_POOL,
                        () -> fetchLiveComments(chain, request, new ArrayList<>(parentCommentIds)));
                parentComments = await(parentFuture, deadline);
            }

            if (!enabled() || Archive.session() != session) return;
            Map<String, Entry> merged = CommentProjection.merge(data, authorHint, liveComments, postsData,
                    searchData, parentComments, knownParents);
            if (!merged.isEmpty()) {
                Map<String, String> missingSubIds = collectMissingSubredditIds(postsData, searchData, merged);
                if (!missingSubIds.isEmpty() && System.nanoTime() < deadline) {
                    AuthorIcons.forRequest(chain, request).prefetchCommunityIds(missingSubIds);
                }
                for (Entry entry : merged.values()) {
                    if (entry.subreddit != null && !entry.subreddit.isEmpty()
                            && entry.subredditIcon != null && !entry.subredditIcon.isEmpty()) {
                        AuthorIcons.rememberIcon(entry.subreddit, entry.subredditIcon);
                    }
                }
                putEntries(merged);
            }
        } catch (Exception failure) {
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            Log.w(LOG_TAG, "Comment enrichment skipped (" + failure.getClass().getSimpleName() + ")");
        }
    }

    static void castVote(String commentId, String voteState, boolean archived, VoteCallback callback) {
        final String target = CommentMarkdown.normalizeVoteState(voteState);
        boolean signedIn = PersonalLists.owner() != null;
        Request template = voteTemplate;
        Object currentSession = Archive.session();
        if (!signedIn || archived || ActivityBadges.readOnlyVote(commentId)
                || commentId == null || !commentId.startsWith("t1_")
                || template == null || voteSession != currentSession) {
            postResult(callback, false);
            return;
        }
        String queryHash = updateCommentVoteQuery();
        if (queryHash == null || queryHash.isEmpty()) {
            postResult(callback, false);
            return;
        }
        VOTE_POOL.execute(() -> {
            boolean ok = false;
            try {
                ok = CommentMutations.vote(template, queryHash, commentId, target);
                if (ok && Archive.session() == currentSession) {
                    Entry existing = cached(commentId);
                    if (existing != null) {
                        int delta = CommentMarkdown.voteDelta(existing.voteState, target);
                        putEntries(Collections.singletonMap(commentId, existing.withVote(target, existing.score + delta)));
                    }
                }
            } catch (Exception failure) {
                Log.w(LOG_TAG, "Vote mutation failed (" + failure.getClass().getSimpleName() + ")");
            }
            postResult(callback, ok);
        });
    }

    private static void postResult(VoteCallback callback, boolean ok) {
        if (callback == null) return;
        MainThread.HANDLER.post(() -> callback.onResult(ok));
    }

    static void ensureActionIcons(Context context) {
        if (context == null) return;
        Activity found = SignedOutEntry.findActivity(context);
        if (found != null) hostActivity = new java.lang.ref.WeakReference<>(found);
        if (iconCommentRes != 0 && iconShareRes != 0 && iconMoreRes != 0) return;
        try {
            iconCommentRes = ChatSearchUi.icon(context, "icon_comment");
            iconShareRes = ChatSearchUi.icon(context, "icon_share");
            iconMoreRes = ChatSearchUi.icon(context, "icon_overflow_horizontal");
        } catch (RuntimeException ignored) {
            // Keep 0 if a resource is missing in a unit test environment.
        }
    }

    private static void observeVoteTick() {
        Object cell = voteTickState;
        if (cell == null) {
            cell = createMutableState(Integer.valueOf(0));
            voteTickState = cell;
        }
        if (cell != null) readMutableState(cell);
    }

    private static void bumpVoteTick() {
        Object cell = voteTickState;
        if (cell == null) return;
        final int next = ++voteTickCounter;
        if (Looper.myLooper() == Looper.getMainLooper()) {
            writeMutableState(cell, Integer.valueOf(next));
        } else {
            MainThread.HANDLER.post(() -> writeMutableState(cell, Integer.valueOf(next)));
        }
    }

    private static void handleNativeVote(CardModel model, String tappedDirection) {
        if (model == null || !model.canVote) return;
        final String commentId = model.commentId;
        final String prevState;
        final int prevScore;
        final boolean hadScore;
        final VoteOverride prevOverride;
        synchronized (CACHE_LOCK) {
            if (VOTE_IN_FLIGHT.contains(commentId)) return;
            prevOverride = VOTE_OVERRIDES.get(commentId);
            prevState = prevOverride != null ? prevOverride.voteState : model.voteState;
            hadScore = prevOverride != null ? prevOverride.hasScore : model.hasScore;
            prevScore = prevOverride != null ? prevOverride.score : model.score;
            String nextState = CommentMarkdown.nextVoteState(prevState, tappedDirection);
            int delta = CommentMarkdown.voteDelta(prevState, nextState);
            VOTE_IN_FLIGHT.add(commentId);
            VOTE_OVERRIDES.put(commentId, new VoteOverride(nextState, prevScore + delta, hadScore));
        }
        bumpVoteTick();

        final String nextState = CommentMarkdown.nextVoteState(prevState, tappedDirection);
        castVote(commentId, nextState, model.archived, ok -> {
            synchronized (CACHE_LOCK) {
                VOTE_IN_FLIGHT.remove(commentId);
                if (!ok) {
                    if (prevOverride != null) VOTE_OVERRIDES.put(commentId, prevOverride);
                    else VOTE_OVERRIDES.remove(commentId);
                }
            }
            bumpVoteTick();
            if (!ok) {
                Activity activity = currentActivity();
                if (activity != null) {
                    Toast.makeText(activity, RecoveryInterceptor.label("comment_vote_failed"),
                            Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    /** The comment whose share sheet is open. Its Save button acts on this card only. */
    private static volatile CardModel shared;

    static void shareComment(CardModel model) {
        if (model == null) return;
        Activity activity = currentActivity();
        if (activity == null) return;
        String url = CommentMarkdown.permalinkUrl(model.permalink, model.postId, model.commentId);
        try {
            String path = Uri.parse(url).getPath();
            if (path != null && !path.isEmpty()) {
                shared = model;
                if (openNativeShareSheet(activity, path, model.commentId, model.postId)) return;
            }
        } catch (RuntimeException | LinkageError fallback) {
            Log.w(LOG_TAG, "Native share sheet unavailable (" + fallback.getClass().getSimpleName() + ")");
        }
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT, url);
        Intent chooser = Intent.createChooser(send, RecoveryInterceptor.label("comment_share"));
        activity.startActivity(chooser);
    }

    static final int SHARE_NO_SAVE = 0, SHARE_SAVE = 1, SHARE_UNSAVE = 2;

    /**
     * Which of Reddit's own Save and Unsave buttons its share sheet shows for {@code data}. Reddit offers them for
     * posts only. Read while the sheet composes, so a change here redraws the button.
     */
    public static int shareSaveButton(Object data) {
        try {
            CardModel model = sharedCard(data);
            if (model == null || !canSave(model)) return SHARE_NO_SAVE;
            observeVoteTick();
            return isSaved(model) ? SHARE_UNSAVE : SHARE_SAVE;
        } catch (RuntimeException | LinkageError failure) {
            Log.w(LOG_TAG, "Share save button unavailable (" + failure.getClass().getSimpleName() + ")");
            return SHARE_NO_SAVE;
        }
    }

    /** Reddit's Save or Unsave button in the share sheet. False leaves the tap to Reddit. */
    public static boolean shareSaveTapped(Object data, boolean save) {
        try {
            CardModel model = sharedCard(data);
            if (model == null) return false;
            toggleSaveComment(model, save);
            return true;
        } catch (RuntimeException | LinkageError failure) {
            Log.w(LOG_TAG, "Share save unavailable (" + failure.getClass().getSimpleName() + ")");
            return false;
        }
    }

    private static CardModel sharedCard(Object data) {
        CardModel model = shared;
        return model != null && enabled() && model.commentId.equals(sharedCommentId(data)) ? model : null;
    }

    static boolean canSave(CardModel model) {
        return PersonalLists.owner() != null && !ActivityBadges.readOnlyVote(model.commentId);
    }

    /** The saved state on screen: a tap still on its way, then the latest reply, then the card's own. */
    static boolean isSaved(CardModel model) {
        synchronized (CACHE_LOCK) {
            Boolean pending = SAVE_PENDING.get(model.commentId);
            if (pending != null) return pending;
        }
        Entry latest = cached(model.commentId);
        return latest != null ? latest.saved : model.saved;
    }

    static void toggleSaveComment(CardModel model, boolean save) {
        boolean signedIn = PersonalLists.owner() != null;
        Request template = voteTemplate;
        Object currentSession = Archive.session();
        String queryHash = updateCommentSaveQuery();
        if (!signedIn || model == null || model.commentId == null || !model.commentId.startsWith("t1_")
                || template == null || voteSession != currentSession
                || queryHash == null || queryHash.isEmpty()) {
            Activity activity = currentActivity();
            if (activity != null) {
                Toast.makeText(activity, RecoveryInterceptor.label("comment_save_failed"), Toast.LENGTH_SHORT).show();
            }
            return;
        }
        synchronized (CACHE_LOCK) {
            if (SAVE_PENDING.containsKey(model.commentId)) return;
            SAVE_PENDING.put(model.commentId, save);
        }
        bumpVoteTick();
        VOTE_POOL.execute(() -> {
            boolean ok = false;
            try {
                ok = CommentMutations.save(template, queryHash, model.commentId, save);
                if (ok && Archive.session() == currentSession) {
                    Entry existing = cached(model.commentId);
                    if (existing != null) {
                        putEntries(Collections.singletonMap(model.commentId, existing.withSaved(save)));
                    }
                }
            } catch (Exception failure) {
                Log.w(LOG_TAG, "Save mutation failed (" + failure.getClass().getSimpleName() + ")");
            }
            final boolean succeeded = ok;
            synchronized (CACHE_LOCK) {
                SAVE_PENDING.remove(model.commentId);
            }
            bumpVoteTick();
            MainThread.HANDLER.post(() -> {
                Activity activity = currentActivity();
                if (activity == null) return;
                String key = succeeded ? (save ? "comment_saved" : "comment_unsaved") : "comment_save_failed";
                Toast.makeText(activity, RecoveryInterceptor.label(key), Toast.LENGTH_SHORT).show();
            });
        });
    }

    /**
     * Compose entry point called from Reddit's profile/saved comment section composable.
     * Renders the Reddit Sans header/body view followed by Reddit's native Compose VoteButtonGroup
     * and ContentActionButton action bar. Returns {@code false} to fall back to Reddit's native row.
     */
    public static boolean render(Object sectionHolder, Object feedEvents, Object composer) {
        if (!enabled() || sectionHolder == null || composer == null) return false;
        try {
            Object[] fields = extractCard(sectionHolder);
            if (fields == null || fields.length < 10) return false;
            // Saved Comments (shouldShowOverflowMenu == true) stays untouched.
            if (Boolean.TRUE.equals(fields[8])) return false;

            observeVoteTick();
            ensureActionIcons(currentActivity());

            String postId = CommentProjection.asString(fields[0]);
            String commentId = CommentProjection.asString(fields[1]);
            String postTitle = CommentProjection.asString(fields[2]);
            String rawSubreddit = CommentProjection.asString(fields[3]);
            String timePosted = CommentProjection.asString(fields[4]);
            String scoreText = CommentProjection.asString(fields[5]);
            boolean hasUpvoted = Boolean.TRUE.equals(fields[6]);
            String preview = CommentProjection.asString(fields[7]);
            String fallbackMedia = CommentProjection.asString(fields[9]);

            Entry enriched = cached(commentId);
            String subreddit = CommentMarkdown.stripSubredditPrefix(
                    CommentProjection.firstNonEmpty(enriched == null ? null : enriched.subreddit, rawSubreddit));
            String subIcon = enriched != null && enriched.subredditIcon != null && !enriched.subredditIcon.isEmpty()
                    ? enriched.subredditIcon : SubredditPicker.iconUrl(subreddit);
            String author = enriched == null ? null : enriched.author;
            boolean isOP = enriched != null && enriched.isOP;
            String parentAuthor = enriched == null ? null : enriched.parentAuthor;
            boolean topLevel = enriched != null && enriched.parentId != null && enriched.parentId.startsWith("t3_");
            String body = CommentProjection.firstNonEmpty(enriched == null ? null : enriched.bodyMarkdown, preview);
            String media = CommentProjection.firstNonEmpty(enriched == null ? null : enriched.mediaUrl, fallbackMedia);
            MediaKind mediaKind = enriched != null && enriched.mediaUrl != null && !enriched.mediaUrl.isEmpty()
                    ? enriched.mediaKind
                    : (fallbackMedia != null && !fallbackMedia.isEmpty() ? MediaKind.VIDEO : MediaKind.NONE);
            int mediaWidth = enriched != null ? enriched.mediaWidth : 0;
            int mediaHeight = enriched != null ? enriched.mediaHeight : 0;
            int mediaCount = enriched != null && enriched.mediaCount > 0
                    ? enriched.mediaCount : (media != null && !media.isEmpty() ? 1 : 0);
            String permalink = enriched == null ? null : enriched.permalink;

            VoteOverride override;
            synchronized (CACHE_LOCK) {
                override = VOTE_OVERRIDES.get(commentId);
            }
            boolean hasScore = override != null ? override.hasScore : (enriched != null && enriched.hasScore);
            int score = override != null ? override.score : (enriched != null ? enriched.score : 0);
            String voteState = override != null ? override.voteState
                    : (enriched != null ? enriched.voteState : (hasUpvoted ? "UP" : "NONE"));
            boolean archived = (enriched != null && enriched.archived) || ActivityBadges.readOnlyVote(commentId);
            boolean canVote = !archived && PersonalLists.owner() != null;
            boolean saved = enriched != null && enriched.saved;

            final CardModel model = new CardModel(
                    postId, commentId, postTitle, subreddit, subIcon, author, isOP, parentAuthor, topLevel,
                    timePosted, body, media, mediaKind, mediaWidth, mediaHeight, mediaCount,
                    permalink, score, hasScore, scoreText, voteState, archived, canVote, saved);

            final Runnable openThread = () -> openComment(feedEvents, postId, commentId);
            final Runnable openCommunity = () -> {
                if (!subreddit.isEmpty()) openSubreddit(feedEvents, postId, commentId, subreddit);
            };
            final Runnable openMore = () -> CommentOverflow.showOverflowSheet(model, openThread, openCommunity);

            Function1<Object, Object> factory = contextObj -> {
                Context ctx = (Context) contextObj;
                ensureActionIcons(ctx);
                return new DetailedCommentView(ctx);
            };
            Function1<Object, Object> update = viewObj -> {
                ((DetailedCommentView) viewObj).bind(model, openThread, openCommunity, openMore);
                return RedditCompose.unit();
            };
            renderFullWidthAndroidView(factory, update, composer);

            final int voteDir = "UP".equals(model.voteState) ? 1 : ("DOWN".equals(model.voteState) ? -1 : 0);
            final String scoreLabel = model.hasScore
                    ? CommentMarkdown.formatScore(model.score)
                    : (model.scoreText != null && !model.scoreText.isEmpty() ? model.scoreText : "Vote");
            final String replyLabel = RecoveryInterceptor.label("comment_reply");
            final String shareLabel = RecoveryInterceptor.label("comment_share");

            final Function1<Object, Object> onVote = dirObj -> {
                String dir = dirObj == null ? "" : dirObj.toString();
                if ("Up".equalsIgnoreCase(dir)) handleNativeVote(model, "UP");
                else if ("Down".equalsIgnoreCase(dir)) handleNativeVote(model, "DOWN");
                return RedditCompose.unit();
            };
            final Function0<Object> onReply = () -> {
                openThread.run();
                return RedditCompose.unit();
            };
            final Function0<Object> onShare = () -> {
                shareComment(model);
                return RedditCompose.unit();
            };

            final Function2<Object, Integer, Object> scoreSlot = (c, f) -> {
                renderComposeText(scoreLabel, c);
                return RedditCompose.unit();
            };
            final int replyIcon = iconCommentRes;
            final int shareIcon = iconShareRes;
            final Function2<Object, Integer, Object> replyIconSlot = replyIcon == 0 ? null : (c, f) -> {
                renderComposeIcon(replyIcon, replyLabel, c);
                return RedditCompose.unit();
            };
            final Function2<Object, Integer, Object> shareIconSlot = shareIcon == 0 ? null : (c, f) -> {
                renderComposeIcon(shareIcon, shareLabel, c);
                return RedditCompose.unit();
            };

            // Collapsed Post-style action bar: [Vote pill] [Reply icon pill]  <-- weight(1f) -->  [Share icon pill]
            Function2<Object, Integer, Object> rowContent = (c, f) -> {
                renderVoteGroup(voteDir, onVote, scoreSlot, model.canVote, c);
                renderWidthSpacer(10.0f, c);
                renderActionButton(onReply, null, replyIconSlot, true, c);
                renderWeightSpacer(c);
                renderActionButton(onShare, null, shareIconSlot, true, c);
                return RedditCompose.unit();
            };
            renderActionRow(rowContent, onReply, composer);
            return true;
        } catch (RuntimeException | LinkageError failure) {
            Log.w(LOG_TAG, "Detailed comment fallback (" + failure.getClass().getSimpleName() + ")");
            return false;
        }
    }

    /**
     * Makes the views row under an own comment open that comment like the rest of its card. See More Insights keeps
     * its own tap. Returns {@code modifier} unchanged while Reddit's layout is on.
     */
    public static Object statsRow(Object modifier, Object feedEvents, String first, String second) {
        try {
            if (!enabled() || feedEvents == null || first == null || second == null) return modifier;
            final String comment = first.startsWith("t1_") ? first : second;
            final String post = first.startsWith("t1_") ? second : first;
            if (!comment.startsWith("t1_") || !post.startsWith("t3_")) return modifier;
            Function0<Object> open = () -> {
                openComment(feedEvents, post, comment);
                return RedditCompose.unit();
            };
            return clickable(modifier, open);
        } catch (RuntimeException | LinkageError failure) {
            Log.w(LOG_TAG, "Views row tap unavailable (" + failure.getClass().getSimpleName() + ")");
            return modifier;
        }
    }

    // ---- Enrichment network helpers ------------------------------------------------------------

    private static JSONObject fetchLiveComments(Interceptor.Chain chain, Request request, List<String> ids)
            throws Exception {
        JSONObject vars = new JSONObject()
                .put("ids", new JSONArray(ids))
                .put("includePremiumAvatarTreatment", false)
                .put("commentAnnotationTypes", new JSONArray());
        return SavedPages.query(chain, request, "LiveCommentsByIds", ProfileSearch.personalCommentsQuery(), vars);
    }

    private static JSONObject fetchPosts(Interceptor.Chain chain, Request request, Set<String> ids)
            throws Exception {
        JSONObject vars = new JSONObject()
                .put("ids", new JSONArray(ids))
                .put("includeSubredditInPosts", true)
                .put("includeDeletedPosts", true);
        return SavedPages.query(chain, request, "PostsByIds", ProfileSearch.personalPostsQuery(), vars);
    }

    private static JSONObject fetchSearchComments(Interceptor.Chain chain, Request request, String author)
            throws Exception {
        String hash = searchCommentsQuery();
        if (hash == null || hash.isEmpty()) return null;
        JSONObject vars = new JSONObject()
                .put("query", "author:\"" + author + "\"")
                .put("productSurface", "android")
                .put("pageSize", 50)
                .put("sort", "NEW")
                .put("afterCursor", JSONObject.NULL);
        return SavedPages.query(chain, request, "SearchComments", hash, vars);
    }

    private static ExecutorService daemonPool(String name, int size) {
        return Executors.newFixedThreadPool(size, runnable -> {
            Thread t = new Thread(runnable, name);
            t.setDaemon(true);
            return t;
        });
    }

    private static <T> Future<T> submit(ExecutorService pool, java.util.concurrent.Callable<T> work) {
        try {
            return pool.submit(work);
        } catch (java.util.concurrent.RejectedExecutionException busy) {
            return null;
        }
    }

    private static <T> T await(Future<T> future, long deadline) throws InterruptedException {
        if (future == null) return null;
        try {
            return future.get(Math.max(0L, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
        } catch (java.util.concurrent.TimeoutException | java.util.concurrent.ExecutionException ignored) {
            return null;
        }
    }

    // ---- Patch-replaced bridges (DetailedComments.kt) ------------------------------------------

    private static Object[] extractCard(Object sectionHolder) { return null; }

    private static void renderFullWidthAndroidView(Object factory, Object update, Object composer) {}

    private static void renderActionRow(Object contentSlot, Object onClick, Object composer) {}

    /** The views row's own base modifier, passed through {@link #statsRow}. */
    public static Object statsRowOf(Object section, Object feedEvents) { return null; }

    /** {@code modifier} with a tap on its whole area. */
    private static Object clickable(Object modifier, Object onClick) { return modifier; }

    private static void renderVoteGroup(int direction, Object onVote, Object scoreSlot, boolean enabled, Object composer) {}

    private static void renderActionButton(Object onClick, Object labelSlot, Object iconSlot, boolean bordered, Object composer) {}

    private static void renderWidthSpacer(float widthDp, Object composer) {}

    private static void renderWeightSpacer(Object composer) {}

    private static void renderComposeText(String text, Object composer) {}

    private static void renderComposeIcon(int resId, String contentDesc, Object composer) {}

    private static Object createMutableState(Object initial) { return null; }

    private static Object readMutableState(Object state) { return null; }

    private static void writeMutableState(Object state, Object value) {}

    private static void openComment(Object feedEvents, String postId, String commentId) {}

    private static void openSubreddit(Object feedEvents, String postId, String commentId, String subredditName) {}

    /** The comment a share sheet was opened for, or null when it shares something else. */
    private static String sharedCommentId(Object data) { return null; }

    private static boolean openNativeShareSheet(Object context, String permalinkPath, String commentId, String postId) {
        return false;
    }

    static String searchCommentsQuery() { return null; }

    private static Map<String, String> collectMissingSubredditIds(JSONObject postsData, JSONObject searchData,
                                                                Map<String, Entry> merged) {
        Map<String, String> missing = new LinkedHashMap<>();
        Map<String, JSONObject> postsById = CommentProjection.indexById(postsData, "postsInfoByIds");
        Map<String, JSONObject> searchById = CommentProjection.indexSearchComments(searchData);
        for (Entry entry : merged.values()) {
            if (entry.subredditIcon != null && !entry.subredditIcon.isEmpty()) continue;
            if (entry.subreddit != null && !SubredditPicker.iconUrl(entry.subreddit).isEmpty()) continue;
            JSONObject post = postsById.get(entry.postId);
            JSONObject sub = post == null ? null : post.optJSONObject("subreddit");
            if (sub == null) {
                JSONObject search = searchById.get(entry.commentId);
                JSONObject sPost = search == null ? null : search.optJSONObject("postInfo");
                sub = sPost == null ? null : sPost.optJSONObject("subreddit");
            }
            if (sub == null) continue;
            String subId = sub.optString("id", "");
            if (subId.startsWith("t5_")) {
                String name = CommentProjection.firstNonEmpty(entry.subreddit, CommentProjection.nullableString(sub, "name"));
                if (name != null && !name.isEmpty()) missing.put(subId, name);
            }
        }
        return missing;
    }

    static String updateCommentVoteQuery() { return null; }

    static String updateCommentSaveQuery() { return null; }
}
