package app.tweakbox.extension.reddit;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;
import android.util.Log;
import android.view.View;
import android.widget.Toast;
import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.json.JSONObject;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Locale;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Shared anonymous loid token client (S4, ADR 0013) and native OkHttp routing scope for
 * viewing Reddit posts signed out inside Reddit's own {@code PostDetailPagerScreen}.
 *
 * When a signed-out {@code PostDetailPagerScreen} is active, {@link SignedOutInterceptor}
 * swaps {@code Authorization: Bearer <loidToken>} and strips signed-in cookies/identity headers
 * on read-only post/comment/subreddit/user requests while leaving background signed-in traffic
 * untouched and blocking write mutations.
 */
@SuppressWarnings("unused")
public final class SignedOutSession {
    private static final String LOG_TAG = "TweakboxSignedOut";
    private static final String LOID_TOKEN_URL = "https://www.reddit.com/auth/v2/oauth/access-token/loid";
    private static final String LOID_TOKEN_BODY = "{\"scopes\":[\"*\",\"email\",\"pii\",\"adsread\",\"adsedit\"]}";
    private static final MediaType JSON_MEDIA_TYPE = MediaType.parse("application/json; charset=utf-8");

    private static final long ARM_TTL_MS = 10_000L;
    private static final long TOKEN_SAFETY_MARGIN_MS = 60_000L;
    private static final long READ_ONLY_TOAST_COOLDOWN_MS = 1_500L;

    private static final Object STATE_LOCK = new Object();
    private static final Object TOKEN_LOCK = new Object();
    private static final Set<Object> SIGNED_OUT_SCREENS = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<Object> REDIRECTED_SCREENS = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService TOKEN_IO = Executors.newSingleThreadExecutor();
    private static final Interceptor INTERCEPTOR = new SignedOutInterceptor();
    private static final ThreadLocal<Boolean> BUILDING_TOKEN_CLIENT = new ThreadLocal<>();

    // Dedicated cookie-free client used solely to fetch anonymous loid OAuth JWTs.
    private static final OkHttpClient TOKEN_HTTP = buildTokenClient();

    private static volatile Context appContext;
    private static volatile Object activeScreen;
    private static volatile WeakReference<Object> currentNormalScreen = new WeakReference<>(null);
    private static volatile WeakReference<View> currentNormalView = new WeakReference<>(null);
    private static volatile long armedUntilMs;
    private static volatile String cachedToken;
    private static volatile long cachedTokenExpiryMs;
    private static volatile long lastToastMs;

    private SignedOutSession() {}

    private static OkHttpClient buildTokenClient() {
        BUILDING_TOKEN_CLIENT.set(Boolean.TRUE);
        try {
            return new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .writeTimeout(10, TimeUnit.SECONDS)
                .build();
        } finally {
            BUILDING_TOKEN_CLIENT.remove();
        }
    }

    static void bindContext(Context context) {
        if (context != null) {
            appContext = context.getApplicationContext();
        }
    }

    static Context appContext() {
        return appContext;
    }

    /** Arms signed-out mode for the next native {@code PostDetailPagerScreen} and pre-warms the loid token. */
    static void arm(Context context) {
        bindContext(context);
        synchronized (STATE_LOCK) {
            armedUntilMs = SystemClock.elapsedRealtime() + ARM_TTL_MS;
        }
        final Context ctx = appContext;
        if (ctx != null) {
            TOKEN_IO.execute(() -> fetchAnonymousToken(ctx, false));
        }
    }

    /** Arms signed-out mode when auto-open mature is enabled and the target {@code Link} is 18+ and non-ad. */
    public static boolean maybeArmForMatureLink(Context context, Object link) {
        try {
            if (context != null) bindContext(context);
            if (link == null || isActive() || SignedOutEntry.isLoggedOut()) return false;
            if (!SignedOutSettings.isAutoOpenMatureEnabled(context)) return false;
            if (!SignedOutEntry.isLinkOver18(link) || SignedOutEntry.isLinkPromoted(link)) return false;
            Log.i(LOG_TAG, "Auto-armed signed-out view for mature post");
            arm(context);
            return true;
        } catch (Throwable t) {
            Log.w(LOG_TAG, "maybeArmForMatureLink failed (" + t.getClass().getSimpleName() + ")");
            return false;
        }
    }

