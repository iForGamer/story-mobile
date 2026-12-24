package io.github.iforgamer.novelvoice.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.format.DateUtils;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.iforgamer.novelvoice.App;
import io.github.iforgamer.novelvoice.Backup;
import io.github.iforgamer.novelvoice.BackupFolder;
import io.github.iforgamer.novelvoice.BackupJob;
import io.github.iforgamer.novelvoice.R;

/** Backups: where, how often, how many, and the ones that are there. */
public class BackupActivity extends Activity {
    private static final int PICK_FOLDER = 1, PICK_FILE = 2;
    private static final int[] HOURS = {0, 6, 12, 24, 48, 72, 168};
    private static final String[] TIMES = {"Off", "Every 6 hours", "Every 12 hours", "Every day", "Every 2 days",
            "Every 3 days", "Every week"};
    private static final int[] KEEP = {1, 2, 3, 4, 5, 7, 10, 15, 20};

    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private BackupFolder folder;
    private List<BackupFolder.Item> items = new ArrayList<>();
    private Button now, often, keep, place;
    private TextView state;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setContentView(R.layout.activity_backup);
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);
        folder = new BackupFolder(this);
        ListView list = findViewById(R.id.backups);
        View head = getLayoutInflater().inflate(R.layout.header_backup, list, false);
        list.addHeaderView(head, null, false);
        now = head.findViewById(R.id.now);
        often = head.findViewById(R.id.often);
        keep = head.findViewById(R.id.keep);
        place = head.findViewById(R.id.place);
        state = head.findViewById(R.id.state);
        now.setOnClickListener(v -> make());
        often.setOnClickListener(v -> askOften());
        keep.setOnClickListener(v -> askKeep());
        place.setOnClickListener(v -> askPlace());
        head.findViewById(R.id.other).setOnClickListener(v -> start(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_FILE));
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, i, id) -> {
            int at = i - list.getHeaderViewsCount();
            if (at >= 0) restore(items.get(at).address);
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        show();
    }

    @Override
    protected void onDestroy() {
        work.shutdown();
        super.onDestroy();
    }

    private void show() {
        int hours = 0;
        for (int i = 0; i < HOURS.length; i++) if (HOURS[i] == folder.every()) hours = i;
        often.setText("Automatic: " + TIMES[hours]);
        keep.setText("Keep the last " + folder.keep());
        keep.setEnabled(folder.every() > 0);
        place.setText("Folder: " + folder.name());
        boolean failed = !folder.problem().isEmpty();
        state.setText(failed ? "The last automatic backup failed: " + folder.problem()
                : folder.last() == 0 ? "No automatic backup yet"
                : "Last automatic backup: " + DateUtils.getRelativeTimeSpanString(folder.last(),
                System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS));
        state.setTextColor(getColor(failed ? R.color.problem : R.color.soft));
        state.setVisibility(folder.every() > 0 || failed ? View.VISIBLE : View.GONE);
        work.execute(() -> {
            List<BackupFolder.Item> found = folder.list();
            runOnUiThread(() -> {
                items = found;
                adapter.notifyDataSetChanged();
            });
        });
    }

    private void make() {
        now.setEnabled(false);
        work.execute(() -> {
            String problem = "";
            try {
                Backup.make(this, ((App) getApplication()).library(), false);
            } catch (IOException e) {
                problem = e.getMessage();
            }
            String text = problem.isEmpty() ? "Backup saved in " + folder.name() + "." : problem;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                now.setEnabled(true);
                show();
                new AlertDialog.Builder(this).setMessage(text).setPositiveButton(android.R.string.ok, null).show();
            });
        });
    }

    private void askOften() {
        int current = 0;
        for (int i = 0; i < HOURS.length; i++) if (HOURS[i] == folder.every()) current = i;
        new AlertDialog.Builder(this).setTitle(R.string.how_often).setSingleChoiceItems(TIMES, current, (dialog, i) -> {
            dialog.dismiss();
            folder.setEvery(HOURS[i]);
            BackupJob.plan(this);
            work.execute(() -> { // the first one now, so you see that it works
                BackupJob.run(getApplicationContext(), System.currentTimeMillis());
                runOnUiThread(() -> {
                    if (!isDestroyed()) show();
                });
            });
            show();
        }).show();
    }

    private void askKeep() {
        String[] names = new String[KEEP.length];
        int current = -1;
        for (int i = 0; i < KEEP.length; i++) {
            names[i] = MainActivity.count(KEEP[i], "backup");
            if (KEEP[i] == folder.keep()) current = i;
        }
        new AlertDialog.Builder(this).setTitle(R.string.how_many).setSingleChoiceItems(names, current, (dialog, i) -> {
            dialog.dismiss();
            folder.setKeep(KEEP[i]);
            show();
        }).show();
    }

    private void askPlace() {
        AlertDialog.Builder question = new AlertDialog.Builder(this).setMessage(R.string.backup_folder_note)
                .setPositiveButton(R.string.choose_folder, (dialog, which) ->
                        start(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), PICK_FOLDER))
                .setNegativeButton(R.string.cancel, null);
        if (folder.isChosen()) {
            question.setNeutralButton(R.string.usual_folder, (dialog, which) -> {
                folder.useUsual();
                show();
            });
        }
        question.show();
    }

    private void start(Intent intent, int request) {
        try {
            startActivityForResult(intent, request);
        } catch (ActivityNotFoundException e) {
            tell("This phone has no app for choosing files.");
        }
    }

    private void tell(String text) {
        new AlertDialog.Builder(this).setMessage(text).setPositiveButton(android.R.string.ok, null).show();
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        if (request == PICK_FILE) {
            restore(data.getData());
            return;
        }
        try {
            folder.choose(data.getData());
            show();
        } catch (SecurityException e) {
            tell("Android doesn't allow this folder. Choose another one.");
        }
    }

    /** The main screen reads every file, and asks before it restores. */
    private void restore(Uri file) {
        startActivity(new Intent(this, MainActivity.class).setAction(Intent.ACTION_VIEW).setData(file)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        finish();
        return true;
    }

    private final BaseAdapter adapter = new BaseAdapter() {
        @Override public int getCount() { return items.size(); }
        @Override public Object getItem(int i) { return items.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int i, View row, ViewGroup parent) {
            if (row == null) row = getLayoutInflater().inflate(R.layout.row_fix, parent, false);
            ((TextView) row.findViewById(R.id.name)).setText(items.get(i).name.replace(".zip", ""));
            ((TextView) row.findViewById(R.id.state)).setText(R.string.tap_to_restore);
            return row;
        }
    };
}
