package io.github.iforgamer.novelvoice.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.text.format.DateUtils;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import io.github.iforgamer.novelvoice.App;
import io.github.iforgamer.novelvoice.R;
import io.github.iforgamer.novelvoice.book.Library;
import io.github.iforgamer.novelvoice.book.Place;

/** Bookmarks, and the last places where you stopped or jumped away. */
public class PlacesActivity extends Activity {
    public static final String BOOK = "book";

    private Library library;
    private String id;
    private List<Place> places = new ArrayList<>();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_places);
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);
        library = ((App) getApplication()).library();
        id = getIntent().getStringExtra(BOOK);
        ListView list = findViewById(R.id.places);
        list.setAdapter(adapter);
        list.setEmptyView(findViewById(R.id.empty));
        list.setOnItemClickListener((parent, view, i, itemId) ->
                play(this, library, id, places.get(i).episode, places.get(i).second));
    }

    @Override
    protected void onStart() {
        super.onStart();
        show();
    }

    private void show() {
        places = new ArrayList<>();
        List<Place> stops = new ArrayList<>();
        for (Place p : library.places(id)) (p.bookmark ? places : stops).add(p);
        places.addAll(stops);
        adapter.notifyDataSetChanged();
    }

    /** Opens the player at a moment, or says why not. */
    static void play(Activity from, Library library, String id, int number, int second) {
        Library.Book book = library.book(id);
        Library.Episode episode = book == null ? null : book.episode(number);
        if (episode == null || episode.audio.isEmpty()) {
            Toast.makeText(from, "The audio of episode " + number + " isn't here. Make it again first.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        from.startActivity(new Intent(from, PlayerActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(PlayerActivity.BOOK, id).putExtra(PlayerActivity.EPISODE, number)
                .putExtra(PlayerActivity.AT, second).putExtra(PlayerActivity.START, true));
    }

    private void remove(Place place) {
        try {
            library.removePlace(id, place);
        } catch (IOException e) {
            Toast.makeText(this, "Your choice couldn't be saved. Is the phone full?", Toast.LENGTH_LONG).show();
        }
        show();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        finish();
        return true;
    }

    private final BaseAdapter adapter = new BaseAdapter() {
        @Override public int getCount() { return places.size(); }
        @Override public Object getItem(int i) { return places.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int i, View row, ViewGroup parent) {
            if (row == null) row = getLayoutInflater().inflate(R.layout.row_place, parent, false);
            Place place = places.get(i);
            CharSequence when = DateUtils.getRelativeTimeSpanString(place.time, System.currentTimeMillis(),
                    DateUtils.MINUTE_IN_MILLIS);
            ((TextView) row.findViewById(R.id.name)).setText("Episode " + place.episode + " at "
                    + MainActivity.time(place.second));
            TextView state = row.findViewById(R.id.state);
            state.setText((place.bookmark ? "Bookmark, " : "You were here, ") + when);
            state.setTextColor(getColor(place.bookmark ? R.color.accent : R.color.soft));
            ((TextView) row.findViewById(R.id.start)).setText(place.text);
            row.findViewById(R.id.remove).setOnClickListener(v -> remove(place));
            return row;
        }
    };
}
