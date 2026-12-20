package app.tweakbox.extension.reddit;

import java.util.HashMap;
import java.util.Map;

/** Gates outgoing Matrix read receipts and typing indicators behind privacy toggles. */
public final class ChatPrivacy {
    private static final String PUBLIC_READ = "m.read";

    private ChatPrivacy() {}

    public static boolean blockTyping() {
        return ExtraFeatures.chatBlockTyping();
    }

    public static boolean blockReceipts() {
        return ExtraFeatures.chatBlockReceipts();
    }

    public static boolean blockReceiptType(String receiptType) {
        return blockReceipts() && isPublicReceiptType(receiptType);
    }

    static boolean isPublicReceiptType(String receiptType) {
        return PUBLIC_READ.equals(receiptType);
    }

    public static Map<String, String> filterMarkers(Map<String, String> markers) {
        return filterMarkers(markers, blockReceipts());
    }

    static Map<String, String> filterMarkers(Map<String, String> markers, boolean block) {
        if (!block || markers == null) return markers;
        if (!markers.containsKey(PUBLIC_READ)) return markers.isEmpty() ? null : markers;
        Map<String, String> filtered = new HashMap<>(markers);
        filtered.remove(PUBLIC_READ);
        return filtered.isEmpty() ? null : filtered;
    }
}
