package io.github.iforgamer.novelvoice.ui;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;

import io.github.iforgamer.novelvoice.R;
import io.github.iforgamer.novelvoice.book.FindPrompt;

/** Makes a search question from a link or a title, for the Gemini app or another one. */
public class FindActivity extends Activity {
    private static final int PICK = 1;
    private static final String FILES = "files";

    private EditText about;
    private ArrayList<Uri> attached = new ArrayList<>(); // the video, or pictures of it

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_find);
        if (state != null) attached = state.getParcelableArrayList(FILES);
        about = findViewById(R.id.about);
        findViewById(R.id.attach).setOnClickListener(v -> {
            if (attached.isEmpty()) {
                pick();
            } else {
                attached.clear();
                show();
            }
        });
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
        findViewById(R.id.send).setOnClickListener(v -> send());
        if (state == null) take(getIntent());
        show();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        take(intent);
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putParcelableArrayList(FILES, attached);
    }

    private void pick() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"video/*", "image/*", "audio/*"})
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), PICK);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "This phone has no app for choosing files.", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK || result != RESULT_OK || data == null) return;
        attached.clear();
        ClipData many = data.getClipData();
        for (int i = 0; many != null && i < many.getItemCount(); i++) attached.add(many.getItemAt(i).getUri());
        if (attached.isEmpty() && data.getData() != null) attached.add(data.getData());
        show();
    }

    private void send() {
        Intent question = question(this, prompt(), attached);
        if (!attached.isEmpty()) { // some apps take only the file, and leave the text out
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Search", prompt()));
        }
        try {
            startActivity(Intent.createChooser(question, null));
        } catch (SecurityException e) { // the other app took its permission back
            Toast.makeText(this, "This file can't be opened any more. Add it again.", Toast.LENGTH_LONG).show();
        }
    }

    /** The question for another app, with the files and the permission to read them. */
    public static Intent question(Context context, String text, ArrayList<Uri> files) {
        Intent intent = new Intent(files.size() > 1 ? Intent.ACTION_SEND_MULTIPLE : Intent.ACTION_SEND)
                .putExtra(Intent.EXTRA_TEXT, text);
        if (files.isEmpty()) return intent.setType("text/plain");
        String kind = null; // video/mp4, or video/* and */* for different ones
        ClipData clip = null;
        for (Uri file : files) {
            String its = context.getContentResolver().getType(file);
            if (its == null) its = "*/*";
            if (kind == null || kind.equals(its)) kind = its;
            else kind = kind.split("/")[0].equals(its.split("/")[0]) ? kind.split("/")[0] + "/*" : "*/*";
            if (clip == null) clip = ClipData.newRawUri("", file);
            else clip.addItem(new ClipData.Item(file));
        }
        if (files.size() > 1) intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, files);
        else intent.putExtra(Intent.EXTRA_STREAM, files.get(0));
        intent.setClipData(clip);
        return intent.setType(kind).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    /** A video app shares its title and its link as text, and a gallery shares files. */
    private void take(Intent intent) {
        boolean many = Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction());
        if (!many && !Intent.ACTION_SEND.equals(intent.getAction())) return;
        attached.clear();
        if (many) {
            ArrayList<Uri> files = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (files != null) attached.addAll(files);
        } else {
            Uri file = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (file != null) attached.add(file);
        }
        String title = intent.getStringExtra(Intent.EXTRA_SUBJECT);
        CharSequence text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        String all = text == null ? "" : text.toString();
        if (title != null && !all.contains(title)) all = title + "\n" + all;
        about.setText(all.trim());
        show();
    }

    private String prompt() {
        return FindPrompt.write(about.getText().toString(), !attached.isEmpty());
    }

    private void show() {
        boolean empty = about.getText().toString().trim().isEmpty() && attached.isEmpty();
        // Shown before the other app opens: a short message would be hidden behind it.
        findViewById(R.id.copied_note).setVisibility(attached.isEmpty() ? View.GONE : View.VISIBLE);
        ((Button) findViewById(R.id.attach)).setText(attached.isEmpty() ? getString(R.string.attach)
                : "Take away " + MainActivity.count(attached.size(), "file"));
        findViewById(R.id.copy).setEnabled(!empty);
        findViewById(R.id.send).setEnabled(!empty);
        ((Button) findViewById(R.id.copy)).setText(R.string.copy_prompt);
        TextView prompt = findViewById(R.id.prompt);
        prompt.setVisibility(empty ? View.GONE : View.VISIBLE);
        prompt.setText(empty ? "" : prompt());
    }
}
