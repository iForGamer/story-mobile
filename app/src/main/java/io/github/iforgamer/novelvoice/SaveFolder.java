package io.github.iforgamer.novelvoice;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.provider.MediaStore;
import android.util.Log;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;

import io.github.iforgamer.novelvoice.book.BookFile;
import io.github.iforgamer.novelvoice.book.Library;

/**
 * Where the finished files go: the folder the user chose, or else Music / Novel
 * Voice. Each novel gets its own folder inside it.
 *
 * Android lets an app write to a chosen folder without any permission for the
 * rest of the phone.
 */
public final class SaveFolder {
    private static final int ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION
            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;

    private final ContentResolver files;
    private final SharedPreferences saved;

    public SaveFolder(Context context) {
        files = context.getContentResolver();
        saved = context.getSharedPreferences("folder", Context.MODE_PRIVATE);
    }

    Uri chosen() {
        String address = saved.getString("address", "");
        return address.isEmpty() ? null : Uri.parse(address);
    }

    /** The name to show. */
    public String name() {
        Uri folder = chosen();
        return folder == null ? "Music" : name(folder);
    }

    static String name(Uri folder) {
        String path = DocumentsContract.getTreeDocumentId(folder); // primary:Audiobooks/Novels
        String last = path.substring(Math.max(path.lastIndexOf('/'), path.lastIndexOf(':')) + 1);
        return last.isEmpty() ? "Phone" : last;
    }

    /**
     * Remembers a folder, also after the phone restarts. The permission for the last
     * one stays, so episodes that are there can still be played and replaced.
     */
    public void choose(Uri folder) {
        files.takePersistableUriPermission(folder, ACCESS);
        saved.edit().putString("address", folder.toString()).apply();
    }

    public void useMusic() {
        saved.edit().remove("address").apply();
    }

    /** Copies a finished file and returns its address. */
    Uri save(File file, String novel, String name) throws IOException {
        Uri folder = chosen();
        String directory = fileName(novel);
        try {
            return folder == null ? saveInMusic(file, directory, name) : saveIn(folder, file, directory, name);
        } catch (SecurityException | IllegalArgumentException | FileNotFoundException e) {
            throw new IOException("The save folder can't be used any more. Choose it again.", e);
        }
    }

    /** The start of an episode's file name. It stays the same when the rest changes. */
    static String start(int number) {
        return String.format(Locale.ROOT, "%03d - ", number);
    }

    /**
     * Finds the audio of an episode after a backup came back: at its old address, or
     * in the chosen folder by its name. Returns "" when it isn't there.
     */
    public String find(String novel, Library.Episode episode) {
        if (!episode.audio.isEmpty()) {
            try (ParcelFileDescriptor file = files.openFileDescriptor(Uri.parse(episode.audio), "r")) {
                if (file != null) return episode.audio;
            } catch (IOException | RuntimeException e) {
                // It is another phone, or the app was installed again.
            }
        }
        Uri tree = chosen();
        if (tree == null) return "";
        try {
            // The user can choose the folder with all novels, or the folder above it.
            Uri folder = find(tree, fileName(novel));
            if (folder == null) {
                Uri above = find(tree, "Novel Voice");
                if (above != null) folder = child(tree, above, fileName(novel), true);
            }
            Uri audio = folder == null ? null : child(tree, folder, start(episode.number), false);
            return audio == null ? "" : audio.toString();
        } catch (RuntimeException e) {
            return "";
        }
    }

    Uri child(Uri tree, Uri folder, String name, boolean directory) {
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(folder));
        String[] columns = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE};
        try (Cursor cursor = files.query(children, columns, null, null, null)) {
            while (cursor != null && cursor.moveToNext()) {
                boolean isDirectory = Document.MIME_TYPE_DIR.equals(cursor.getString(2));
                String its = cursor.getString(1);
                if (directory ? isDirectory && name.equalsIgnoreCase(its) : !isDirectory && its.startsWith(name)) {
                    return DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0));
                }
            }
        }
        return null;
    }

    // --- a folder the user chose -----------------------------------------------------

    private Uri saveIn(Uri tree, File file, String directory, String name) throws IOException {
        Uri root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        Uri folder = find(tree, directory);
        if (folder == null) {
            folder = DocumentsContract.createDocument(files, root, Document.MIME_TYPE_DIR, directory);
        }
        String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension("m4a"); // so the name stays the same
        Uri target = folder == null ? null
                : DocumentsContract.createDocument(files, folder, type == null ? "audio/mp4" : type, name);
        if (target == null) throw new IOException("The save folder can't be used any more. Choose it again.");
        return copy(file, target);
    }

    /** Finds the folder of a novel. Android would create "Name (1)" next to it. */
    private Uri find(Uri tree, String name) {
        return child(tree, DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)),
                name, true);
    }

    // --- Music -------------------------------------------------------------------------

    private Uri saveInMusic(File file, String directory, String name) throws IOException {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Audio.Media.DISPLAY_NAME, name);
        values.put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4");
        values.put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/Novel Voice/" + directory);
        values.put(MediaStore.Audio.Media.IS_PENDING, 1); // hidden until it is complete
        Uri target = files.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
        if (target == null) throw new IOException("The file couldn't be saved in Music");
        copy(file, target);
        values.clear();
        values.put(MediaStore.Audio.Media.IS_PENDING, 0);
        files.update(target, values, null, null);
        return target;
    }

    // --- both --------------------------------------------------------------------------

    private Uri copy(File file, Uri target) throws IOException {
        try (InputStream in = new FileInputStream(file); OutputStream out = files.openOutputStream(target)) {
            if (out == null) throw new IOException("The file couldn't be saved");
            BookFile.copy(in, out);
            return target;
        } catch (IOException | RuntimeException e) {
            delete(target);
            throw e;
        }
    }

    public void delete(Uri file) {
        try {
            if (DocumentsContract.isTreeUri(file)) DocumentsContract.deleteDocument(files, file);
            else files.delete(file, null, null);
        } catch (IOException | RuntimeException e) {
            Log.i("NovelVoice", "The file is gone or not ours any more: " + e.getMessage());
        }
    }

    static String fileName(String title) {
        String name = title.replaceAll("[\\\\/:*?\"<>|\\x00-\\x1f]", " ").replaceAll("\\s+", " ").trim();
        if (name.length() > 80) name = name.substring(0, 80).trim();
        name = name.replaceAll("^\\.+|[. ]+$", "");
        return name.isEmpty() ? "Novel" : name;
    }
}
