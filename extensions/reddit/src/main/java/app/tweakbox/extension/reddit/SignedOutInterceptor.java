package app.tweakbox.extension.reddit;

import android.util.Log;
import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

import java.io.IOException;

/**
 * Replaces Reddit's reply for a withheld mature post with the signed-out one, before Reddit reads it.
 * Post Detail then loads the post normally, so its error never appears. Later reads of that post go
 * out with the anonymous token, and writes to it stop here. Calls without a route pass unchanged.
 */
final class SignedOutInterceptor implements Interceptor {
    static final String ROUTE_HEADER = "x-tweakbox-signed-out";

    private static final String LOG_TAG = "TweakboxSignedOut";
    private static final String OPERATION_HEADER = "X-APOLLO-OPERATION-NAME";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    @Override
    public Response intercept(Chain chain) throws IOException {
        Request routed = chain.request();
        String route = routed.header(ROUTE_HEADER);
        if (route == null) return chain.proceed(routed);

        Request request = routed.newBuilder().removeHeader(ROUTE_HEADER).build();
        int colon = route.indexOf(':');
        String postId = route.substring(colon + 1);
        switch (route.substring(0, colon)) {
            case CommunityRoute.SEARCH:
                if (!"DynamicSearch".equals(operation(request))
                        || SignedOutCommunity.searchScope(null, postId) == null) return chain.proceed(request);
                return publicRead(chain, request);
            case CommunityRoute.INFO:
            case CommunityRoute.READ:
                CommunityRoute scope = SignedOutCommunity.lookup(postId);
                if (scope == null) return chain.proceed(request);
                if (CommunityRoute.INFO.equals(route.substring(0, colon))) return community(chain, request, scope);
                if (scope.publicId == null) return chain.proceed(request);
                return publicRead(chain, request);
            case SignedOutScope.CHECK:
                return checked(chain, request, postId);
            case SignedOutScope.TRACK:
                return json(request, 200, "{\"data\":null}");
            case SignedOutScope.WRITE:
                Log.i(LOG_TAG, "Blocked signed-out write op=" + operation(request));
                SignedOutSession.notifyReadOnlyBlocked();
                return json(request, 403, "{\"errors\":[{\"message\":\"Signed-out view is read-only\"}]}");
            default:
                return publicRead(chain, request);
        }
    }

    private static Response community(Chain chain, Request request, CommunityRoute scope) throws IOException {
        Response live = chain.proceed(request);
        if (live.code() != 200 || !"SubredditInfoByName".equals(operation(request))) return live;
        org.json.JSONObject header = CommunityRoute.header(live.peekBody(SignedOutReply.PEEK_BYTES).string());
        if (!CommunityRoute.eligible(header)) {
            SignedOutCommunity.revoke(scope);
            if (header != null && "UnavailableSubreddit".equals(header.optString("__typename")))
                Log.i(LOG_TAG, "Community withheld, reason ineligible");
            return live;
        }
        Response saved = buffered(live);
        Response fallback = null;
        try {
            fallback = anonymous(chain, request);
            org.json.JSONObject result = fallback != null && fallback.code() == 200
                    ? CommunityRoute.header(fallback.peekBody(SignedOutReply.PEEK_BYTES).string()) : null;
            if (scope.readable(result) && SignedOutCommunity.activate(scope, result.optString("id"))) {
                saved.close();
                return fallback;
            }
        } catch (IOException | RuntimeException failure) {
            Log.w(LOG_TAG, "Community public read unavailable");
        }
        if (fallback != null) fallback.close();
        return saved;
    }

    private static Response publicRead(Chain chain, Request request) throws IOException {
        Response response = anonymous(chain, request);
        return response != null ? response
                    : json(request, 503, "{\"errors\":[{\"message\":\"Anonymous token unavailable\"}]}");
    }

    /** Keeps the signed-in reply unless Reddit withheld the post and the public view has it. */
    private static Response checked(Chain chain, Request request, String postId) throws IOException {
        Response live = chain.proceed(request);
        SignedOutReply reply = read(live);
        if (reply == SignedOutReply.OPEN) return live;
        // The chain refuses a second request while this reply is still open.
        Response signedIn = buffered(live);

        Log.i(LOG_TAG, "Withheld post, op=" + operation(request) + " reply=" + reply);
        if (reply == SignedOutReply.REFUSED
                || (reply == SignedOutReply.UNEXPLAINED && !SignedOutSession.awaitSignedOut(postId))) {
            if (reply == SignedOutReply.REFUSED) SignedOutSession.markRefused(postId);
            return signedIn;
        }

        Response signedOut = null;
        try {
            signedOut = anonymous(chain, request);
        } catch (IOException offline) {
            Log.w(LOG_TAG, "Signed-out request failed (" + offline.getClass().getSimpleName() + ")");
        }
        boolean usable = signedOut != null && signedOut.code() == 200 && read(signedOut) == SignedOutReply.OPEN;
        if (usable && SignedOutSession.markSignedOut(postId)) {
            return signedOut;
        }
        if (signedOut != null) signedOut.close();
        SignedOutSession.markRefused(postId);
        return signedIn;
    }

    private static SignedOutReply read(Response response) throws IOException {
        if (response.code() != 200) return SignedOutReply.OPEN;
        return SignedOutReply.of(response.peekBody(SignedOutReply.PEEK_BYTES).string());
    }

    private static Response buffered(Response response) throws IOException {
        ResponseBody body = response.body();
        MediaType type = body.contentType();
        return response.newBuilder().body(ResponseBody.create(body.string(), type)).build();
    }

    /** Returns null without a token. The signed-in credentials are never sent in its place. */
    static Response anonymous(Chain chain, Request request) throws IOException {
        String token = SignedOutToken.get(SignedOutSession.appContext(), false);
        if (token == null) return null;
        Response response = chain.proceed(withToken(request, token));
        if (response.code() == 401) {
            response.close();
            token = SignedOutToken.get(SignedOutSession.appContext(), true);
            if (token == null) return null;
            response = chain.proceed(withToken(request, token));
        }
        Log.i(LOG_TAG, "Signed-out API op=" + operation(request) + " -> HTTP " + response.code());
        return response;
    }

    static String operation(Request request) {
        return request.header(OPERATION_HEADER);
    }

    private static Request withToken(Request request, String token) {
        return request.newBuilder()
            .header("Authorization", "Bearer " + token)
            .header("Cache-Control", "no-cache")
            .removeHeader("Cookie")
            .removeHeader("x-reddit-loid")
            .removeHeader("x-reddit-session")
            .removeHeader("x-reddit-user-id")
            .build();
    }

    private static Response json(Request request, int code, String body) {
        String message = code == 200 ? "OK" : code == 403 ? "Forbidden" : "Service Unavailable";
        return new Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(message)
            .body(ResponseBody.create(body, JSON))
            .build();
    }
}