    /** Arms signed-out mode for feed taps carrying a {@code Link} wrapper param. */
    public static boolean maybeArmForFeedLink(Context context, Object feedLinkParams) {
        if (feedLinkParams == null) return false;
        try {
            return maybeArmForMatureLink(context, readFeedLinkFromParams(feedLinkParams));
        } catch (Throwable t) {
            Log.w(LOG_TAG, "maybeArmForFeedLink failed (" + t.getClass().getSimpleName() + ")");
            return false;
        }
    }

    /** Distinguish a Compose error frame from the earlier model notification. */
    public static void onPostErrorComposed() {
        SignedOutTransition.trace("error composed", currentNormalView.get(), isActive());
        onMatureContentDetectedInPostDetail();
    }

    /**
     * Fallback for posts opened without an up-front {@code Link} (deep links, notifications, search-by-ID):
     * when Post Detail classifies the loaded post as mature while auto-open is enabled, replaces the
     * attached {@code PostDetailPagerScreen} in-place with a signed-out instance.
     */
    public static void onMatureContentDetectedInPostDetail() {
        try {
            if (isActive() || SignedOutEntry.isLoggedOut()) return;
            if (!SignedOutSettings.isAutoOpenMatureEnabled(appContext)) return;
            // A worker notification must not claim the screen before the UI callback
            // can cover it. Keep deduplication and drawing on the same thread.
            if (Looper.myLooper() != Looper.getMainLooper()) {
                WeakReference<View> source = currentNormalView;
                MAIN.post(() -> {
                    if (currentNormalView == source) onMatureContentDetectedInPostDetail();
                });
                return;
            }
            final Object screen;
            final View view;
            synchronized (STATE_LOCK) {
                screen = currentNormalScreen.get();
                view = currentNormalView.get();
                if (screen == null || view == null || SIGNED_OUT_SCREENS.contains(screen)
                    || REDIRECTED_SCREENS.contains(screen)) {
                    return;
                }
                REDIRECTED_SCREENS.add(screen);
            }
            // The Compose error callback can run inside the very frame that draws the error.
            // Cover synchronously there, but defer navigation until composition has finished.
            SignedOutTransition transition = new SignedOutTransition(view);
            transition.show();
            MAIN.post(() -> {
                boolean replaced = false;
                try {
                    if (isActive() || currentNormalScreen.get() != screen || currentNormalView.get() != view
                            || !view.isAttachedToWindow()) return;
                    Context ctx = SignedOutEntry.findActivity(view.getContext());
                    if (ctx == null) ctx = view.getContext();
                    if (ctx == null) return;
                    Log.i(LOG_TAG, "Auto-reopening mature PostDetailPagerScreen in signed-out view");
                    arm(ctx);
                    replacePostDetailScreen(ctx, screen);
                    replaced = true;
                } catch (Throwable t) {
                    Log.w(LOG_TAG, "Auto-reopen mature PostDetail failed (" + t.getClass().getSimpleName() + ")");
                } finally {
                    if (!replaced) transition.clear();
                }
            });
        } catch (Throwable t) {
            Log.w(LOG_TAG, "onMatureContentDetectedInPostDetail failed (" + t.getClass().getSimpleName() + ")");
        }
    }

