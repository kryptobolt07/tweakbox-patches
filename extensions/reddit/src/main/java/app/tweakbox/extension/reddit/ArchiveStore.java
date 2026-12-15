package app.tweakbox.extension.reddit;

import org.json.JSONArray;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Comparator;

/**
 * The archive's recent answers on the device, in the app's private cache, so a community, post or thread that opened
 * once keeps opening while the archive is busy or the app restarts. Answers are public archive data keyed by a hash
 * of their address; they expire after a day, the folder keeps at most {@link #KEEP} of them, and turning the archive
 * off removes them.
 */
final class ArchiveStore {
    static final long KEEP_MS = 24 * 60 * 60_000L;
    static final int KEEP = 400;

    private final File folder;

    ArchiveStore(File folder) {
        this.folder = folder;
    }

    /** The store in the app's cache folder, or null before the app has a context. */
    static ArchiveStore app() {
        android.content.Context context = AppContext.get();
        return context == null ? null : new ArchiveStore(new File(context.getCacheDir(), "tweakbox-archive"));
    }

    JSONArray read(String address, long now) {
        File file = file(address);
        if (file == null || !file.isFile() || now - file.lastModified() > KEEP_MS) return null;
        try {
            return new JSONArray(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        } catch (Exception unreadable) {
            file.delete();
            return null;
        }
    }

    void write(String address, JSONArray data) {
        File file = file(address);
        if (file == null || (!folder.isDirectory() && !folder.mkdirs())) return;
        File partial = new File(folder, file.getName() + ".part");
        try (FileOutputStream out = new FileOutputStream(partial)) {
            out.write(data.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception failed) {
            partial.delete();
            return;
        }
        if (!partial.renameTo(file)) {
            partial.delete();
            return;
        }
        trim();
    }

    void clear() {
        File[] files = folder.listFiles();
        if (files != null) for (File file : files) file.delete();
    }

    private void trim() {
        File[] files = folder.listFiles((dir, name) -> name.endsWith(".json"));
        if (files == null || files.length <= KEEP) return;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));
        for (int i = 0; i < files.length - KEEP; i++) files[i].delete();
    }

    private File file(String address) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(address.getBytes(StandardCharsets.UTF_8));
            StringBuilder name = new StringBuilder();
            for (int i = 0; i < 16; i++) name.append(String.format("%02x", hash[i]));
            return new File(folder, name.append(".json").toString());
        } catch (Exception unavailable) {
            return null;
        }
    }
}
