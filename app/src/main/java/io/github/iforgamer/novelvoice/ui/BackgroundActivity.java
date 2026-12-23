package io.github.iforgamer.novelvoice.ui;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.MenuItem;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import io.github.iforgamer.novelvoice.Background;
import io.github.iforgamer.novelvoice.R;

/** Helps to allow this app and the voice app to work while the screen is off. */
public class BackgroundActivity extends Activity {
    private String voice;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_background);
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);
        Background.setAsked(this);
        findViewById(R.id.allow).setOnClickListener(v -> ask());
        findViewById(R.id.voice_settings).setOnClickListener(v -> openSettings(voice));
        findViewById(R.id.help).setOnClickListener(v ->
                open(new Intent(Intent.ACTION_VIEW, Uri.parse("https://dontkillmyapp.com"))));
    }

    @Override
    protected void onStart() {
        super.onStart();
        show();
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) show(); // Android's question is a window above this one
    }

    private void show() {
        boolean allowed = Background.allowed(this);
        state(R.id.app_state, allowed, "Allowed", "Not allowed yet. Android can stop the recording.");
        findViewById(R.id.allow).setVisibility(allowed ? View.GONE : View.VISIBLE);

        voice = Background.voiceApp(this);
        String name = Background.label(this, voice);
        int shown = name.isEmpty() ? View.GONE : View.VISIBLE;
        boolean voiceAllowed = Background.allowed(this, voice);
        findViewById(R.id.voice_box).setVisibility(shown);
        ((TextView) findViewById(R.id.voice_name)).setText("The voice app: " + name);
        state(R.id.voice_state, voiceAllowed, "Allowed",
                "Open its settings, then Battery, and choose Unrestricted.");
        findViewById(R.id.voice_settings).setVisibility(voiceAllowed ? View.GONE : View.VISIBLE);

        String why = Background.interruption(this);
        TextView last = findViewById(R.id.last);
        last.setText("The last time recording was interrupted: " + why + ".");
        last.setVisibility(why.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void state(int id, boolean good, String yes, String no) {
        TextView view = findViewById(id);
        view.setText(good ? yes : no);
        view.setTextColor(getColor(good ? R.color.soft : R.color.problem));
    }

    @SuppressLint("BatteryLife") // recording takes hours, so the shorter ways don't fit
    private void ask() {
        Intent question = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:" + getPackageName()));
        try {
            startActivity(question);
        } catch (ActivityNotFoundException e) { // some phones took it out
            openSettings(getPackageName());
        }
    }

    private void openSettings(String app) {
        open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + app)));
    }

    private void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "This phone can't open that", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        finish();
        return true;
    }
}
