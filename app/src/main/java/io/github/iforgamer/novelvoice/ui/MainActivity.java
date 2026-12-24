package io.github.iforgamer.novelvoice.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.iforgamer.novelvoice.App;
import io.github.iforgamer.novelvoice.Background;
import io.github.iforgamer.novelvoice.Backup;
import io.github.iforgamer.novelvoice.MakerService;
import io.github.iforgamer.novelvoice.R;
import io.github.iforgamer.novelvoice.SaveFolder;
import io.github.iforgamer.novelvoice.audio.VoiceSettings;
import io.github.iforgamer.novelvoice.book.BookException;
import io.github.iforgamer.novelvoice.book.BookFile;
import io.github.iforgamer.novelvoice.book.Library;
import io.github.iforgamer.novelvoice.player.PlayerMemory;
import io.github.iforgamer.novelvoice.player.PlayerService;

/** The list of novels. New ones come from a file. */
public class MainActivity extends Activity {
    private static final int PICK_FILE = 1, PICK_NOVEL = 2, PICK_FOLDER = 3, SAVE_BACKUP = 4;

    private final ExecutorService background = Executors.newSingleThreadExecutor();
    private final Repeat refresh = new Repeat(this::show);
    private Library library;
    private List<Library.Book> books = new ArrayList<>();
    private View busy;
    private Button open;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_main);
        library = ((App) getApplication()).library();
        busy = findViewById(R.id.busy);
        open = findViewById(R.id.open);
        open.setOnClickListener(v -> pickFile());
        findViewById(R.id.voice).setOnClickListener(v ->
                startActivity(new Intent(this, VoiceActivity.class)));
        findViewById(R.id.find).setOnClickListener(v ->
                startActivity(new Intent(this, FindActivity.class)));
        findViewById(R.id.background).setOnClickListener(v ->
                startActivity(new Intent(this, BackgroundActivity.class)));
        findViewById(R.id.folder).setOnClickListener(v -> askFolder());
        ListView list = findViewById(R.id.books);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> openBook(books.get(position).id));
        if (state == null) takeSharedFile(getIntent());
        if (library.waiting() > 0) MakerService.start(this); // it was interrupted
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, R.string.save_backup, 0, R.string.save_backup);
        menu.add(0, R.string.restore_backup, 1, R.string.restore_backup);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.string.save_backup) {
            String day = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date());
            try {
                startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/zip").putExtra(Intent.EXTRA_TITLE, "Novel Voice backup " + day + ".zip"), SAVE_BACKUP);
            } catch (ActivityNotFoundException e) {
                tell("This phone has no app for choosing files.");
            }
        } else if (item.getItemId() == R.string.restore_backup) {
            pickFile(); // it knows our backups
        }
        return true;
    }

    private void askRestore(File file) {
        if (library.waiting() > 0) {
            tell("Audio is being made now. Press Stop first, then open the backup again.");
            return;
        }
        new AlertDialog.Builder(this).setMessage(R.string.restore_question)
                .setPositiveButton(R.string.restore, (dialog, which) -> {
                    PlayerService.close(this);
                    restore(file);
                })
                .setNegativeButton(R.string.cancel, null).show();
    }

    private void restore(File file) {
        inBackground(() -> {
            Thread.sleep(700); // the player saves its position first
            int count = Backup.restore(this, library, file);
            file.delete();
            return () -> {
                show();
                tell(count(count, "novel") + " restored. If you have the audio files on this phone, press Folder "
                        + "and choose the folder they are in. The app then finds them by their names.");
            };
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        takeSharedFile(intent);
    }

    @Override
    protected void onStart() {
        super.onStart();
        refresh.start();
    }

    @Override
    protected void onStop() {
        refresh.stop();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        background.shutdown();
        super.onDestroy();
    }

    private void show() {
        books = library.books();
        adapter.notifyDataSetChanged();
        findViewById(R.id.empty).setVisibility(books.isEmpty() ? View.VISIBLE : View.GONE);
        showResume();
        boolean stops = !Background.allowed(this) || !Background.interruption(this).isEmpty()
                && !Background.allowed(this, Background.voiceApp(this));
        findViewById(R.id.background).setVisibility(stops ? View.VISIBLE : View.GONE);
        VoiceSettings voice = new VoiceSettings(this);
        ((Button) findViewById(R.id.voice)).setText("Voice: " + VoiceActivity.times(voice.speed()));
        ((Button) findViewById(R.id.folder)).setText("Folder: " + new SaveFolder(this).name());
    }

    static String time(int seconds) {
        return seconds < 3600 ? String.format(java.util.Locale.US, "%d:%02d", seconds / 60, seconds % 60)
                : String.format(java.util.Locale.US, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60);
    }

    /** The button that goes back to where you stopped. */
    private void showResume() {
        PlayerMemory memory = new PlayerMemory(this);
        Button resume = findViewById(R.id.resume);
        resume.setVisibility(View.GONE);
        for (Library.Book book : books) {
            Library.Episode episode = book.id.equals(memory.lastBook()) ? book.episode(memory.lastEpisode()) : null;
            if (episode == null || episode.audio.isEmpty()) continue;
            String place = episode.position > 5 ? " at " + time(episode.position) + ", "
                    + BookActivity.minutes(episode.seconds - episode.position) + " left" : "";
            resume.setText("Continue episode " + episode.number + place + "\n" + book.title);
            resume.setOnClickListener(v -> startActivity(new Intent(this, PlayerActivity.class)
                    .putExtra(PlayerActivity.BOOK, book.id).putExtra(PlayerActivity.EPISODE, episode.number)
                    .putExtra(PlayerActivity.START, true)));
            resume.setVisibility(View.VISIBLE);
        }
    }

    private void openBook(String id) {
        startActivity(new Intent(this, BookActivity.class).putExtra(BookActivity.ID, id));
    }

    // --- a new file ----------------------------------------------------------------

    private void pickFile() {
        // File apps don't agree on the type of a backup, so show every file.
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try {
            startActivityForResult(intent, PICK_FILE);
        } catch (ActivityNotFoundException e) {
            tell("This phone has no app for choosing files.");
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null) return;
        if (request == PICK_FILE) read(data.getData());
        if (request == PICK_NOVEL) {
            String[] keys = data.getStringArrayExtra(ChooseActivity.KEYS);
            String[] titles = data.getStringArrayExtra(ChooseActivity.TITLES);
            List<BookFile.Found> chosen = new ArrayList<>();
            for (int i = 0; i < keys.length; i++) chosen.add(new BookFile.Found(keys[i], titles[i], 0));
            add(opened(), chosen);
        }
        if (request == SAVE_BACKUP) {
            Uri target = data.getData();
            inBackground(() -> {
                Backup.save(this, library, target);
                return () -> tell("Backup saved. Keep it somewhere else too, such as your cloud storage. "
                        + "The audio files aren't in it.");
            });
        }
        if (request == PICK_FOLDER) {
            try {
                SaveFolder folder = new SaveFolder(this);
                folder.choose(data.getData());
                inBackground(() -> {
                    int audio = library.findAudio(folder::find);
                    return () -> {
                        if (audio > 0) tell("Found the audio of " + count(audio, "episode") + " there.");
                    };
                });
            } catch (SecurityException e) {
                tell("Android doesn't allow this folder. Choose another one.");
            }
        }
    }

    private void takeSharedFile(Intent intent) {
        if (Intent.ACTION_SEND.equals(intent.getAction())) read(intent.getParcelableExtra(Intent.EXTRA_STREAM));
        else if (Intent.ACTION_VIEW.equals(intent.getAction())) read(intent.getData());
    }

    private interface Work {
        /** Runs in the background. What it returns runs on the screen afterwards. */
        Runnable run() throws BookException, IOException, InterruptedException;
    }

    private void inBackground(Work work) {
        busy.setVisibility(View.VISIBLE);
        open.setEnabled(false);
        background.execute(() -> {
            Runnable next;
            try {
                next = work.run();
            } catch (BookException e) {
                next = () -> tell(e.getMessage());
            } catch (IOException | InterruptedException | RuntimeException | OutOfMemoryError e) {
                Log.w("NovelVoice", "Could not read the file", e);
                next = () -> tell("This file couldn't be read. " + e.getMessage());
            }
            Runnable last = next;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                busy.setVisibility(View.GONE);
                open.setEnabled(true);
                last.run();
            });
        });
    }

    private void read(Uri uri) {
        if (uri == null) return;
        File copy = opened();
        inBackground(() -> {
            try (InputStream in = getContentResolver().openInputStream(uri);
                 OutputStream out = new FileOutputStream(copy)) {
                if (in == null) throw new IOException("It isn't there any more.");
                BookFile.copy(in, out);
            } catch (SecurityException e) {
                throw new BookException("The other app didn't allow this. Use the open button instead.");
            }
            if (Backup.is(copy)) return () -> askRestore(copy);
            List<BookFile.Found> found = new BookFile(copy).contents();
            return () -> {
                if (found.size() == 1) add(copy, found);
                else choose(found);
            };
        });
    }

    private File opened() {
        return new File(getCacheDir(), "opened.zip");
    }

    private void choose(List<BookFile.Found> found) {
        startActivityForResult(ChooseActivity.with(this, found), PICK_NOVEL);
    }

    private void add(File file, List<BookFile.Found> novels) {
        inBackground(() -> {
            Library.Book[] last = new Library.Book[1];
            for (BookFile.Found novel : novels) {
                last[0] = library.add(novel.title, new BookFile(file).read(novel, getCacheDir()));
            }
            file.delete();
            return () -> {
                if (novels.size() == 1) openBook(last[0].id);
                else show();
            };
        });
    }

    // --- the save folder -----------------------------------------------------------

    private void askFolder() {
        new AlertDialog.Builder(this).setMessage(R.string.folder_note)
                .setPositiveButton(R.string.choose_folder, (dialog, which) -> {
                    try {
                        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), PICK_FOLDER);
                    } catch (ActivityNotFoundException e) {
                        tell("This phone has no app for choosing folders.");
                    }
                })
                .setNeutralButton(R.string.use_music, (dialog, which) -> {
                    new SaveFolder(this).useMusic();
                    show();
                })
                .setNegativeButton(R.string.cancel, null).show();
    }

    private void tell(String text) {
        new AlertDialog.Builder(this).setMessage(text).setPositiveButton(android.R.string.ok, null).show();
    }

    // --- the rows ------------------------------------------------------------------

    static String count(int number, String word) {
        return number + " " + word + (number == 1 ? "" : "s");
    }

    private final BaseAdapter adapter = new BaseAdapter() {
        @Override public int getCount() { return books.size(); }
        @Override public Object getItem(int i) { return books.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int i, View row, ViewGroup parent) {
            if (row == null) row = getLayoutInflater().inflate(R.layout.row_book, parent, false);
            Library.Book book = books.get(i);
            int waiting = book.count(Library.State.WAITING) + book.count(Library.State.WORKING);
            int failed = book.count(Library.State.FAILED);
            String state = count(book.episodes.size(), "episode") + ", " + book.count(Library.State.DONE) + " ready";
            if (waiting > 0) state += ", " + waiting + " in progress";
            if (failed > 0) state += ", " + failed + " failed";
            ((TextView) row.findViewById(R.id.title)).setText(book.title);
            ((TextView) row.findViewById(R.id.state)).setText(state);
            return row;
        }
    };
}
