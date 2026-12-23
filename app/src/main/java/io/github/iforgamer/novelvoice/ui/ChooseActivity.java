package io.github.iforgamer.novelvoice.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ListView;
import android.widget.TextView;

import java.util.List;

import io.github.iforgamer.novelvoice.App;
import io.github.iforgamer.novelvoice.R;
import io.github.iforgamer.novelvoice.book.BookFile;
import io.github.iforgamer.novelvoice.book.Library;

/** The novels inside a backup, each in its own box. */
public class ChooseActivity extends Activity {
    static final String KEY = "key", TITLE = "title";
    private static final String KEYS = "keys", TITLES = "titles", CHAPTERS = "chapters";

    static Intent with(Context context, List<BookFile.Found> novels) {
        String[] keys = new String[novels.size()], titles = new String[novels.size()];
        int[] chapters = new int[novels.size()];
        for (int i = 0; i < keys.length; i++) {
            keys[i] = novels.get(i).key;
            titles[i] = novels.get(i).title;
            chapters[i] = novels.get(i).chapters;
        }
        return new Intent(context, ChooseActivity.class)
                .putExtra(KEYS, keys).putExtra(TITLES, titles).putExtra(CHAPTERS, chapters);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_choose);
        String[] keys = getIntent().getStringArrayExtra(KEYS);
        String[] titles = getIntent().getStringArrayExtra(TITLES);
        int[] chapters = getIntent().getIntArrayExtra(CHAPTERS);
        Library library = ((App) getApplication()).library();
        String[] states = new String[keys.length];
        for (int i = 0; i < keys.length; i++) {
            Library.Book book = library.withTitle(titles[i]);
            int more = book == null ? 0 : chapters[i] - book.chapters();
            states[i] = MainActivity.count(chapters[i], "chapter")
                    + (book == null ? "" : more > 0 ? ", " + more + " new" : ", already added");
        }
        ListView list = findViewById(R.id.choices);
        list.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return keys.length; }
            @Override public Object getItem(int i) { return titles[i]; }
            @Override public long getItemId(int i) { return i; }

            @Override
            public View getView(int i, View row, ViewGroup parent) {
                if (row == null) row = getLayoutInflater().inflate(R.layout.row_choice, parent, false);
                ((TextView) row.findViewById(R.id.title)).setText(titles[i]);
                ((TextView) row.findViewById(R.id.state)).setText(states[i]);
                return row;
            }
        });
        list.setOnItemClickListener((parent, view, i, id) -> {
            setResult(RESULT_OK, new Intent().putExtra(KEY, keys[i]).putExtra(TITLE, titles[i]));
            finish();
        });
    }
}
