package io.github.iforgamer.novelvoice;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import io.github.iforgamer.novelvoice.book.BookFile;
import io.github.iforgamer.novelvoice.book.Library;

/**
 * One zip with every novel, its positions, bookmarks and word fixes, and the
 * settings. The audio isn't in it: that is large, and lies in the save folder.
 */
public final class Backup {
    private static final String SETTINGS = "novel-voice-settings.json";
    static final String NAME = "Novel Voice ", AUTOMATIC = "auto ";
    private static final String[] GROUPS = {"voice", "player"};

    private Backup() {}

    /** Makes a backup in the backup folder and returns its name. */
    public static synchronized String make(Context context, Library library, boolean automatic) throws IOException {
        BackupFolder folder = new BackupFolder(context);
        String name = NAME + (automatic ? AUTOMATIC : "")
                + new SimpleDateFormat("yyyy-MM-dd HH-mm-ss", Locale.ROOT).format(new Date()) + ".zip";
        Uri target = folder.create(name);
        try {
            save(context, library, target);
        } catch (IOException | RuntimeException e) {
            folder.delete(target); // half a backup is worse than none
            throw new IOException("The backup couldn't be written. Is the phone full?", e);
        }
        if (automatic) { // only now, when the new one is complete
            int count = 0;
            for (BackupFolder.Item item : folder.list()) {
                if (item.name.startsWith(NAME + AUTOMATIC) && ++count > folder.keep()) folder.delete(item.address);
            }
        }
        return name;
    }

    private static void save(Context context, Library library, Uri target) throws IOException {
        try (OutputStream out = context.getContentResolver().openOutputStream(target, "wt")) {
            if (out == null) throw new IOException("The backup couldn't be saved there");
            try (ZipOutputStream zip = new ZipOutputStream(out)) {
                zip.putNextEntry(new ZipEntry(SETTINGS));
                zip.write(settings(context).getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
                library.backup(zip);
            }
        }
    }

    /** Is this file one of our backups? */
    public static boolean is(File file) {
        try (ZipFile zip = new ZipFile(file)) {
            return zip.getEntry(SETTINGS) != null;
        } catch (IOException | IllegalArgumentException e) {
            return false;
        }
    }

    /** Returns how many novels came back. */
    public static int restore(Context context, Library library, File file) throws IOException {
        SaveFolder folder = new SaveFolder(context);
        try (ZipFile zip = new ZipFile(file)) {
            int count = library.restore(zip, folder::find);
            ByteArrayOutputStream text = new ByteArrayOutputStream();
            try (InputStream in = zip.getInputStream(zip.getEntry(SETTINGS))) {
                BookFile.copy(in, text);
            }
            apply(context, text.toString("UTF-8"));
            return count;
        }
    }

    private static String settings(Context context) throws IOException {
        try {
            JSONObject all = new JSONObject();
            for (String group : GROUPS) {
                JSONObject values = new JSONObject();
                for (Map.Entry<String, ?> e : context.getSharedPreferences(group, Context.MODE_PRIVATE).getAll().entrySet()) {
                    // Android wants the same kind of number back, so save the kind too.
                    values.put(e.getKey(), new JSONObject().put("kind", e.getValue().getClass().getSimpleName())
                            .put("value", String.valueOf(e.getValue())));
                }
                all.put(group, values);
            }
            return all.toString();
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    private static void apply(Context context, String text) {
        try {
            JSONObject all = new JSONObject(text);
            for (String group : GROUPS) {
                JSONObject values = all.optJSONObject(group);
                if (values == null) continue;
                SharedPreferences.Editor edit = context.getSharedPreferences(group, Context.MODE_PRIVATE).edit();
                for (Iterator<String> names = values.keys(); names.hasNext(); ) {
                    String name = names.next(), value = values.getJSONObject(name).getString("value");
                    switch (values.getJSONObject(name).getString("kind")) {
                        case "Integer": edit.putInt(name, Integer.parseInt(value)); break;
                        case "Long": edit.putLong(name, Long.parseLong(value)); break;
                        case "Float": edit.putFloat(name, Float.parseFloat(value)); break;
                        case "Boolean": edit.putBoolean(name, Boolean.parseBoolean(value)); break;
                        case "String": edit.putString(name, value); break;
                        default: break;
                    }
                }
                edit.apply();
            }
        } catch (JSONException | NumberFormatException e) {
            Log.w("NovelVoice", "The settings in the backup are damaged", e); // the novels are back
        }
    }
}
