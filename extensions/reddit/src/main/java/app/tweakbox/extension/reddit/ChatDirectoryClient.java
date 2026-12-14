package app.tweakbox.extension.reddit;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URL;
import java.net.URLEncoder;
import javax.net.ssl.HttpsURLConnection;

/** Read one directory page from the fixed Reddit homeserver. */
final class ChatDirectoryClient {
    private ChatDirectoryClient() {}

    private static final String ROOMS =
            "https://matrix.redditspace.com/_matrix/client/v3/rooms?page_size=200&include=state";

    static JSONObject read(Object session, String cursor) throws IOException, JSONException {
        URL url = new URL(cursor == null ? ROOMS : ROOMS + "&next_batch=" + URLEncoder.encode(cursor, "UTF-8"));
        HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(15000);
            String token = access(session);
            if (token == null || token.isEmpty()) throw new IOException();
            connection.setRequestProperty("Authorization", "Bearer " + token);
            if (connection.getResponseCode() != 200) throw new IOException();
            try (Reader reader = new InputStreamReader(connection.getInputStream(), "UTF-8")) {
                char[] buffer = new char[8192];
                StringBuilder json = new StringBuilder();
                int n;
                while ((n = reader.read(buffer)) != -1) {
                    if (Thread.currentThread().isInterrupted() || json.length() + n > 8388608) throw new IOException();
                    json.append(buffer, 0, n);
                }
                return new JSONObject(json.toString());
            }
        } finally {
            connection.disconnect();
        }
    }

    private static String access(Object session) { throw new IllegalStateException(); }
}
