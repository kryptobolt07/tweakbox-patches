package android.util;

/** Android's jar for unit tests throws on every call. Code under test may log. */
public final class Log {
    private Log() {}

    public static int d(String tag, String message) { return 0; }
    public static int i(String tag, String message) { return 0; }
    public static int w(String tag, String message) { return 0; }
    public static int w(String tag, String message, Throwable thrown) { return 0; }
    public static int e(String tag, String message) { return 0; }
    public static int e(String tag, String message, Throwable thrown) { return 0; }
}
