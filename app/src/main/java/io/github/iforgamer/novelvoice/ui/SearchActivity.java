package io.github.iforgamer.novelvoice.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.style.StyleSpan;
import android.graphics.Typeface;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import io.github.iforgamer.novelvoice.App;
import io.github.iforgamer.novelvoice.R;
import io.github.iforgamer.novelvoice.book.Library;

/** Finds text in a novel. A tap plays from there, or shows the text when there is no audio. */
public class SearchActivity extends Activity {
    public static final String BOOK = "book";
    private static final int MOST = 300;

    private Library library;
    private String id;
    private EditText field;
    private TextView state;
    private String query = "";
    private List<Library.Hit> hits = new ArrayList<>();
    private volatile int newest; // a new search ends the one before

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setContentView(R.layout.activity_search);
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);
        library = ((App) getApplication()).library();
        id = getIntent().getStringExtra(BOOK);
        field = findViewById(R.id.query);
        state = findViewById(R.id.state);
        ListView list = findViewById(R.id.hits);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, i, itemId) -> open(hits.get(i)));
        findViewById(R.id.search).setOnClickListener(v -> search());
        field.setOnEditorActionListener((view, action, event) -> {
            search();
            return true;
        });
        if (saved != null) field.post(this::search); // the field gets its text back
        else field.requestFocus();
    }

    @Override
    protected void onDestroy() {
        newest++;
        super.onDestroy();
    }

    private void search() {
        String wanted = field.getText().toString().trim();
        Library.Book book = library.book(id);
        if (wanted.isEmpty() || book == null) return;
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(field.getWindowToken(), 0);
        query = wanted;
        hits = new ArrayList<>();
        adapter.notifyDataSetChanged();
        state.setText(R.string.searching);
        int mine = ++newest;
        new Thread(() -> {
            List<Library.Hit> found = new ArrayList<>();
            for (Library.Episode episode : book.episodes) {
                if (mine != newest || found.size() >= MOST) break;
                found.addAll(library.search(id, episode, wanted));
            }
            runOnUiThread(() -> {
                if (mine != newest) return;
                hits = found;
                state.setText(found.isEmpty() ? "Nothing found. Try one word, or a part of a name."
                        : found.size() >= MOST ? "The first " + found.size() + " places" : MainActivity.count(found.size(), "place"));
                adapter.notifyDataSetChanged();
            });
        }, "search").start();
    }

    private void open(Library.Hit hit) {
        if (hit.second >= 0) {
            PlacesActivity.play(this, library, id, hit.episode, hit.second);
        } else {
            startActivity(new Intent(this, ChapterActivity.class).putExtra(ChapterActivity.BOOK, id)
                    .putExtra(ChapterActivity.EPISODE, hit.episode).putExtra(ChapterActivity.INDEX, hit.chapter)
                    .putExtra(ChapterActivity.PARAGRAPH, hit.paragraph));
        }
    }

    /** Some text around the words, with the words in bold. */
    private CharSequence snippet(String text) {
        int at = Library.simple(text).indexOf(Library.simple(query));
        if (at < 0 || at + query.length() > text.length()) return text;
        int from = Math.max(0, at - 60);
        while (from > 0 && text.charAt(from) != ' ') from--;
        String start = from > 0 ? "…" : "";
        String shown = start + text.substring(from).trim();
        int bold = shown.indexOf(text.substring(at, at + query.length()));
        SpannableString result = new SpannableString(shown);
        if (bold >= 0) result.setSpan(new StyleSpan(Typeface.BOLD), bold, bold + query.length(), 0);
        return result;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        finish();
        return true;
    }

    private final BaseAdapter adapter = new BaseAdapter() {
        @Override public int getCount() { return hits.size(); }
        @Override public Object getItem(int i) { return hits.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int i, View row, ViewGroup parent) {
            if (row == null) row = getLayoutInflater().inflate(R.layout.row_fix, parent, false);
            Library.Hit hit = hits.get(i);
            ((TextView) row.findViewById(R.id.name)).setText(snippet(hit.text));
            ((TextView) row.findViewById(R.id.state)).setText("Episode " + hit.episode
                    + (hit.second >= 0 ? " at " + MainActivity.time(hit.second) : ", no audio, tap to read"));
            return row;
        }
    };
}
