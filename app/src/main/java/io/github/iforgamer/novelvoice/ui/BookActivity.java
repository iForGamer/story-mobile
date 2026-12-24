package io.github.iforgamer.novelvoice.ui;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import io.github.iforgamer.novelvoice.App;
import io.github.iforgamer.novelvoice.Background;
import io.github.iforgamer.novelvoice.MakerService;
import io.github.iforgamer.novelvoice.R;
import io.github.iforgamer.novelvoice.SaveFolder;
import io.github.iforgamer.novelvoice.book.Library;
import io.github.iforgamer.novelvoice.book.Library.Episode;
import io.github.iforgamer.novelvoice.book.Library.State;
import io.github.iforgamer.novelvoice.player.PlayerMemory;
import io.github.iforgamer.novelvoice.player.PlayerService;

/** One novel: choose episodes and make them. */
public class BookActivity extends Activity {
    public static final String ID = "id";
    private static final String CHOSEN = "chosen";

    private final TreeSet<Integer> chosen = new TreeSet<>();
    private final Repeat refresh = new Repeat(this::show);
    private Library library;
    private Library.Book book;
    private Button make, stop;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_book);
        setTitle("");
        library = ((App) getApplication()).library();
        book = library.book(getIntent().getStringExtra(ID));
        if (book == null) {
            finish();
            return;
        }
        if (state != null) chosen.addAll(state.getIntegerArrayList(CHOSEN));
        ((TextView) findViewById(R.id.title)).setText(book.title);
        make = findViewById(R.id.make);
        stop = findViewById(R.id.stop);
        make.setOnClickListener(v -> make());
        stop.setOnClickListener(v -> {
            MakerService.stop(this);
            show();
        });
        findViewById(R.id.delete_chosen).setOnClickListener(v -> askDelete(withAudio(), ""));
        findViewById(R.id.next).setOnClickListener(v -> choose(5));
        findViewById(R.id.all).setOnClickListener(v -> choose(Integer.MAX_VALUE));
        findViewById(R.id.clear).setOnClickListener(v -> choose(0));
        findViewById(R.id.preview).setOnClickListener(v -> startActivity(
                new Intent(this, PreviewActivity.class).putExtra(PreviewActivity.BOOK, book.id)));
        ListView list = findViewById(R.id.episodes);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> tap(book.episodes.get(position)));
        int here = here();
        for (Episode e : book.episodes) {
            if (here > 0 ? e.number == here : e.state != State.DONE) {
                list.setSelection(Math.max(0, book.episodes.indexOf(e) - 1));
                break;
            }
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putIntegerArrayList(CHOSEN, new ArrayList<>(chosen));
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

    /** The episode where you stopped in this novel, or 0. */
    private int here() {
        int last = new PlayerMemory(this).lastEpisodeOf(book.id);
        if (last > 0) return last;
        for (Episode e : book.episodes) if (e.position > 5) last = e.number; // from an older version
        return last;
    }

    private static boolean busy(Episode e) {
        return e.state == State.WAITING || e.state == State.WORKING;
    }

    private void show() {
        Library.Book now = library.book(book.id);
        if (now == null) {
            finish();
            return;
        }
        book = now;
        boolean working = false;
        for (Episode e : book.episodes) {
            if (busy(e)) {
                chosen.remove(e.number);
                working = true;
            }
        }
        stop.setVisibility(working ? View.VISIBLE : View.GONE);
        findViewById(R.id.delete_chosen).setVisibility(withAudio().isEmpty() ? View.GONE : View.VISIBLE);
        make.setEnabled(!chosen.isEmpty());
        make.setText(chosen.isEmpty() ? "Make audio" : "Make " + MainActivity.count(chosen.size(), "episode"));
        adapter.notifyDataSetChanged();
    }

    /** Selects the next episodes that aren't made yet. */
    private void choose(int most) {
        chosen.clear();
        for (Episode e : book.episodes) {
            if (chosen.size() < most && !e.heard && (e.state == State.NEW || e.state == State.FAILED)) chosen.add(e.number);
        }
        show();
    }

    private void toggle(Episode e) {
        if (!chosen.remove(e.number) && !busy(e)) chosen.add(e.number);
        show();
    }

    /** The selected episodes that have a file. */
    private List<Episode> withAudio() {
        List<Episode> found = new ArrayList<>();
        for (Episode e : book.episodes) if (chosen.contains(e.number) && !e.audio.isEmpty()) found.add(e);
        return found;
    }

    private void askCancel(Episode e) {
        new AlertDialog.Builder(this)
                .setMessage("Cancel episode " + e.number + "? What was recorded of it is deleted. Other episodes go on.")
                .setPositiveButton(R.string.cancel_episode, (dialog, which) -> {
                    try {
                        MakerService.cancel(library, book.id, e.number);
                    } catch (IOException error) {
                        Toast.makeText(this, "The list couldn't be saved. Is the phone full?", Toast.LENGTH_LONG).show();
                    }
                    show();
                })
                .setNegativeButton(R.string.keep, null).show();
    }

    private void tap(Episode e) {
        if (busy(e)) {
            askCancel(e);
            return;
        }
        if (e.state != State.DONE) {
            toggle(e);
            return;
        }
        startActivity(new Intent(this, PlayerActivity.class).putExtra(PlayerActivity.BOOK, book.id)
                .putExtra(PlayerActivity.EPISODE, e.number).putExtra(PlayerActivity.START, true));
    }

    private void make() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 0); // it works without, too
        }
        try {
            library.queue(book.id, new ArrayList<>(chosen));
            chosen.clear();
            MakerService.start(this);
            if (!Background.allowed(this) && !Background.asked(this)) {
                startActivity(new Intent(this, BackgroundActivity.class));
            }
        } catch (IOException e) {
            Toast.makeText(this, "The list couldn't be saved. Is the phone full?", Toast.LENGTH_LONG).show();
        }
        show();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, R.string.search, 0, R.string.search).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        menu.add(0, R.string.places, 0, R.string.places).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        menu.add(0, R.string.fixes, 0, R.string.fixes);
        menu.add(0, R.string.delete_heard, 1, R.string.delete_heard);
        menu.add(0, R.string.always_delete, 2, R.string.always_delete).setCheckable(true);
        menu.add(0, R.string.delete, 3, R.string.delete);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        menu.findItem(R.string.always_delete).setChecked(new PlayerMemory(this).deletesHeard());
        return true;
    }

    private void deleteHeard() {
        List<Episode> heard = new ArrayList<>();
        for (Episode e : book.episodes) if (e.heard && !e.audio.isEmpty() && !busy(e)) heard.add(e);
        if (heard.isEmpty()) {
            Toast.makeText(this, "You haven't heard any episode to the end yet", Toast.LENGTH_LONG).show();
            return;
        }
        askDelete(heard, " you heard");
    }

    private void askDelete(List<Episode> episodes, String which) {
        int seconds = 0;
        List<Integer> numbers = new ArrayList<>();
        for (Episode e : episodes) {
            seconds += e.seconds;
            numbers.add(e.number);
        }
        new AlertDialog.Builder(this)
                .setMessage("Delete the audio of " + MainActivity.count(numbers.size(), "episode") + which + " ("
                        + minutes(seconds) + ")? The text stays, so you can make them again.")
                .setPositiveButton(R.string.delete_audio, (dialog, button) -> deleteAudio(numbers))
                .setNegativeButton(R.string.cancel, null).show();
    }

    private void deleteAudio(List<Integer> numbers) {
        PlayerService.forget(this, book.id, numbers);
        chosen.removeAll(numbers);
        for (int number : numbers) {
            try {
                String address = library.forgetAudio(book.id, number);
                if (!address.isEmpty()) new SaveFolder(this).delete(Uri.parse(address));
            } catch (IOException e) {
                Toast.makeText(this, "The list couldn't be saved. Is the phone full?", Toast.LENGTH_LONG).show();
                break;
            }
        }
        show();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.string.search) {
            startActivity(new Intent(this, SearchActivity.class).putExtra(SearchActivity.BOOK, book.id));
            return true;
        }
        if (item.getItemId() == R.string.places) {
            startActivity(new Intent(this, PlacesActivity.class).putExtra(PlacesActivity.BOOK, book.id));
            return true;
        }
        if (item.getItemId() == R.string.fixes) {
            startActivity(new Intent(this, FixesActivity.class).putExtra(FixesActivity.BOOK, book.id));
            return true;
        }
        if (item.getItemId() == R.string.delete_heard) {
            deleteHeard();
            return true;
        }
        if (item.getItemId() == R.string.always_delete) {
            new PlayerMemory(this).setDeletesHeard(!item.isChecked());
            return true;
        }
        if (item.getItemId() != R.string.delete) return super.onOptionsItemSelected(item);
        new AlertDialog.Builder(this).setMessage(R.string.delete_question)
                .setPositiveButton(R.string.delete, (dialog, which) -> {
                    library.delete(book.id);
                    finish();
                })
                .setNegativeButton(R.string.cancel, null).show();
        return true;
    }

    // --- the rows ------------------------------------------------------------------

    static String minutes(int seconds) {
        return Math.max(1, Math.round(seconds / 60f)) + " min";
    }

    private static String state(Episode e) {
        switch (e.state) {
            case WAITING: return "Waiting";
            case WORKING: return e.percent < 95 ? "Recording, " + e.percent + "%" : "Joining";
            case DONE:
                if (e.position > 5) return minutes(e.seconds - e.position) + " left";
                return minutes(e.seconds) + (e.heard ? ", heard" : ", tap to play");
            case FAILED: return e.error;
            default: return e.heard ? "Heard, audio deleted" : e.position > 5 ? "No audio, you stopped at " + MainActivity.time(e.position) : "Not made yet";
        }
    }

    private final BaseAdapter adapter = new BaseAdapter() {
        @Override public int getCount() { return book.episodes.size(); }
        @Override public Object getItem(int i) { return book.episodes.get(i); }
        @Override public long getItemId(int i) { return book.episodes.get(i).number; }

        @Override
        public View getView(int i, View row, ViewGroup parent) {
            if (row == null) row = getLayoutInflater().inflate(R.layout.row_episode, parent, false);
            Episode e = book.episodes.get(i);
            TextView state = row.findViewById(R.id.state);
            ((TextView) row.findViewById(R.id.name)).setText(e.number + ". " + e.chapters());
            boolean here = e.number == here() && e.state == State.DONE && (e.position > 5 || !e.heard);
            state.setText(!here ? state(e) : e.position > 5
                    ? "You stopped here, at " + MainActivity.time(e.position) + ", " + state(e) : "Next to hear, " + minutes(e.seconds));
            state.setTextColor(getColor(e.state == State.FAILED ? R.color.problem : here ? R.color.accent : R.color.soft));
            CheckBox check = row.findViewById(R.id.check);
            check.setChecked(chosen.contains(e.number));
            check.setEnabled(!busy(e));
            check.setContentDescription("Select episode " + e.number);
            check.setOnClickListener(v -> toggle(e));
            ProgressBar progress = row.findViewById(R.id.progress);
            progress.setVisibility(e.state == State.WORKING ? View.VISIBLE : View.GONE);
            progress.setProgress(e.percent);
            return row;
        }
    };
}
