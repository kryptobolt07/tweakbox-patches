package app.tweakbox.extension.reddit;

import android.util.Log;
import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Authors' own avatars for recovered posts and comments, read the way Reddit reads them: its
 * {@code ProfileDetailsByNames} query, sent through the app's own network stack with the same request headers as the
 * reply being filled. Archive records carry no avatars. Accounts that no longer exist keep Reddit's default avatar.
 */
final class AuthorIcons implements ArchiveModel.Icons {
    private static final String LOG_TAG = "TweakboxRecover";
    private static final String OPERATION = "ProfileDetailsByNames";
    private static final String HASH = "d873db407c1e599ee5ffea7462bc82e53993c3fd9932baafd465d2c0c48fe671";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final int BATCH = 25;
    private static final int MAX_LOOKUPS = 75;
    /** Lower-case name to icon url; an empty string marks a name Reddit had no icon for. */
    private static final Map<String, String> KNOWN = Collections.synchronizedMap(
            new LinkedHashMap<String, String>(256, 0.75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > 3000;
                }
            });
    private static final ThreadLocal<ArchiveModel.Icons> CURRENT = new ThreadLocal<>();

    private final Interceptor.Chain chain;
    private final Request template;

    private AuthorIcons(Interceptor.Chain chain, Request template) {
        this.chain = chain;
        this.template = template;
    }

    /** Lookups for one intercepted reply, reusing its request's headers and account. */
    static AuthorIcons forRequest(Interceptor.Chain chain, Request template) {
        return new AuthorIcons(chain, template);
    }

    /** The lookups of the reply being built on this thread, or cached icons only. */
    static ArchiveModel.Icons current() {
        ArchiveModel.Icons icons = CURRENT.get();
        return icons != null ? icons : AuthorIcons::cached;
    }

    /** Looks up avatars with the lookups of the reply being built on this thread, if any. */
    static void prefetchCurrent(Collection<String> names) {
        ArchiveModel.Icons icons = CURRENT.get();
        if (icons instanceof AuthorIcons) ((AuthorIcons) icons).prefetch(names);
    }

    /** Runs {@code work} with these lookups as {@link #current()}. */
    <T> T run(java.util.concurrent.Callable<T> work) throws Exception {
        CURRENT.set(this);
        try {
            return work.call();
        } finally {
            CURRENT.remove();
        }
    }

    static void clear() {
        KNOWN.clear();
    }

    private static String cached(String lowerName) {
        String icon = KNOWN.get(lowerName);
        return icon == null || icon.isEmpty() ? null : icon;
    }

    @Override
    public String of(String lowerName) {
        return cached(lowerName);
    }

    /** Looks up the avatars of authors not seen yet. Blocks: never on the main thread. */
    void prefetch(Collection<String> names) {
        List<String> wanted = new ArrayList<>();
        for (String name : names) {
            if (ArchiveModel.deletedName(name) || !name.matches("[A-Za-z0-9_-]{2,20}")) continue;
            String lower = name.toLowerCase(Locale.ROOT);
            if (!KNOWN.containsKey(lower) && !wanted.contains(lower)) wanted.add(lower);
            if (wanted.size() >= MAX_LOOKUPS) break;
        }
        for (List<String> batch : Archive.batches(wanted, BATCH)) {
            if (!lookup(batch)) break;
        }
    }

    private boolean lookup(List<String> names) {
        try {
            JSONObject body = new JSONObject()
                    .put("operationName", OPERATION)
                    .put("variables", new JSONObject()
                            .put("profileNames", new JSONArray(names))
                            .put("includeRedditHandleInfo", true)
                            .put("includeVerificationStatus", true)
                            .put("includeAllowedCommentMedia", false))
                    .put("extensions", new JSONObject().put("persistedQuery",
                            new JSONObject().put("version", 1).put("sha256Hash", HASH)));
            Request request = template.newBuilder()
                    .header("X-APOLLO-OPERATION-NAME", OPERATION)
                    .header("X-APOLLO-OPERATION-ID", HASH)
                    .removeHeader("Content-Encoding")
                    .removeHeader("Content-Length")
                    .post(RequestBody.create(body.toString(), JSON))
                    .build();
            JSONArray profiles;
            try (Response response = chain.proceed(request)) {
                ResponseBody reply = response.body();
                if (response.code() != 200 || reply == null) return false;
                JSONObject data = new JSONObject(TweakboxNetwork.readBoundedUtf8(reply, 2L * 1024 * 1024)).optJSONObject("data");
                profiles = data == null ? null : data.optJSONArray("profilesByNames");
            }
            if (profiles == null) return false;
            for (String name : names) KNOWN.put(name, "");
            for (int i = 0; i < profiles.length(); i++) {
                JSONObject profile = profiles.optJSONObject(i);
                if (profile == null) continue;
                JSONObject redditor = profile.optJSONObject("redditorInfo");
                String prefixed = redditor == null ? "" : redditor.optString("prefixedName", "");
                String name = prefixed.startsWith("u/") ? prefixed.substring(2)
                        : profile.optString("name", "").replaceFirst("^u_", "");
                JSONObject styles = profile.optJSONObject("styles");
                String icon = styles == null ? null : ArchiveModel.url(styles.optString("icon"));
                if (icon == null && styles != null && styles.optJSONObject("legacyIcon") != null) {
                    icon = ArchiveModel.url(styles.optJSONObject("legacyIcon").optString("url"));
                }
                if (!name.isEmpty() && icon != null) KNOWN.put(name.toLowerCase(Locale.ROOT), icon);
            }
            return true;
        } catch (Exception failed) {
            Log.w(LOG_TAG, "Author icons unavailable (" + failed.getClass().getSimpleName() + ")");
            return false;
        }
    }
}
