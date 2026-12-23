package io.github.iforgamer.novelvoice.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import io.github.iforgamer.novelvoice.App;
import io.github.iforgamer.novelvoice.R;
import io.github.iforgamer.novelvoice.book.Chapter;
import io.github.iforgamer.novelvoice.book.Library;

/** Every chapter of a novel, to choose which ones are read aloud. */
public class PreviewActivity extends Activity {
    static final String BOOK = "book";
    /** Contents, credits and captions of pictures are shorter than this. */
    private static final int SHORT = 200;

    /** What a row shows. The text itself would fill the memory. */
    private static final class Row {
        int episode, index, words;
        String title, start;
        boolean skip;
        Set<Integer> leftOut;
    }

    private Library library;
    private String id;
    private ListView list;
    private List<Row> rows = new ArrayList<>();
    private boolean shown;
    private int loading; // only the newest load may show its result

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_preview);
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);
        library = ((App) getApplication()).library();
        id = getIntent().getStringExtra(BOOK);
        shown = state != null; // Android scrolls back to the old place
        list = findViewById(R.id.chapters);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, i, itemId) -> startActivity(
                new Intent(this, ChapterActivity.class).putExtra(ChapterActivity.BOOK, id)
                        .putExtra(ChapterActivity.EPISODE, rows.get(i).episode)
                        .putExtra(ChapterActivity.INDEX, rows.get(i).index)));
    }

    @Override
    protected void onStart() {
        super.onStart();
        int mine = ++loading;
        new Thread(() -> { // hundreds of chapters take a moment
            Library.Book book = library.book(id);
            List<Row> found = new ArrayList<>();
            int first = -1;
            for (Library.Episode e : book == null ? new ArrayList<Library.Episode>() : book.episodes) {
                if (first < 0 && e.state != Library.State.DONE) first = found.size();
                try {
                    List<Chapter> chapters = library.text(id, e.number);
                    for (int i = 0; i < chapters.size(); i++) found.add(row(e.number, i, chapters.get(i)));
                } catch (IOException error) {
                    // One damaged episode must not hide the others.
                }
            }
            int start = Math.max(0, first);
            runOnUiThread(() -> {
                if (mine != loading || isDestroyed()) return;
                rows = found;
                adapter.notifyDataSetChanged();
                if (!shown) list.setSelection(start);
                shown = true;
            });
        }).start();
    }

    private static Row row(int episode, int index, Chapter chapter) {
        Row row = new Row();
        row.episode = episode;
        row.index = index;
        row.words = chapter.words();
        row.title = chapter.title;
        String start = chapter.paragraphs.isEmpty() ? "" : chapter.paragraphs.get(0);
        row.start = start.substring(0, Math.min(start.length(), 90));
        row.skip = chapter.skip;
        row.leftOut = new TreeSet<>(chapter.leftOut);
        return row;
    }

    private void toggle(Row row) {
        try {
            library.leaveOut(id, row.episode, row.index, !row.skip, row.leftOut);
            row.skip = !row.skip;
        } catch (IOException e) {
            Toast.makeText(this, "Your choice couldn't be saved. Is the phone full?", Toast.LENGTH_LONG).show();
        }
        adapter.notifyDataSetChanged();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        finish();
        return true;
    }

    private final BaseAdapter adapter = new BaseAdapter() {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int i, View view, ViewGroup parent) {
            if (view == null) view = getLayoutInflater().inflate(R.layout.row_chapter, parent, false);
            Row row = rows.get(i);
            TextView name = view.findViewById(R.id.name), state = view.findViewById(R.id.state);
            name.setText(row.title.isEmpty() ? "Chapter " + (i + 1) : row.title);
            name.setTextColor(getColor(row.skip ? R.color.soft : R.color.ink));
            boolean odd = row.words < SHORT && !row.skip;
            state.setText("Episode " + row.episode + ", " + MainActivity.count(row.words, "word")
                    + (row.skip ? ", left out" : odd ? ", very short"
                    : row.leftOut.isEmpty() ? "" : ", " + row.leftOut.size() + " left out"));
            state.setTextColor(getColor(odd ? R.color.problem : R.color.soft));
            ((TextView) view.findViewById(R.id.start)).setText(row.start);
            CheckBox check = view.findViewById(R.id.check);
            check.setChecked(!row.skip);
            check.setContentDescription("Read " + name.getText() + " aloud");
            check.setOnClickListener(v -> toggle(row));
            return view;
        }
    };
}
