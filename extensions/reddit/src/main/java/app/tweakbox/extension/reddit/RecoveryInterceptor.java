package app.tweakbox.extension.reddit;

import android.content.Context;
import android.util.Log;
import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Fills Reddit's own replies with content Reddit hides or no longer serves (ADR 0019), so Reddit's own screens draw it:
 * search signed out, deleted comments in threads, and hidden profile comments. Replies it cannot read pass unchanged.
 */
final class RecoveryInterceptor implements Interceptor {
    private static final String LOG_TAG = "TweakboxRecover";
    /** Search operations sent signed out when that switch is on. */
    static final Set<String> SEARCH = new HashSet<>(Arrays.asList(
            "SearchPosts", "SearchComments", "SearchPeople", "DynamicSearch", "SearchDynamicTypeahead"));
    /** Replies whose structure is logged once, to build the next recovery surfaces. */
    private static final Set<String> SHAPES = new HashSet<>(Arrays.asList(
            "UserProfileDetails", "SubredditInfoByName", "SubredditFeedSdui", "SubmittedPostsFeedSdui", "PostsByIds"));
    /** How long a thread waits for the archive before Reddit's own placeholders are shown. */
    private static final long THREAD_WAIT_MS = 2500;
    private static final long PROFILE_WAIT_MS = 6000;
    private static final long MAX_REPLY_BYTES = 8L * 1024 * 1024;
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    private static final ExecutorService WORK = new java.util.concurrent.ThreadPoolExecutor(0, 2, 30, TimeUnit.SECONDS,
            new java.util.concurrent.SynchronousQueue<>(), runnable -> {
        Thread thread = new Thread(runnable, "tweakbox-recover");
        thread.setDaemon(true);
        return thread;
    });
    private static final Set<String> SHAPED = Collections.synchronizedSet(new HashSet<>());

    static boolean isolatedRead(String op) {
        if (SEARCH.contains(op)) return on(ExtraFeatures.SIGNED_OUT_SEARCH) && !SignedOutEntry.isLoggedOut();
        if (ThreadRecovery.OPERATIONS.contains(op)) return archiveOn(ExtraFeatures.RECOVER_THREADS);
        return ProfileRecovery.COMMENTS.equals(op) && archiveOn(ExtraFeatures.RECOVER_PROFILES);
    }

    @Override
    public Response intercept(Chain chain) throws IOException {
        Request request = chain.request();
        String op = SignedOutInterceptor.operation(request);
        if (op == null || !request.url().isHttps() || !"gql-fed.reddit.com".equals(request.url().host())) {
            return chain.proceed(request);
        }
        boolean searching = SEARCH.contains(op);
        boolean profile = ProfileRecovery.COMMENTS.equals(op);
        boolean diagnose = SHAPES.contains(op) && on(ExtraFeatures.SHAPES);
        boolean recover = isolatedRead(op);
        if (searching && recover && request.header(SignedOutInterceptor.ROUTE_HEADER) == null) {
            return signedOutSearch(chain, request, op);
        }
        JSONObject variables = null;
        if (!recover && !diagnose && !profile) return chain.proceed(request);
        Archive archive = Archive.session();
        if (profile) {
            JSONObject payload = requestJson(request);
            variables = payload == null ? null : payload.optJSONObject("variables");
            if (variables != null && variables.optString("after", "").startsWith(ProfileRecovery.CURSOR)) {
                // Never send a local cursor to Reddit, even after disabling the archive or changing accounts.
                return continuation(request, archive, variables, recover);
            }
        }
        Response original = chain.proceed(request);
        if ((!recover && !diagnose) || searching) return original;
        try {
            JSONObject reply = readJson(original);
            if (reply == null) return original;
            if (diagnose) {
                String shape = ReplyShape.of(reply.optJSONObject("data"));
                synchronized (SHAPED) {
                    if (SHAPED.size() < 32 && SHAPED.add(op + shape)) Log.i(LOG_TAG, "Shape " + op + " " + shape);
                }
                return original;
            }
            if (!archive.active() || reply.has("errors") || !reply.has("data")) return original;
            if (profile) {
                if (variables == null || !variables.isNull("after")) return original;
                String user = ProfileRecovery.username(variables);
                JSONObject connection = ProfileRecovery.emptyConnection(reply);
                if (user == null || connection == null) return original;
                String id = reply.getJSONObject("data").getJSONObject("redditorInfoByName").optString("id", "");
                if (!archive.remember(id, user) || !fillProfile(archive, user, 0, connection)) return original;
                ProfileRecovery.bindCursor(connection, id);
            } else {
                ThreadRecovery.Plan plan = ThreadRecovery.plan(reply.optJSONObject("data"));
                if (plan.gaps.isEmpty() || plan.postId == null) return original;
                String label = marker();
                Future<Integer> work = WORK.submit(() -> {
                    if (!archive.active() || !on(ExtraFeatures.RECOVER_THREADS)) return 0;
                    Map<String, JSONObject> ids = archive.byIds(Archive.Kind.COMMENT, plan.ids());
                    long[] range = plan.template == null ? null : plan.window();
                    List<JSONObject> window = range == null || !on(ExtraFeatures.RECOVER_THREADS) ? null
                            : archive.threadWindow(plan.postId, range[0], range[1], 3);
                    return ThreadRecovery.apply(plan, ids, window, label);
                });
                if (work.get(THREAD_WAIT_MS, TimeUnit.MILLISECONDS) == 0 || !on(ExtraFeatures.RECOVER_THREADS)) {
                    return original;
                }
            }
            return archive.active() ? withBody(original, reply.toString()) : original;
        } catch (Exception failed) {
            if (failed instanceof InterruptedException) Thread.currentThread().interrupt();
            Log.w(LOG_TAG, "Recovery skipped for " + op + " (" + failed.getClass().getSimpleName() + ")");
            return original;
        }
    }