    /** Called by patch hook at the end of {@code PostDetailPagerScreen.<init>(Bundle)}. */
    public static void onScreenCreated(Object screen) {
        if (screen == null) return;
        synchronized (STATE_LOCK) {
            if (armedUntilMs > 0L && SystemClock.elapsedRealtime() <= armedUntilMs) {
                armedUntilMs = 0L;
                SIGNED_OUT_SCREENS.add(screen);
                activeScreen = screen;
                Log.i(LOG_TAG, "Bound signed-out mode to PostDetailPagerScreen");
                return;
            }
        }
        // Any new normal screen means we are leaving the signed-out one: drop the pill now so it
        // cannot ride along with the transition.
        SignedOutEntry.hideBadge();
    }

    /** Called by patch hook on {@code PostDetailPagerScreen.onAttach(View)}. */
    public static void onScreenAttached(Object screen, View view) {
        if (view != null) bindContext(view.getContext());
        if (screen == null) return;
        boolean signedOut;
        synchronized (STATE_LOCK) {
            signedOut = SIGNED_OUT_SCREENS.contains(screen);
            if (signedOut) {
                activeScreen = screen;
            } else {
                currentNormalScreen = new WeakReference<>(screen);
                currentNormalView = new WeakReference<>(view);
            }
        }
        if (view != null) {
            SignedOutTransition.trace("attached", view, signedOut);
            if (signedOut) {
                SignedOutTransition.onReplacementAttached(currentNormalView.get(), view);
                SignedOutEntry.attachBadge(view);
            } else {
                // Normal screen took over: never let the pill survive the transition.
                SignedOutEntry.detachBadge(view);
            }
        }
    }

    /** Called by patch hook on {@code PostDetailPagerScreen.onDetach(View)}. */
    public static void onScreenDetached(Object screen, View view) {
        if (screen == null) return;
        boolean cleared = false;
        synchronized (STATE_LOCK) {
            if (activeScreen == screen) {
                activeScreen = null;
                cleared = true;
                Log.i(LOG_TAG, "Cleared signed-out mode on PostDetailPagerScreen detach");
            }
            if (currentNormalScreen.get() == screen) {
                currentNormalScreen = new WeakReference<>(null);
                currentNormalView = new WeakReference<>(null);
            }
        }
        SignedOutTransition.trace("detached", view, cleared);
        if (cleared) {
            SignedOutEntry.detachBadge(view);
        }
    }

    /** True while a signed-out {@code PostDetailPagerScreen} is active. */
    public static boolean isActive() {
        return activeScreen != null;
    }

    /**
     * True when the client should report mature content as not mature. While signed-out routing is
     * live this removes the age-gate overlay; while it is only armed (auto-open mature) it prevents
     * the overlay from flashing on the normal screen during the swap to the signed-out instance.
     */
    public static boolean shouldSuppressMature() {
        return isActive() || SignedOutSettings.isAutoOpenMatureEnabled(appContext);
    }

    /**
     * Called by patch hook on {@code OkHttpClient.Builder.build()}, positioning our interceptor
     * after Reddit's auth/header interceptors and immediately before any Cronet transport interceptor.
     */
    public static void installInterceptor(OkHttpClient.Builder builder) {
        if (builder == null || Boolean.TRUE.equals(BUILDING_TOKEN_CLIENT.get())) return;
        java.util.List<Interceptor> list = builder.interceptors();
        list.remove(INTERCEPTOR);
        int insertAt = list.size();
        for (int i = 0; i < list.size(); i++) {
            if (isCronetInterceptor(list.get(i))) {
                insertAt = i;
                break;
            }
        }
        list.add(insertAt, INTERCEPTOR);
    }

    // Patch-replaced bridge stubs wired by SignedOutPatch.kt.
    private static boolean isCronetInterceptor(Object interceptor) {
        throw new IllegalStateException();
    }
    private static Object readFeedLinkFromParams(Object feedLinkParams) {
        throw new IllegalStateException();
    }

    private static void replacePostDetailScreen(Context context, Object currentScreen) {
        throw new IllegalStateException();
    }

