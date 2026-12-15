package app.tweakbox.extension.reddit;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class ArchiveStoreTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void keepsAnswersForADayAndClears() throws Exception {
        File folder = new File(temporary.getRoot(), "store");
        ArchiveStore store = new ArchiveStore(folder);
        long now = System.currentTimeMillis();
        assertNull(store.read("https://example.test/a", now));
        store.write("https://example.test/a", new JSONArray().put(new JSONObject().put("id", "x")));
        assertEquals("x", store.read("https://example.test/a", now).getJSONObject(0).getString("id"));
        assertNull(store.read("https://example.test/b", now));
        assertNull(store.read("https://example.test/a", now + ArchiveStore.KEEP_MS + 60_000L));
        store.clear();
        assertNull(store.read("https://example.test/a", now));
    }

    @Test public void keepsOnlyTheNewest() throws Exception {
        ArchiveStore store = new ArchiveStore(temporary.newFolder("trim"));
        for (int i = 0; i < ArchiveStore.KEEP + 5; i++) store.write("https://example.test/" + i, new JSONArray());
        assertEquals(ArchiveStore.KEEP, temporary.getRoot().toPath().resolve("trim").toFile().list().length);
    }
}
