package io.github.iforgamer.novelvoice.ui;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import io.github.iforgamer.novelvoice.R;
import io.github.iforgamer.novelvoice.book.FindPrompt;

/** Makes a search question from a link or a title, for the Gemini app or another one. */
public class FindActivity extends Activity {
    private EditText about;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_find);
        about = findViewById(R.id.about);
        about.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) {
                show();
            }
        });
        Button copy = findViewById(R.id.copy);
        copy.setOnClickListener(v -> {
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Search", prompt()));
            copy.setText(R.string.copied);
        });
        findViewById(R.id.send).setOnClickListener(v -> startActivity(Intent.createChooser(
                new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, prompt()), null)));
        if (state == null) take(getIntent());
        show();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        take(intent);
    }

    /** A video app shares its title and its link as text. */
    private void take(Intent intent) {
        if (!Intent.ACTION_SEND.equals(intent.getAction())) return;
        String title = intent.getStringExtra(Intent.EXTRA_SUBJECT);
        CharSequence text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        String all = text == null ? "" : text.toString();
        if (title != null && !all.contains(title)) all = title + "\n" + all;
        about.setText(all.trim());
    }

    private String prompt() {
        return FindPrompt.write(about.getText().toString());
    }

    private void show() {
        boolean empty = about.getText().toString().trim().isEmpty();
        findViewById(R.id.copy).setEnabled(!empty);
        findViewById(R.id.send).setEnabled(!empty);
        ((Button) findViewById(R.id.copy)).setText(R.string.copy_prompt);
        TextView prompt = findViewById(R.id.prompt);
        prompt.setVisibility(empty ? View.GONE : View.VISIBLE);
        prompt.setText(empty ? "" : prompt());
    }
}