    /** Acquires or returns a cached cookie-free anonymous loid OAuth Bearer token. */
    static String fetchAnonymousToken(Context context, boolean forceRefresh) {
        long now = System.currentTimeMillis();
        if (!forceRefresh) {
            String current = cachedToken;
            if (current != null && !current.isEmpty() && now + TOKEN_SAFETY_MARGIN_MS < cachedTokenExpiryMs) {
                return current;
            }
        }
        synchronized (TOKEN_LOCK) {
            now = System.currentTimeMillis();
            if (!forceRefresh) {
                String current = cachedToken;
                if (current != null && !current.isEmpty() && now + TOKEN_SAFETY_MARGIN_MS < cachedTokenExpiryMs) {
                    return current;
                }
            }
            Context ctx = context != null ? context : appContext;
            if (ctx == null) {
                Log.w(LOG_TAG, "No Context available for oauth_client_id");
                return null;
            }
            String clientId = resolveOAuthClientId(ctx);
            if (clientId == null || clientId.isEmpty()) {
                Log.w(LOG_TAG, "Missing oauth_client_id string resource");
                return null;
            }
            try {
                String basic = "Basic " + Base64.encodeToString(
                    (clientId + ":").getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP
                );
                Request req = new Request.Builder()
                    .url(LOID_TOKEN_URL)
                    .post(RequestBody.create(LOID_TOKEN_BODY, JSON_MEDIA_TYPE))
                    .header("Authorization", basic)
                    .header("User-Agent", buildUserAgent(ctx))
                    .header("Accept", "application/json")
                    .build();
                try (Response resp = TOKEN_HTTP.newCall(req).execute()) {
                    int code = resp.code();
                    ResponseBody body = resp.body();
                    String text = body != null ? body.string() : "";
                    if (!resp.isSuccessful()) {
                        Log.w(LOG_TAG, "loid token request failed HTTP " + code);
                        return null;
                    }
                    JSONObject json = new JSONObject(text);
                    String token = json.optString("access_token", "");
                    if (token.isEmpty()) {
                        Log.w(LOG_TAG, "loid token response missing access_token");
                        return null;
                    }
                    long expiresInSec = json.optLong("expires_in", 3600L);
                    long expiryTs = json.optLong("expiry_ts", 0L);
                    long expiryMs = expiryTs > 0L
                        ? (expiryTs < 10_000_000_000L ? expiryTs * 1000L : expiryTs)
                        : System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(Math.max(300L, expiresInSec));
                    cachedToken = token;
                    cachedTokenExpiryMs = expiryMs;
                    Log.i(LOG_TAG, "Acquired anonymous loid token (expiresIn=" + expiresInSec + "s)");
                    return token;
                }
            } catch (Throwable t) {
                Log.w(LOG_TAG, "loid token fetch error (" + t.getClass().getSimpleName() + ")");
                return null;
            }
        }
    }

    private static void clearTokenCache() {
        synchronized (TOKEN_LOCK) {
            cachedToken = null;
            cachedTokenExpiryMs = 0L;
        }
    }

    private static String resolveOAuthClientId(Context context) {
        try {
            int id = context.getResources().getIdentifier("oauth_client_id", "string", context.getPackageName());
            if (id != 0) {
                return context.getString(id);
            }
        } catch (Throwable ignored) {
            // Handled by caller.
        }
        return null;
    }

