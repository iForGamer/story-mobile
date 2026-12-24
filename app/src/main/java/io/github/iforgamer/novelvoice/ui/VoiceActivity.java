package io.github.iforgamer.novelvoice.ui;

import android.app.Activity;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.IntConsumer;

import io.github.iforgamer.novelvoice.R;
import io.github.iforgamer.novelvoice.audio.Speaker;
import io.github.iforgamer.novelvoice.audio.VoiceSettings;
import io.github.iforgamer.novelvoice.book.Dialogue;

/** Choose the voice app, the voice, the speed and the pitch, and hear a sample. */
public class VoiceActivity extends Activity {
    private static final int SLOWEST = 50, FASTEST = 200, STEP = 5;

    private VoiceSettings settings;
    private TextToSpeech speech;
    private Set<Voice> all; // some voice apps return nothing
    private Spinner engines, voices, dialogue;
    private TextView problem;

    /** Makes 95 into "0.95×". */
    static String times(int percent) {
        return String.format(Locale.US, percent % 10 == 0 ? "%.1f×" : "%.2f×", percent / 100f);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_voice);
        settings = new VoiceSettings(this);
        engines = findViewById(R.id.engine);
        voices = findViewById(R.id.voice);
        dialogue = findViewById(R.id.dialogue);
        problem = findViewById(R.id.problem);
        slider(R.id.speed, R.id.speed_label, R.string.speed, settings.speed(), settings::setSpeed);
        slider(R.id.pitch, R.id.pitch_label, R.string.pitch, settings.pitch(), settings::setPitch);
        findViewById(R.id.test).setOnClickListener(v -> test());
        // To compare many voices: each press chooses the next one and plays it.
        findViewById(R.id.next_voice).setOnClickListener(v ->
                voices.setSelection(voices.getSelectedItemPosition() % Math.max(1, voices.getCount() - 1) + 1));
        findViewById(R.id.normal).setOnClickListener(v -> {
            ((SeekBar) findViewById(R.id.speed)).setProgress((100 - SLOWEST) / STEP);
            ((SeekBar) findViewById(R.id.pitch)).setProgress((100 - SLOWEST) / STEP);
        });
        connect();
    }

    @Override
    protected void onStop() {
        if (speech != null) speech.stop();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (speech != null) speech.shutdown();
        super.onDestroy();
    }

    private void slider(int id, int label, int name, int value, IntConsumer save) {
        SeekBar bar = findViewById(id);
        TextView text = findViewById(label);
        bar.setMax((FASTEST - SLOWEST) / STEP);
        bar.setProgress((value - SLOWEST) / STEP);
        text.setText(getString(name) + ": " + times(value));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean byUser) {
                int percent = SLOWEST + progress * STEP;
                text.setText(getString(name) + ": " + times(percent));
                save.accept(percent);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
    }

    /** Starts the chosen voice app and asks it for its voices. */
    private void connect() {
        if (speech != null) speech.shutdown();
        all = null;
        findViewById(R.id.test).setEnabled(false);
        TextToSpeech[] mine = new TextToSpeech[1];
        mine[0] = speech = new TextToSpeech(getApplicationContext(), status -> engines.post(() -> { // later, because "mine" is still empty now
            if (isDestroyed() || speech != mine[0]) return; // another one was chosen meanwhile
            showEngines();
            showVoices();
            if (status != TextToSpeech.SUCCESS) {
                tell("This voice app didn't start. Open it once, or choose another one.");
                return;
            }
            tell("");
            // An online voice app may ask its server for the list, so don't wait here.
            new Thread(() -> {
                Set<Voice> found = mine[0].getVoices();
                runOnUiThread(() -> {
                    if (isDestroyed() || speech != mine[0]) return;
                    all = found;
                    findViewById(R.id.test).setEnabled(true);
                    showVoices();
                });
            }, "voices").start();
        }), settings.engine().isEmpty() ? null : settings.engine());
        speech.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) {}
            @Override public void onDone(String id) {}
            @Override public void onError(String id) {
                runOnUiThread(() -> tell("The voice app had a problem. If it needs internet, check the connection."));
            }
        });
    }

    private void tell(String text) {
        problem.setText(text);
        problem.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void showEngines() {
        List<String> ids = new ArrayList<>(List.of(""));
        List<String> names = new ArrayList<>(List.of("The phone's choice"));
        for (TextToSpeech.EngineInfo engine : speech.getEngines()) {
            ids.add(engine.name);
            names.add(engine.label);
        }
        fill(engines, names, ids, settings.engine(), id -> {
            settings.setEngine(id);
            connect();
        });
    }

    private void showVoices() {
        List<String> ids = new ArrayList<>(List.of(""));
        List<String> names = new ArrayList<>(List.of("Chosen inside the voice app"));
        if (all != null) {
            List<Voice> english = new ArrayList<>();
            for (Voice voice : all) {
                if (voice.getLocale() != null && voice.getLocale().getLanguage().equals("en")
                        && !voice.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) {
                    english.add(voice);
                }
            }
            english.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
            for (Voice voice : english) {
                ids.add(voice.getName());
                names.add(voice.getName() + (voice.isNetworkConnectionRequired() ? " (online)" : ""));
            }
        }
        findViewById(R.id.next_voice).setEnabled(ids.size() > 2);
        fill(voices, names, ids, settings.voice(), id -> {
            settings.setVoice(id);
            if (findViewById(R.id.test).isEnabled()) test(); // hear it at once
        });
        List<String> others = new ArrayList<>(names);
        others.set(0, "The same voice");
        fill(dialogue, others, ids, settings.dialogue(), settings::setDialogue);
    }

    private interface Choice {
        void take(String id);
    }

    private void fill(Spinner spinner, List<String> names, List<String> ids, String current, Choice choice) {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, names);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setOnItemSelectedListener(null);
        spinner.setAdapter(adapter);
        int now = Math.max(0, ids.indexOf(current));
        spinner.setSelection(now);
        // While the list still loads, the chosen voice isn't in it. That must not reset it.
        String[] last = {ids.get(now)};
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (ids.get(position).equals(last[0])) return; // Android also calls this for our own choice
                last[0] = ids.get(position);
                choice.take(last[0]);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void test() {
        tell("");
        TextToSpeech speech = this.speech;
        Set<Voice> all = this.all;
        new Thread(() -> {
            Speaker.apply(speech, settings, all);
            Voice other = Speaker.find(settings.dialogue(), all);
            if (other == null) {
                speech.speak(getString(R.string.sample), TextToSpeech.QUEUE_FLUSH, null, "sample");
                return;
            }
            Voice story = speech.getVoice();
            speech.stop();
            for (Dialogue.Run run : Dialogue.split(getString(R.string.sample))) {
                speech.setVoice(run.spoken || story == null ? other : story);
                speech.speak(run.text, TextToSpeech.QUEUE_ADD, null, "sample");
            }
        }, "sample").start();
    }
}
