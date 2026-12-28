package app.tweakbox.extension.reddit;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Log;
import android.widget.Toast;

import java.io.UnsupportedEncodingException;
import java.lang.ref.WeakReference;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import kotlin.jvm.functions.Function0;

/**
 * Links to chats and chat messages. Reddit's website writes {@code /chat/room/…}, the app opens only its own
 * {@code /redditchat/room/…}, so a website link ends in the in-app browser. Links are rewritten to the app's form
 * before Reddit reads them, and "Copy link" in a message's menu writes that form too.
 */
public final class ChatLinks {
    private static final String LOG_TAG = "TweakboxChatLinks";
    private static final String ROOM = "https://www.reddit.com/redditchat/room/";
    private static final Pattern ADDRESS = Pattern.compile(
            "https?://((?:[a-z0-9-]+\\.)*reddit\\.com)(/[^?#\\s]*)(?:[?#]\\S*)?", Pattern.CASE_INSENSITIVE);
    private static final Pattern THREAD = Pattern.compile("[?&]thread_id=[^&#]");
    private static WeakReference<Object> sheet = new WeakReference<>(null);

    private ChatLinks() {}

    // Opening links

    /** Called before Reddit's link activity reads the address it was started with. */
    public static void route(Activity activity) {
        try {
            Intent intent = activity.getIntent();
            Uri data = intent == null ? null : intent.getData();
            if (data == null || !ExtraFeatures.read(ExtraFeatures.CHAT_LINKS)) return;
            String rewritten = rewrite(data.toString());
            if (rewritten != null) intent.setData(Uri.parse(rewritten));
        } catch (RuntimeException failed) {
            Log.w(LOG_TAG, "Chat link left as it is (" + failed.getClass().getSimpleName() + ")");
        }
    }

    /** The address a tap in a chat goes on with. Called again with null when Reddit's lookup resumes. */
    public static String tapped(String link) {
        if (link == null || !ExtraFeatures.read(ExtraFeatures.CHAT_LINKS)) return link;
        String rewritten = rewrite(link);
        return rewritten == null ? link : rewritten;
    }

    /** True for a link into a thread. A chat looks up links without their thread, so these go to the link activity. */
    public static boolean threaded(String link) {
        return link != null && ExtraFeatures.read(ExtraFeatures.CHAT_LINKS) && inThread(link);
    }

    static boolean inThread(String link) {
        return link.startsWith(ROOM) && THREAD.matcher(link).find();
    }

    /** Pure: the app's form of a website link to a chat or a message in one, or null for any other address. */
    static String rewrite(String link) {
        Matcher address = link == null ? null : ADDRESS.matcher(link.trim());
        if (address == null || !address.matches()) return null;
        List<String> path = new ArrayList<>();
        for (String part : address.group(2).split("/")) if (!part.isEmpty()) path.add(part);
        if (!path.isEmpty() && path.get(0).equals("chat")) path.remove(0);
        else if (!"chat.reddit.com".equalsIgnoreCase(address.group(1))) return null;
        int size = path.size();
        if (size < 2 || !path.get(0).equals("room")) return null;
        String room = id(path.get(1), '!');
        if (room == null) return null;
        if (size == 2) return link(room, null, null);
        String event = size < 4 || !path.get(2).equals("event") ? null : id(path.get(3), '$');
        if (event == null) return null;
        if (size == 4) return link(room, event, null);
        // With its first message named too, Reddit fills the thread with the main chat.
        return size == 5 && path.get(4).equals("thread") ? link(room, null, event) : null;
    }

    /** Pure: the app's link to a chat, to a message in it, or both within the thread that starts at {@code thread}. */
    static String link(String room, String event, String thread) {
        String link = ROOM + encode(room);
        if (event != null) link += "/event/" + encode(event);
        return thread == null ? link : link + "?thread_id=" + encode(thread);
    }

    private static String id(String part, char sign) {
        try {
            String id = URLDecoder.decode(part.replace("+", "%2B"), "UTF-8");
            return id.length() > 1 && id.charAt(0) == sign ? id : null;
        } catch (IllegalArgumentException | UnsupportedEncodingException broken) {
            return null;
        }
    }

    private static String encode(String id) {
        try {
            return URLEncoder.encode(id, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    // Copying links

    public static void sheet(Object screen) { sheet = new WeakReference<>(screen); }

    /** Called with Reddit's entries for {@code message} each time its menu is drawn. */
    public static void insert(List<Object> actions, Object message) {
        try {
            Object screen = sheet.get();
            Context context = AppContext.get();
            if (screen == null || context == null || !ExtraFeatures.read(ExtraFeatures.COPY_CHAT_LINK)) return;
            String link = messageLink(room(message), event(message), content(message));
            if (link == null || deleted(message)) return;
            int[] labels = new int[actions.size()];
            for (int i = 0; i < labels.length; i++) labels[i] = label(actions.get(i));
            int at = place(labels, ChatSearchUi.resource(context, "string", "matrix_message_action_share"),
                    ChatSearchUi.resource(context, "string", "matrix_message_action_copy_text"));
            actions.add(at, action(ChatSearchUi.icon(context, "icon_link"),
                    SettingsPage.string(context, "chat_link_copy"), () -> {
                copy(context, link);
                dismiss(screen);
                return null;
            }));
        } catch (RuntimeException | LinkageError failed) {
            Log.w(LOG_TAG, "Copy link unavailable (" + failed.getClass().getSimpleName() + ")");
        }
    }

    /** Pure: the link to a message the server has, or null while it is only on this device. */
    static String messageLink(String room, String event, Object content) {
        if (room == null || !room.startsWith("!") || event == null || !event.startsWith("$")
                || event.startsWith("$local.")) return null;
        return link(room, event, thread(content));
    }

    /** Pure: the first message of the thread a message is a reply in, or null in the main chat. */
    static String thread(Object content) {
        Object relation = content instanceof Map ? ((Map<?, ?>) content).get("m.relates_to") : null;
        if (!(relation instanceof Map) || !"m.thread".equals(((Map<?, ?>) relation).get("rel_type"))) return null;
        Object root = ((Map<?, ?>) relation).get("event_id");
        return root instanceof String && ((String) root).startsWith("$") ? (String) root : null;
    }

    /** Pure: right after Share, else after Copy text, else first. Delete and Report stay last. */
    static int place(int[] labels, int share, int copyText) {
        int at = 0;
        for (int i = 0; i < labels.length; i++) {
            if (labels[i] == share) return i + 1;
            if (labels[i] == copyText) at = i + 1;
        }
        return at;
    }

    private static void copy(Context context, String link) {
        String result = "chat_link_copied";
        try {
            ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            clipboard.setPrimaryClip(ClipData.newPlainText("", link));
        } catch (RuntimeException failed) {
            Log.w(LOG_TAG, "Link not copied (" + failed.getClass().getSimpleName() + ")");
            result = "chat_link_not_copied";
        }
        Toast.makeText(context, SettingsPage.string(context, result), Toast.LENGTH_SHORT).show();
    }

    // Replaced at patch time with reads of Reddit's message and menu row.
    private static String room(Object message) { throw new IllegalStateException(); }
    private static String event(Object message) { throw new IllegalStateException(); }
    private static Object content(Object message) { throw new IllegalStateException(); }
    private static boolean deleted(Object message) { throw new IllegalStateException(); }
    private static int label(Object action) { throw new IllegalStateException(); }
    private static Object action(int icon, int label, Function0<Object> callback) { throw new IllegalStateException(); }
    private static void dismiss(Object screen) { throw new IllegalStateException(); }
}