    private static Response signedOutSearch(Chain chain, Request request, String op) throws IOException {
        Response anonymous = null;
        try {
            anonymous = SignedOutInterceptor.anonymous(chain, request);
            if (anonymous != null && anonymous.code() == 200) {
                String head = anonymous.peekBody(1024).string();
                if (head.matches("(?s).*\"data\"\\s*:\\s*\\{.*")) return anonymous;
            }
        } catch (IOException | RuntimeException offline) {
            Log.w(LOG_TAG, "Public search failed for " + op);
        }
        if (anonymous != null) anonymous.close();
        return chain.proceed(request);
    }

    private static boolean fillProfile(Archive archive, String user, long before, JSONObject connection)
            throws Exception {
        Future<List<JSONObject>> work = WORK.submit(() -> !on(ExtraFeatures.RECOVER_PROFILES) ? null
                : archive.page(Archive.Kind.COMMENT, user, null, before));
        List<JSONObject> records = work.get(PROFILE_WAIT_MS, TimeUnit.MILLISECONDS);
        if (records == null || records.isEmpty() || !archive.active() || !on(ExtraFeatures.RECOVER_PROFILES)) {
            return false;
        }
        return ProfileRecovery.fill(connection, records, marker(), user, before) > 0;
    }

    /** Local paging reuses the Redditor id from the original reply, with no repeat first-page call. */
    private static Response continuation(Request request, Archive archive, JSONObject variables, boolean recover)
            throws IOException {
        try {
            String user = ProfileRecovery.username(variables);
            long before = ProfileRecovery.archiveBefore(variables);
            String cursor = variables.optString("after").substring(ProfileRecovery.CURSOR.length());
            String id = cursor.substring(0, Math.max(0, cursor.indexOf(':')));
            JSONObject connection = new JSONObject();
            ProfileRecovery.fill(connection, Collections.emptyList(), null);
            if (recover && before > 0 && user != null && archive.validCursor(id, user)) {
                try {
                    fillProfile(archive, user, before, connection);
                    ProfileRecovery.bindCursor(connection, id);
                } catch (Exception failed) {
                    if (failed instanceof InterruptedException) Thread.currentThread().interrupt();
                    Log.w(LOG_TAG, "Archive page unavailable");
                }
            }
            JSONObject profile = new JSONObject().put("__typename", "Redditor").put("id", id).put("comments", connection);
            JSONObject reply = new JSONObject().put("data", new JSONObject().put("redditorInfoByName", profile));
            return new Response.Builder().request(request).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK")
                    .header("Cache-Control", "no-store").body(ResponseBody.create(reply.toString(), JSON)).build();
        } catch (org.json.JSONException invalid) {
            throw new IOException("Cannot build profile page", invalid);
        }
    }

    // ---- Helpers ----------------------------------------------------------------------------------------------------

    private static boolean on(String key) {
        return ExtraFeatures.read(key);
    }

    private static boolean archiveOn(String key) {
        return ExtraFeatures.archive() && ExtraFeatures.read(key) && !Archive.coolingDown();
    }

    /** Peek only. Any failed recovery returns the original, still readable response. */
    private static JSONObject readJson(Response response) throws IOException {
        if (response.code() != 200) return null;
        ResponseBody body = response.body();
        if (body == null || body.contentLength() > MAX_REPLY_BYTES) return null;
        MediaType type = body.contentType();
        if (type != null && !"json".equals(type.subtype())) return null;
        String head = response.peekBody(1).string();
        if (!head.startsWith("{")) return null;
        try {
            ResponseBody peek = response.peekBody(MAX_REPLY_BYTES + 1);
            return peek.contentLength() > MAX_REPLY_BYTES ? null : new JSONObject(peek.string());
        } catch (org.json.JSONException notJson) {
            return null;
        }
    }

    private static Response withBody(Response response, String json) {
        ResponseBody old = response.body();
        MediaType type = old != null && old.contentType() != null ? old.contentType() : JSON;
        Response replacement = response.newBuilder().header("Cache-Control", "no-store")
                .removeHeader("Content-Length")
                .removeHeader("Content-Encoding")
                .body(ResponseBody.create(json, type)).build();
        if (old != null) old.close();
        return replacement;
    }

    private static JSONObject requestJson(Request request) {
        RequestBody body = request.body();
        if (body == null) return null;
        try {
            if (body.isOneShot() || body.isDuplex() || body.contentLength() > 256 * 1024) return null;
            Buffer buffer = new Buffer();
            body.writeTo(buffer);
            return new JSONObject(buffer.readUtf8());
        } catch (Exception unreadable) {
            return null;
        }
    }

    private static String marker() {
        Context context = SignedOutSession.appContext();
        if (context != null) {
            int id = context.getResources().getIdentifier(
                    "tweakbox_reddit_recovered_marker", "string", context.getPackageName());
            if (id != 0) return context.getString(id);
        }
        return "Recovered from the archive";
    }
}
