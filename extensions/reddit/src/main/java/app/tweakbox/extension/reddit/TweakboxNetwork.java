package app.tweakbox.extension.reddit;

import okhttp3.Interceptor;
import okhttp3.OkHttpClient;

import java.util.List;

/**
 * Places Tweakbox's interceptors on each of Reddit's HTTP clients, after Reddit's auth and right before its Cronet
 * transport. Recovery sits outside the signed-out view, so it sees the reply the screen will get.
 */
public final class TweakboxNetwork {
    private static final Interceptor RECOVERY = new RecoveryInterceptor();
    private static final Interceptor SIGNED_OUT = new SignedOutInterceptor();

    private TweakboxNetwork() {}

    /** Called by the patch hook on {@code OkHttpClient.Builder.build()}. */
    public static void install(OkHttpClient.Builder builder) {
        if (builder == null || SignedOutToken.isBuildingClient()) return;
        try {
            attach(builder);
        } catch (RuntimeException | LinkageError failure) {
            android.util.Log.w("TweakboxNetwork", "Could not install interceptors", failure);
        }
    }

    /** A recovered or public reply must not populate the account's Apollo cache. */
    public static boolean isolatedRead(String operation) {
        try {
            return recoveryInstalled() && operation != null && RecoveryInterceptor.isolatedRead(operation);
        } catch (RuntimeException | LinkageError failure) {
            android.util.Log.w("TweakboxNetwork", "Could not select cache policy", failure);
            return false;
        }
    }

    private static void attach(OkHttpClient.Builder builder) {
        List<Interceptor> list = builder.interceptors();
        list.remove(RECOVERY);
        list.remove(SIGNED_OUT);
        int insertAt = list.size();
        for (int i = 0; i < list.size(); i++) {
            if (isCronetInterceptor(list.get(i))) {
                insertAt = i;
                break;
            }
        }
        if (signedOutInstalled()) list.add(insertAt, SIGNED_OUT);
        if (recoveryInstalled()) list.add(insertAt, RECOVERY);
    }

    // ---- Patch-replaced bridges ---------------------------------------------------------------

    private static boolean isCronetInterceptor(Object interceptor) { throw new IllegalStateException(); }
    /** Replaced with {@code true} by "View posts signed out". */
    static boolean signedOutInstalled() { return false; }
    /** Replaced with {@code true} by "Recover hidden and deleted content". */
    static boolean recoveryInstalled() { return false; }
}
