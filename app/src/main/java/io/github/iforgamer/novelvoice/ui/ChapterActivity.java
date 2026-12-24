package io.github.iforgamer.novelvoice.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import io.github.iforgamer.novelvoice.App;
import io.github.iforgamer.novelvoice.R;
import io.github.iforgamer.novelvoice.book.Chapter;
import io.github.iforgamer.novelvoice.book.Fixes;
import io.github.iforgamer.novelvoice.book.Library;

/** The text of one chapter as the voice will read it. A tap leaves a paragraph out. */
public class ChapterActivity extends Activity {
    static final String BOOK = "book", EPISODE = "episode", INDEX = "index", PARAGRAPH = "paragraph";

    private Library library;
    private String id;
    private int episode, index;
    private List<Chapter> chapters = new ArrayList<>(); // of this episode
    private Chapter chapter = new Chapter("", new ArrayList<>());
    private Fixes fixes = new Fixes();
    private ListView text;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_chapter);
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);
        library = ((App) getApplication()).library();
        id = getIntent().getStringExtra(BOOK);
        text = findViewById(R.id.text);
        text.setAdapter(adapter);
        text.setOnItemClickListener((parent, view, i, itemId) -> {
            int place = i - 1; // the title is the first row
            if (place >= 0 && fixes.ruleFor(chapter.paragraphs.get(place)) != null) {
                askPutBack(chapter.paragraphs.get(place));
                return;
            }
            if (!chapter.leftOut.remove(place)) chapter.leftOut.add(place);
            save();
        });
        text.setOnItemLongClickListener((parent, view, i, itemId) -> {
            String[] choices = i == 0 ? new String[]{getString(R.string.fixes)}
                    : new String[]{getString(R.string.fixes), getString(R.string.leave_out_everywhere)};
            new AlertDialog.Builder(this).setItems(choices, (dialog, which) -> {
                if (which == 0) startActivity(new Intent(this, FixesActivity.class).putExtra(FixesActivity.BOOK, id));
                else leaveOutEverywhere(chapter.paragraphs.get(i - 1));
            }).show();
            return true;
        });
        findViewById(R.id.skip).setOnClickListener(v -> {
            chapter.skip = !chapter.skip;
            save();
        });
        findViewById(R.id.previous).setOnClickListener(v -> move(-1));
        findViewById(R.id.next).setOnClickListener(v -> move(1));
        if (!open(getIntent().getIntExtra(EPISODE, 1), getIntent().getIntExtra(INDEX, 0))) finish();
        else if (state == null) text.setSelection(getIntent().getIntExtra(PARAGRAPH, Chapter.TITLE) + 1);
    }

    @Override
    protected void onStart() {
        super.onStart();
        fixes = library.fixes(id); // they can change on their own screen
        adapter.notifyDataSetChanged();
    }

    private void leaveOutEverywhere(String line) {
        if (fixes.ruleFor(line) == null) fixes.lines.add(line);
        saveFixes();
        Toast.makeText(this, "Left out of every chapter", Toast.LENGTH_SHORT).show();
    }

    private void askPutBack(String line) {
        new AlertDialog.Builder(this).setMessage("This line is left out of every chapter.")
                .setPositiveButton("Put it back", (dialog, which) -> {
                    fixes.lines.remove(fixes.ruleFor(line));
                    saveFixes();
                })
                .setNegativeButton(R.string.cancel, null).show();
    }

    private void saveFixes() {
        try {
            library.saveFixes(id, fixes);
        } catch (IOException e) {
            Toast.makeText(this, "Your choice couldn't be saved. Is the phone full?", Toast.LENGTH_LONG).show();
        }
        adapter.notifyDataSetChanged();
    }

    /** Opens a chapter. An index of -1 is the last chapter of the episode. */
    private boolean open(int newEpisode, int newIndex) {
        try {
            List<Chapter> found = library.text(id, newEpisode);
            if (newIndex < 0) newIndex = found.size() - 1;
            if (newIndex < 0 || newIndex >= found.size()) return false;
            chapters = found;
            episode = newEpisode;
            index = newIndex;
            chapter = found.get(newIndex);
            // Kept in the intent, so turning the screen stays on this chapter.
            getIntent().putExtra(EPISODE, episode).putExtra(INDEX, index);
            show();
            return true;
        } catch (IOException e) { // there is no such episode
            return false;
        }
    }

    private void move(int step) {
        int wanted = index + step;
        boolean moved = wanted >= 0 && wanted < chapters.size() ? open(episode, wanted)
                : open(episode + step, step > 0 ? 0 : -1);
        if (moved) text.setSelection(0);
        else Toast.makeText(this, step > 0 ? "This is the last chapter" : "This is the first chapter",
                Toast.LENGTH_SHORT).show();
    }

    private void save() {
        try {
            library.leaveOut(id, episode, index, chapter.skip, chapter.leftOut);
        } catch (IOException e) {
            Toast.makeText(this, "Your choice couldn't be saved. Is the phone full?", Toast.LENGTH_LONG).show();
        }
        show();
    }

    private void show() {
        ((TextView) findViewById(R.id.state)).setText("Episode " + episode + ", "
                + MainActivity.count(chapter.words(), "word") + (chapter.skip ? ", left out" : ""));
        ((Button) findViewById(R.id.skip)).setText(chapter.skip ? R.string.put_back : R.string.leave_out);
        adapter.notifyDataSetChanged();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        finish();
        return true;
    }

    private final BaseAdapter adapter = new BaseAdapter() {
        @Override public int getCount() { return chapter.paragraphs.size() + 1; }
        @Override public Object getItem(int i) { return i; }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int i, View row, ViewGroup parent) {
            if (row == null) row = getLayoutInflater().inflate(R.layout.row_line, parent, false);
            TextView view = (TextView) row;
            String title = chapter.title.isEmpty() ? "(no title)" : chapter.title;
            view.setText(i == 0 ? title : chapter.paragraphs.get(i - 1));
            view.setTypeface(null, i == 0 ? Typeface.BOLD : Typeface.NORMAL);
            boolean out = chapter.skip || chapter.leftOut.contains(i - 1)
                    || i > 0 && fixes.ruleFor(chapter.paragraphs.get(i - 1)) != null;
            view.setTextColor(getColor(out ? R.color.soft : R.color.ink));
            int flags = view.getPaintFlags();
            view.setPaintFlags(out ? flags | Paint.STRIKE_THRU_TEXT_FLAG : flags & ~Paint.STRIKE_THRU_TEXT_FLAG);
            return row;
        }
    };
}
