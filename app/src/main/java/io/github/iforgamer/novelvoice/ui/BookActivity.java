package io.github.iforgamer.novelvoice.ui;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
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
import java.util.TreeSet;

import io.github.iforgamer.novelvoice.App;
import io.github.iforgamer.novelvoice.MakerService;
import io.github.iforgamer.novelvoice.R;
import io.github.iforgamer.novelvoice.book.Library;
import io.github.iforgamer.novelvoice.book.Library.Episode;
import io.github.iforgamer.novelvoice.book.Library.State;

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
        findViewById(R.id.next).setOnClickListener(v -> choose(5));
        findViewById(R.id.all).setOnClickListener(v -> choose(Integer.MAX_VALUE));
        findViewById(R.id.clear).setOnClickListener(v -> choose(0));
        ListView list = findViewById(R.id.episodes);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> tap(book.episodes.get(position)));
        for (Episode e : book.episodes) {
            if (e.state != State.DONE) {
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
        make.setEnabled(!chosen.isEmpty());
        make.setText(chosen.isEmpty() ? "Make audio" : "Make " + MainActivity.count(chosen.size(), "episode"));
        adapter.notifyDataSetChanged();
    }

    /** Selects the next episodes that aren't made yet. */
    private void choose(int most) {
        chosen.clear();
        for (Episode e : book.episodes) {
            if (chosen.size() < most && (e.state == State.NEW || e.state == State.FAILED)) chosen.add(e.number);
        }
        show();
    }

    private void toggle(Episode e) {
        if (!chosen.remove(e.number) && !busy(e)) chosen.add(e.number);
        show();
    }

    private void tap(Episode e) {
        if (e.state != State.DONE) {
            toggle(e);
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(e.audio), "audio/mp4")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (ActivityNotFoundException | SecurityException problem) {
            Toast.makeText(this, "No player could open it. Look in the folder where it was saved.", Toast.LENGTH_LONG).show();
        }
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
        } catch (IOException e) {
            Toast.makeText(this, "The list couldn't be saved. Is the phone full?", Toast.LENGTH_LONG).show();
        }
        show();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(R.string.delete);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) return super.onOptionsItemSelected(item);
        new AlertDialog.Builder(this).setMessage(R.string.delete_question)
                .setPositiveButton(R.string.delete, (dialog, which) -> {
                    library.delete(book.id);
                    finish();
                })
                .setNegativeButton(R.string.cancel, null).show();
        return true;
    }

    // --- the rows ------------------------------------------------------------------

    private static String state(Episode e) {
        switch (e.state) {
            case WAITING: return "Waiting";
            case WORKING: return e.percent < 95 ? "Recording, " + e.percent + "%" : "Joining";
            case DONE: return Math.max(1, Math.round(e.seconds / 60f)) + " min, tap to play";
            case FAILED: return e.error;
            default: return "Not made yet";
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
            state.setText(state(e));
            state.setTextColor(getColor(e.state == State.FAILED ? R.color.problem : R.color.soft));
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