    private static String buildUserAgent(Context context) {
        String version = "2026.49.0";
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            if (info != null && info.versionName != null && !info.versionName.isEmpty()) {
                version = info.versionName;
            }
        } catch (Throwable ignored) {
            // Fall back to pinned version string.
        }
        return "Reddit/Version " + version + "/Build 0/Android " + Build.VERSION.RELEASE;
    }

    private static void notifyReadOnlyBlocked() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastToastMs < READ_ONLY_TOAST_COOLDOWN_MS) return;
        lastToastMs = now;
        final Context ctx = appContext;
        if (ctx == null) return;
        MAIN.post(() -> {
            try {
                int id = SignedOutEntry.stringId(ctx, "read_only");
                Toast.makeText(ctx, id, Toast.LENGTH_SHORT).show();
            } catch (Throwable ignored) {
                // Ignore toast failure if context is unavailable.
            }
        });
    }

    private static final class SignedOutInterceptor implements Interceptor {
        @Override
        public Response intercept(Chain chain) throws IOException {
            Request original = chain.request();
            if (!isActive()) {
                return chain.proceed(original);
            }

            String host = original.url().host().toLowerCase(Locale.US);
            if (!isRedditApiHost(host)) {
                return chain.proceed(original);
            }

            String path = original.url().encodedPath().toLowerCase(Locale.US);
            if (path.contains("/oauth/") || path.contains("/auth/")) {
                return chain.proceed(original);
            }

            String opName = original.header("X-APOLLO-OPERATION-NAME");
            int disposition = classifyRequest(host, original.method(), path, opName);
            if (disposition == DISP_PASSTHROUGH) {
                return chain.proceed(original);
            }
            if (disposition == DISP_SILENT_BLOCK) {
                return syntheticJsonResponse(original, 200, "{\"data\":null}");
            }
            if (disposition == DISP_BLOCK_WRITE) {
                Log.i(LOG_TAG, "Blocked signed-out write op=" + opName + " path=" + path);
                notifyReadOnlyBlocked();
                return syntheticJsonResponse(original, 403, "{\"errors\":[{\"message\":\"Signed-out view is read-only\"}]}");
            }

            String token = fetchAnonymousToken(appContext, false);
            if (token == null || token.isEmpty()) {
                Log.w(LOG_TAG, "No anonymous token for op=" + opName + "; refusing to leak signed-in auth");
                return syntheticJsonResponse(original, 503, "{\"errors\":[{\"message\":\"Anonymous token unavailable\"}]}");
            }

            Response response = chain.proceed(withAnonymousAuth(original, token));
            if (response.code() == 401) {
                response.close();
                clearTokenCache();
                String refreshed = fetchAnonymousToken(appContext, true);
                if (refreshed != null && !refreshed.isEmpty()) {
                    response = chain.proceed(withAnonymousAuth(original, refreshed));
                } else {
                    return syntheticJsonResponse(original, 401, "{\"errors\":[{\"message\":\"Anonymous token unauthorized\"}]}");
                }
            }
            Log.i(LOG_TAG, "Signed-out API op=" + opName + " host=" + host + " -> HTTP " + response.code());
            return response;
        }
    }

    private static final int DISP_PASSTHROUGH = 0;
    private static final int DISP_ANONYMIZE = 1;
    private static final int DISP_BLOCK_WRITE = 2;
    private static final int DISP_SILENT_BLOCK = 3;

    private static boolean isRedditApiHost(String host) {
        return "gql-fed.reddit.com".equals(host)
            || "cf.gql-fed.reddit.com".equals(host)
            || "oauth.reddit.com".equals(host)
            || "gql.reddit.com".equals(host);
    }

    private static int classifyRequest(String host, String method, String path, String opName) {
        if (opName != null && !opName.isEmpty()) {
            String lower = opName.toLowerCase(Locale.US);
            if (isBackgroundAccountOp(lower)) {
                return DISP_PASSTHROUGH;
            }
            if (isPassiveTrackingOp(lower)) {
                return DISP_SILENT_BLOCK;
            }
            if (isWriteMutationOp(lower)) {
                return DISP_BLOCK_WRITE;
            }
            return DISP_ANONYMIZE;
        }
        // Telemetry & background account REST endpoints pass through untouched.
        if (path.startsWith("/v2p") || path.contains("/events") || path.contains("/telemetry")
            || path.contains("/metrics") || path.contains("/logging")
            || path.contains("/api/v1/me") || path.contains("/message/") || path.contains("/notifications")
            || path.contains("/api/v1/prefs") || path.contains("/chat")) {
            return DISP_PASSTHROUGH;
        }
        if (!"GET".equalsIgnoreCase(method) && !path.contains("/api/morechildren")) {
            return DISP_BLOCK_WRITE;
        }
        return DISP_ANONYMIZE;
    }

    private static boolean isPassiveTrackingOp(String lowerOp) {
        return lowerOp.startsWith("record")
            || lowerOp.startsWith("track")
            || lowerOp.startsWith("log")
            || lowerOp.contains("impression")
            || lowerOp.contains("recenthistory")
            || lowerOp.contains("markpostvisited")
            || lowerOp.contains("markviewed");
    }

    private static boolean isBackgroundAccountOp(String lowerOp) {
        return lowerOp.contains("chat")
            || lowerOp.contains("inbox")
            || lowerOp.contains("notification")
            || lowerOp.contains("messaging")
            || lowerOp.contains("sendbird")
            || lowerOp.contains("account")
            || lowerOp.contains("preference")
            || lowerOp.contains("session")
            || lowerOp.contains("experiment")
            || lowerOp.contains("featureflag")
            || lowerOp.contains("telemetry")
            || lowerOp.contains("analytics")
            || lowerOp.contains("achievement")
            || lowerOp.contains("badgecount")
            || lowerOp.contains("unread")
            || lowerOp.contains("presence")
            || lowerOp.contains("heartbeat")
            || lowerOp.contains("mysubreddit")
            || lowerOp.contains("modqueue")
            || lowerOp.contains("onboarding")
            || lowerOp.contains("consent")
            || lowerOp.contains("adevent")
            || lowerOp.contains("metrics")
            || lowerOp.contains("config")
            || lowerOp.contains("bootstrap");
    }

    private static boolean isWriteMutationOp(String lowerOp) {
        return lowerOp.startsWith("vote")
            || lowerOp.contains("vote")
            || lowerOp.startsWith("create")
            || lowerOp.startsWith("delete")
            || lowerOp.startsWith("remove")
            || lowerOp.startsWith("edit")
            || lowerOp.startsWith("update")
            || lowerOp.startsWith("save")
            || lowerOp.startsWith("unsave")
            || lowerOp.startsWith("hide")
            || lowerOp.startsWith("unhide")
            || lowerOp.startsWith("report")
            || lowerOp.startsWith("subscribe")
            || lowerOp.startsWith("unsubscribe")
            || lowerOp.startsWith("follow")
            || lowerOp.startsWith("unfollow")
            || lowerOp.startsWith("award")
            || lowerOp.startsWith("block")
            || lowerOp.startsWith("unblock")
            || lowerOp.startsWith("mute")
            || lowerOp.startsWith("unmute")
            || lowerOp.startsWith("submit")
            || lowerOp.startsWith("crosspost")
            || lowerOp.startsWith("reply")
            || lowerOp.startsWith("mark")
            || lowerOp.startsWith("set")
            || lowerOp.startsWith("toggle")
            || lowerOp.startsWith("add")
            || lowerOp.startsWith("join")
            || lowerOp.startsWith("leave")
            || lowerOp.startsWith("pin")
            || lowerOp.startsWith("lock")
            || lowerOp.startsWith("approve")
            || lowerOp.startsWith("dismiss")
            || lowerOp.startsWith("send")
            || lowerOp.contains("mutation");
    }

    private static Request withAnonymousAuth(Request original, String anonToken) {
        return original.newBuilder()
            .header("Authorization", "Bearer " + anonToken)
            .header("Cache-Control", "no-cache")
            .removeHeader("Cookie")
            .removeHeader("x-reddit-loid")
            .removeHeader("x-reddit-session")
            .removeHeader("x-reddit-user-id")
            .build();
    }

    private static Response syntheticJsonResponse(Request request, int code, String json) {
        String message = code == 200 ? "OK" : (code == 403 ? "Forbidden" : "Service Unavailable");
        return new Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(message)
            .body(ResponseBody.create(json, JSON_MEDIA_TYPE))
            .build();
    }
}
