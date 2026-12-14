package app.tweakbox.extension.reddit;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

/** Save successful continuation boundaries. Stop permanently on a cyclic cursor. */
final class ChatRoomPages {
    interface Source { JSONObject read(String cursor) throws IOException, JSONException, InterruptedException; }
    private final Set<String> seen = new HashSet<>();
    private String next;
    private boolean stalled;
    boolean complete;

    void collect(ChatCatalog catalog, Source source) throws IOException, JSONException, InterruptedException {
        if (stalled) throw new IOException();
        while (!complete) {
            JSONObject page = source.read(next);
            JSONArray batch = page.getJSONArray("rooms");
            String cursor = page.optString("next_batch", "");
            for (int i = 0; i < batch.length(); i++) catalog.add(batch.getJSONObject(i));
            if (cursor.isEmpty()) {
                complete = true;
                seen.clear();
            } else if (!seen.add(cursor)) {
                stalled = true;
                throw new IOException();
            }
            next = cursor;
        }
    }
}
