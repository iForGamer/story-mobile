package io.github.iforgamer.novelvoice.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import io.github.iforgamer.novelvoice.App;
import io.github.iforgamer.novelvoice.R;
import io.github.iforgamer.novelvoice.audio.Speaker;
import io.github.iforgamer.novelvoice.audio.VoiceSettings;
import io.github.iforgamer.novelvoice.book.Fixes;
import io.github.iforgamer.novelvoice.book.Library;

/** How words are said in one novel, and the lines that are left out everywhere. */
public class FixesActivity extends Activity {
    static final String BOOK = "book";

    private Library library;
    private String id;
    private Fixes fixes;
    private EditText written, said;
    private TextToSpeech speech;
    private boolean ready;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_fixes);
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);
        library = ((App) getApplication()).library();
        id = getIntent().getStringExtra(BOOK);
        fixes = library.fixes(id);
        written = findViewById(R.id.written);
        said = findViewById(R.id.said);
        ListView list = findViewById(R.id.fixes);
        list.setAdapter(adapter);
        list.setEmptyView(findViewById(R.id.empty));
        list.setOnItemClickListener((parent, view, i, itemId) -> tap(i));
        findViewById(R.id.listen).setOnClickListener(v -> listen());
        findViewById(R.id.add).setOnClickListener(v -> add());
        String engine = new VoiceSettings(this).engine();
        speech = new TextToSpeech(getApplicationContext(), status -> ready = status == TextToSpeech.SUCCESS,
                engine.isEmpty() ? null : engine);
    }

    @Override
    protected void onDestroy() {
        speech.shutdown();
        super.onDestroy();
    }

    private static String text(EditText field) {
        return field.getText().toString().trim().replaceAll("\\s+", " ");
    }

    /** Says the new form, or the written one while the new one is empty. */
    private void listen() {
        String text = text(said).isEmpty() ? text(written) : text(said);
        if (text.isEmpty()) return;
        if (!ready) {
            Toast.makeText(this, "The voice app didn't start. Look in Voice and speed.", Toast.LENGTH_LONG).show();
            return;
        }
        VoiceSettings settings = new VoiceSettings(this);
        TextToSpeech speech = this.speech;
        new Thread(() -> { // an online voice app can be slow to answer
            Speaker.apply(speech, settings, speech.getVoices());
            speech.speak(text, TextToSpeech.QUEUE_FLUSH, null, "word");
        }, "word").start();
    }

    private void add() {
        String from = text(written), to = text(said);
        if (from.isEmpty() || to.isEmpty()) {
            Toast.makeText(this, "Fill in both boxes", Toast.LENGTH_SHORT).show();
            return;
        }
        fixes.words.remove(from); // so a change from "xu" to "Xu" is kept
        fixes.words.put(from, to);
        written.setText("");
        said.setText("");
        save();
    }

    private void tap(int i) {
        List<String> words = new ArrayList<>(fixes.words.keySet());
        if (i < words.size()) { // back into the boxes, to change it
            written.setText(words.get(i));
            said.setText(fixes.words.get(words.get(i)));
        }
        new AlertDialog.Builder(this).setMessage(i < words.size()
                        ? "Remove the fix for \u201c" + words.get(i) + "\u201d? To change it, press Cancel and edit the boxes."
                        : "Read this line again in every chapter?")
                .setPositiveButton(i < words.size() ? "Remove" : "Read it", (dialog, which) -> {
                    if (i < words.size()) {
                        fixes.words.remove(words.get(i));
                        written.setText("");
                        said.setText("");
                    } else {
                        fixes.lines.remove(i - words.size());
                    }
                    save();
                })
                .setNegativeButton(R.string.cancel, null).show();
    }

    private void save() {
        try {
            library.saveFixes(id, fixes);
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
        @Override public int getCount() { return fixes.words.size() + fixes.lines.size(); }
        @Override public Object getItem(int i) { return i; }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int i, View row, ViewGroup parent) {
            if (row == null) row = getLayoutInflater().inflate(R.layout.row_fix, parent, false);
            List<String> words = new ArrayList<>(fixes.words.keySet());
            boolean word = i < words.size();
            ((TextView) row.findViewById(R.id.name)).setText(word ? words.get(i) : fixes.lines.get(i - words.size()));
            ((TextView) row.findViewById(R.id.state)).setText(word ? "Say: " + fixes.words.get(words.get(i))
                    : "Left out of every chapter");
            return row;
        }
    };
}
