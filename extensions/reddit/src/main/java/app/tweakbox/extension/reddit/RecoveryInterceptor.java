package app.tweakbox.extension.reddit;

import android.content.Context;
import android.util.Log;
import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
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
 * thread comments, profiles and archived community feeds. Replies it cannot read pass unchanged.
 */
final class RecoveryInterceptor implements Interceptor {
    private static final String LOG_TAG = "TweakboxRecover";
    /** Replies whose structure is logged once, to build the next recovery surfaces. */
    private static final Set<String> SHAPES = new HashSet<>(Arrays.asList(
            "UserProfileDetails", "SubredditInfoByName", "SubredditFeedSdui", "SubmittedPostsFeedSdui", "PostsByIds"));
    /** How long a thread waits for the archive before Reddit's own placeholders are shown. */
    private static final long THREAD_WAIT_MS = 2500;
    private static final long PROFILE_WAIT_MS = 12000;
    private static final long MAX_REPLY_BYTES = 8L * 1024 * 1024;
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    private static final ExecutorService WORK = new java.util.concurrent.ThreadPoolExecutor(0, 6, 30, TimeUnit.SECONDS,
            new java.util.concurrent.SynchronousQueue<>(), runnable -> {
        Thread thread = new Thread(runnable, "tweakbox-recover");
        thread.setDaemon(true);
        return thread;
    });
    private static final Set<String> SHAPED = Collections.synchronizedSet(new HashSet<>());

    static boolean isolatedRead(String op) {
        if (ThreadRecovery.OPERATIONS.contains(op)) return archiveOn(ExtraFeatures.RECOVER_THREADS);
        return ActivityRecovery.enabled(op);
    }

    @Override
    public Response intercept(Chain chain) throws IOException {
        Request request = chain.request();
        String op = SignedOutInterceptor.operation(request);
        String host = request.url().host();
        if (op == null || !request.url().isHttps()
                || (!"gql-fed.reddit.com".equals(host) && !"cf.gql-fed.reddit.com".equals(host))) {
            return chain.proceed(request);
        }
        return interceptRecovering(chain, request, op);
    }

