package io.github.iforgamer.novelvoice;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.provider.MediaStore;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Where the backups are, and how often they are made.
 *
 * The folder is the one the user chose for backups. Without it, it is "backup" inside
 * the audio folder. And when that is Music, it is in Documents, because Android allows
 * only audio in Music.
 */
public final class BackupFolder {
    private static final String DIRECTORY = "backup";
    private static final String DOCUMENTS = "Documents/Novel Voice/" + DIRECTORY + "/";

    public static final class Item {
        public final String name;
        public final Uri address;

        Item(String name, Uri address) {
            this.name = name;
            this.address = address;
        }
    }

    private final ContentResolver files;
    private final SharedPreferences saved;
    private final SaveFolder audio;

    public BackupFolder(Context context) {
        files = context.getContentResolver();
        saved = context.getSharedPreferences("backup", Context.MODE_PRIVATE);
        audio = new SaveFolder(context);
    }

    // --- settings ----------------------------------------------------------------------

    /** Hours between two backups, or 0 for never. */
    public int every() {
        return saved.getInt("every", 0);
    }

    public void setEvery(int hours) {
        saved.edit().putInt("every", hours).apply();
    }

    /** How many automatic backups stay. */
    public int keep() {
        return saved.getInt("keep", 5);
    }

    public void setKeep(int count) {
        saved.edit().putInt("keep", count).apply();
    }

    /** When the last automatic backup was made, or 0. */
    public long last() {
        return saved.getLong("last", 0);
    }

    /** Why the last automatic backup failed, or empty. */
    public String problem() {
        return saved.getString("problem", "");
    }

    void setResult(long time, String problem) {
        SharedPreferences.Editor edit = saved.edit().putString("problem", problem);
        if (problem.isEmpty()) edit.putLong("last", time);
        edit.apply();
    }

    // --- the folder --------------------------------------------------------------------

    private Uri chosen() {
        String address = saved.getString("address", "");
        return address.isEmpty() ? null : Uri.parse(address);
    }

    public boolean isChosen() {
        return chosen() != null;
    }

    public void choose(Uri folder) {
        files.takePersistableUriPermission(folder,
                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        saved.edit().putString("address", folder.toString()).apply();
    }

    public void useUsual() {
        saved.edit().remove("address").apply();
    }

    /** The name to show. */
    public String name() {
        if (chosen() != null) return SaveFolder.name(chosen());
        return audio.chosen() != null ? audio.name() + "/" + DIRECTORY : DOCUMENTS.substring(0, DOCUMENTS.length() - 1);
    }

    /** The tree that Android gave us access to, or null for Documents. */
    private Uri tree() {
        return chosen() != null ? chosen() : audio.chosen();
    }

    private Uri directory(boolean create) throws IOException {
        Uri tree = tree();
        Uri root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        if (chosen() != null) return root;
        Uri inside = audio.child(tree, root, DIRECTORY, true);
        return inside != null || !create ? inside
                : DocumentsContract.createDocument(files, root, Document.MIME_TYPE_DIR, DIRECTORY);
    }

    /** Creates an empty file for a backup. */
    Uri create(String name) throws IOException {
        Uri file;
        try {
            if (tree() == null) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                values.put(MediaStore.MediaColumns.MIME_TYPE, "application/zip");
                values.put(MediaStore.MediaColumns.RELATIVE_PATH, DOCUMENTS);
                file = files.insert(documents(), values);
            } else {
                Uri directory = directory(true);
                file = directory == null ? null : DocumentsContract.createDocument(files, directory, "application/zip", name);
            }
        } catch (SecurityException | IllegalArgumentException | IOException e) {
            throw new IOException("The backup folder can't be used any more. Choose it again.", e);
        }
        if (file == null) throw new IOException("The backup folder can't be used any more. Choose it again.");
        return file;
    }

    private static Uri documents() {
        return MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
    }

    /** Our backups in the folder, the newest first. The names have the date, so they sort it. */
    public List<Item> list() {
        List<Item> found = new ArrayList<>();
        try {
            if (tree() == null) {
                String[] columns = {MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME};
                try (Cursor cursor = files.query(documents(), columns, MediaStore.MediaColumns.RELATIVE_PATH + "=?",
                        new String[]{DOCUMENTS}, null)) {
                    while (cursor != null && cursor.moveToNext()) {
                        add(found, cursor.getString(1), ContentUris.withAppendedId(documents(), cursor.getLong(0)));
                    }
                }
            } else {
                Uri directory = directory(false);
                if (directory == null) return found;
                Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree(), DocumentsContract.getDocumentId(directory));
                String[] columns = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME};
                try (Cursor cursor = files.query(children, columns, null, null, null)) {
                    while (cursor != null && cursor.moveToNext()) {
                        add(found, cursor.getString(1), DocumentsContract.buildDocumentUriUsingTree(tree(), cursor.getString(0)));
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            return found; // the folder is gone. The next backup says so.
        }
        found.sort(Comparator.comparing((Item i) -> day(i.name)).reversed());
        return found;
    }

    private static void add(List<Item> found, String name, Uri address) {
        if (name != null && name.startsWith(Backup.NAME) && name.endsWith(".zip")) found.add(new Item(name, address));
    }

    private static String day(String name) {
        return name.substring(Backup.NAME.length()).replace(Backup.AUTOMATIC, "");
    }

    void delete(Uri file) {
        audio.delete(file);
    }
}
