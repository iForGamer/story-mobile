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
    /** The answer: one or more novels. */
    public static final String KEYS = "keys", TITLES = "titles";
    private static final String CHAPTERS = "chapters", JOIN_KEY = "join key", JOIN_TITLE = "join title";

    public static Intent with(Context context, List<BookFile.Found> novels) {
        String[] keys = new String[novels.size()], titles = new String[novels.size()];
        int[] chapters = new int[novels.size()];
        for (int i = 0; i < keys.length; i++) {
            keys[i] = novels.get(i).key;
            titles[i] = novels.get(i).title;
            chapters[i] = novels.get(i).chapters;
        }
        BookFile.Found join = BookFile.join(novels);
        return new Intent(context, ChooseActivity.class)
                .putExtra(JOIN_KEY, join == null ? null : join.key).putExtra(JOIN_TITLE, join == null ? null : join.title)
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
        String join = getIntent().getStringExtra(JOIN_KEY);
        if (join != null) { // a zip with several EPUBs
            View all = getLayoutInflater().inflate(R.layout.header_choices, list, false);
            String title = getIntent().getStringExtra(JOIN_TITLE);
            all.findViewById(R.id.join).setOnClickListener(v -> answer(new String[]{join}, new String[]{title}));
            all.findViewById(R.id.each).setOnClickListener(v -> answer(keys, titles));
            list.addHeaderView(all, null, false);
        }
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
            int at = i - list.getHeaderViewsCount();
            if (at >= 0) answer(new String[]{keys[at]}, new String[]{titles[at]});
        });
    }

    private void answer(String[] keys, String[] titles) {
        setResult(RESULT_OK, new Intent().putExtra(KEYS, keys).putExtra(TITLES, titles));
        finish();
    }
}