    private Response interceptRecovering(Chain chain, Request request, String op) throws IOException {
        if (ArchivePages.OPERATIONS.contains(op)) {
            return ArchivePages.enabled() && !Archive.coolingDown() ? archivePage(chain, request, op)
                    : chain.proceed(request);
        }
        boolean activity = ActivityRecovery.handles(op);
        boolean diagnose = SHAPES.contains(op) && on(ExtraFeatures.SHAPES);
        boolean recover = isolatedRead(op);
        JSONObject variables = null;
        if (!recover && !diagnose && !ActivityRecovery.feed(op)) return chain.proceed(request);
        Archive archive = Archive.session();
        if (activity) {
            RequestBody body = request.body();
            if (body != null && !body.isOneShot() && !body.isDuplex() && body.contentLength() <= 256 * 1024) {
                try {
                    byte[] raw = TweakboxNetwork.requestBytes(body);
                    request = request.newBuilder()
                            .method(request.method(), RequestBody.create(raw, body.contentType()))
                            .build();
                    JSONObject payload = parseJsonBytes(raw);
                    variables = payload == null ? null : payload.optJSONObject("variables");
                } catch (Exception unreadable) {
                    Log.w(LOG_TAG, "Request body unreadable for " + op + " (" + unreadable.getClass().getSimpleName() + ")");
                }
            }
            if (ActivityRecovery.feed(op) && variables != null && variables.optString("after", "").startsWith(ProfileRecovery.CURSOR)) {
                // Never send a local cursor to Reddit, even after disabling the archive or changing accounts.
                return continuation(chain, request, archive, op, variables, recover);
            }
        }
        boolean useAnonymous = false;
        if (activity && recover && (ActivityRecovery.POSTS.equals(op) || ProfileRecovery.COMMENTS.equals(op))) {
            String target = ActivityRecovery.name(op, variables);
            useAnonymous = target != null && archive.activity.isViewerBlocked(target);
        }
        Response original;
        if (useAnonymous) {
            Response anon = SignedOutInterceptor.anonymous(chain, request);
            original = anon != null ? anon : chain.proceed(request);
        } else {
            original = chain.proceed(request);
        }
        if (!recover && !diagnose) return original;
        try {
            JSONObject reply = readJson(original);
            if (reply == null) return original;
            if (recover && ActivityRecovery.USER.equals(op) && !reply.has("errors")
                    && ActivityHeaders.viewerBlocked(reply.optJSONObject("data"))) {
                String blockedName = ActivityRecovery.name(op, variables);
                if (blockedName != null) {
                    archive.activity.markViewerBlocked(blockedName);
                    // Close the live stream before issuing a second call on the same OkHttp chain.
                    original = withBody(original, reply.toString());
                    Response anon = SignedOutInterceptor.anonymous(chain, request);
                    if (anon != null && anon.code() == 200) {
                        JSONObject anonReply = readJson(anon);
                        if (anonReply != null && !anonReply.has("errors") && anonReply.has("data")) {
                            original.close();
                            original = anon;
                            reply = anonReply;
                        } else {
                            anon.close();
                        }
                    } else if (anon != null) {
                        anon.close();
                    }
                }
            }
            if (diagnose) {
                String shape = ReplyShape.of(reply.optJSONObject("data"));
                synchronized (SHAPED) {
                    if (SHAPED.size() < 32 && SHAPED.add(op + shape)) Log.i(LOG_TAG, "Shape " + op + " " + shape);
                }
            }
            if (!recover || reply.has("errors") || !reply.has("data") || Archive.session() != archive) return original;
            if (activity) {
                final JSONObject vars = variables;
                final JSONObject data = reply.optJSONObject("data");
                AuthorIcons icons = AuthorIcons.forRequest(chain, request);
                Future<Boolean> work = WORK.submit(() -> icons.run(() -> archive == Archive.session()
                        && ActivityRecovery.enabled(op) && archive.activity.apply(archive, op, vars, data)));
                if (!work.get(PROFILE_WAIT_MS, TimeUnit.MILLISECONDS) || archive != Archive.session()
                        || !ActivityRecovery.enabled(op)) return original;
                return withBody(original, reply.toString());
            } else {
                if (!archive.active()) return original;
                ThreadRecovery.Plan plan = ThreadRecovery.plan(reply.optJSONObject("data"));
                if (plan.gaps.isEmpty() || plan.postId == null) return original;
                String label = label("recovered_marker");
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

    /** Posts Reddit no longer serves: its post lookups, page header and comments, filled from the archive. */
    private static Response archivePage(Chain chain, Request request, String op) throws IOException {
        Object[] read = readVariables(request, op);
        request = (Request) read[0];
        JSONObject variables = (JSONObject) read[1];
        Response original = chain.proceed(request);
        if (variables == null) return original;
        try {
            JSONObject reply = readJson(original);
            JSONObject data = reply == null ? null : reply.optJSONObject("data");
            if (data == null) return original;
            Archive archive = Archive.session();
            AuthorIcons icons = AuthorIcons.forRequest(chain, request);
            Future<Boolean> work = WORK.submit(() -> icons.run(() -> ArchivePages.apply(archive, op, variables,
                    data, icons)));
            if (!work.get(PROFILE_WAIT_MS, TimeUnit.MILLISECONDS) || !archive.active()) return original;
            reply.remove("errors");
            return withBody(original, reply.toString());
        } catch (Exception failed) {
            if (failed instanceof InterruptedException) Thread.currentThread().interrupt();
            Log.w(LOG_TAG, "Recovery skipped for " + op + " (" + failed.getClass().getSimpleName() + ")");
            return original;
        }
    }

    /** The request, rebuilt so its body can be sent after reading it, and its GraphQL variables (or null). */
    private static Object[] readVariables(Request request, String op) {
        RequestBody body = request.body();
        if (body == null || body.isOneShot() || body.isDuplex()) return new Object[]{request, null};
        try {
            if (body.contentLength() > 256 * 1024) return new Object[]{request, null};
            byte[] raw = TweakboxNetwork.requestBytes(body);
            Request copy = request.newBuilder()
                    .method(request.method(), RequestBody.create(raw, body.contentType()))
                    .build();
            JSONObject payload = parseJsonBytes(raw);
            return new Object[]{copy, payload == null ? null : payload.optJSONObject("variables")};
        } catch (Exception unreadable) {
            Log.w(LOG_TAG, "Request body unreadable for " + op + " (" + unreadable.getClass().getSimpleName() + ")");
            return new Object[]{request, null};
        }
    }

    private static Response continuation(Chain chain, Request request, Archive archive, String op,
                                         JSONObject variables, boolean recover) throws IOException {
        try {
            JSONObject data = null;
            if (recover) {
                try {
                    AuthorIcons icons = AuthorIcons.forRequest(chain, request);
                    Future<JSONObject> work = WORK.submit(() -> icons.run(() -> archive.activity.continuation(
                            archive, op, variables, archive == Archive.session() && ActivityRecovery.enabled(op))));
                    data = work.get(PROFILE_WAIT_MS, TimeUnit.MILLISECONDS);
                } catch (Exception failed) {
                    if (failed instanceof InterruptedException) Thread.currentThread().interrupt();
                    Log.w(LOG_TAG, "Activity page unavailable");
                }
            }
            if (data == null || archive != Archive.session() || !ActivityRecovery.enabled(op)) {
                data = ActivityRows.page(op, "", new JSONObject().put("edges", new org.json.JSONArray())
                        .put("dist", 0).put("pageInfo", ActivityRows.pageInfo(null)));
            }
            JSONObject reply = new JSONObject().put("data", data);
            return new Response.Builder().request(request).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK")
                    .header("Cache-Control", "no-store").body(ResponseBody.create(reply.toString(), JSON)).build();
        } catch (org.json.JSONException invalid) {
            throw new IOException("Cannot build activity page", invalid);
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
        if (type != null && !"json".equals(type.subtype()) && !type.subtype().endsWith("+json")) return null;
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

    private static JSONObject parseJsonBytes(byte[] raw) {
        if (raw == null || raw.length == 0) return null;
        try {
            byte[] decoded = raw;
            if (raw.length >= 2 && (raw[0] & 0xff) == 0x1f && (raw[1] & 0xff) == 0x8b) {
                try (java.util.zip.GZIPInputStream gzip = new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(raw));
                     java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
                    byte[] chunk = new byte[4096];
                    int n;
                    int total = 0;
                    while ((n = gzip.read(chunk)) >= 0) {
                        total += n;
                        if (total > 512 * 1024) return null;
                        out.write(chunk, 0, n);
                    }
                    decoded = out.toByteArray();
                }
            }
            return new JSONObject(new String(decoded, java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception unreadable) {
            return null;
        }
    }

    static String label(String suffix) {
        Context context = SignedOutSession.appContext();
        if (context != null) {
            int id = context.getResources().getIdentifier(
                    "tweakbox_reddit_" + suffix, "string", context.getPackageName());
            if (id != 0) return context.getString(id);
        }
        return suffix.replace('_', ' ');
    }
}
