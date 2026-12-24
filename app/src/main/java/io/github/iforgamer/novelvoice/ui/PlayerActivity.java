package io.github.iforgamer.novelvoice.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import io.github.iforgamer.novelvoice.App;
import io.github.iforgamer.novelvoice.R;
import io.github.iforgamer.novelvoice.book.Library;
import io.github.iforgamer.novelvoice.book.Line;
import io.github.iforgamer.novelvoice.player.PlayerMemory;
import io.github.iforgamer.novelvoice.player.PlayerService;

/** Plays an episode and shows its text. The paragraph that is read is marked. */
public class PlayerActivity extends Activity {
    public static final String BOOK = "book", EPISODE = "episode", START = "start", AT = "at";
    private static final float[] SPEEDS = {0.8f, 0.9f, 1f, 1.1f, 1.2f, 1.3f, 1.5f, 1.75f, 2f};
    private static final int[] SLEEP = {0, PlayerService.END_OF_EPISODE, 10, 15, 30, 45, 60, 90};
    private static final int SMALLEST = 13, LARGEST = 34; // text to read along, in sp
    private static final int LEAVE_ALONE = 8000; // after you scroll, before it follows again

    private final Handler handler = new Handler(Looper.getMainLooper());
    private PlayerService player;
    private boolean bound;
    private List<Line> lines = new ArrayList<>();
    private String shownBook = "";
    private int shownEpisode, current = -1;
    private long scrolledAt = -LEAVE_ALONE;
    private boolean seeking;
    private ListView text;
    private SeekBar bar;
    private Button play, speed, sleep;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_player);
        setTitle("");
        text = findViewById(R.id.text);
        bar = findViewById(R.id.bar);
        play = findViewById(R.id.play);
        speed = findViewById(R.id.speed);
        sleep = findViewById(R.id.sleep);
        text.setAdapter(adapter);
        text.setOnItemClickListener((parent, view, i, id) -> {
            if (player == null) return;
            player.seek((int) (lines.get(i).start * 1000));
            player.play();
            scrolledAt = -LEAVE_ALONE;
            show();
        });
        text.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView view, int state) {
                if (state == SCROLL_STATE_TOUCH_SCROLL) scrolledAt = SystemClock.elapsedRealtime();
            }
            @Override public void onScroll(AbsListView view, int first, int visible, int total) {}
        });
        play.setOnClickListener(v -> act(() -> {
            if (player.playing()) player.pause();
            else player.play();
        }));
        findViewById(R.id.back).setOnClickListener(v -> act(() -> player.skip(PlayerService.BACK_MS)));
        findViewById(R.id.forward).setOnClickListener(v -> act(() -> player.skip(PlayerService.FORWARD_MS)));
        findViewById(R.id.next_chapter).setOnClickListener(v -> chapter(1));
        findViewById(R.id.previous_chapter).setOnClickListener(v -> chapter(-1));
        findViewById(R.id.chapter_list).setOnClickListener(v -> askChapter());
        speed.setOnClickListener(v -> act(this::askSpeed));
        sleep.setOnClickListener(v -> act(this::askSleep));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean byUser) {
                if (byUser) showTime(progress);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {
                seeking = true;
            }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                seeking = false;
                scrolledAt = -LEAVE_ALONE;
                act(() -> player.seek(bar.getProgress()));
            }
        });
        // After turning the screen the episode is loaded already, so don't start it again.
        if (state != null) getIntent().removeExtra(START);
    }

    /** Your own choice of light or dark, only for this screen. */
    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        int colors = new PlayerMemory(base).colors();
        if (colors == 0) return;
        Configuration change = new Configuration();
        change.uiMode = colors == 2 ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO;
        applyOverrideConfiguration(change);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, R.string.bookmark, 0, R.string.bookmark).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        menu.add(0, R.string.places, 1, R.string.places).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        menu.add(0, R.string.search, 2, R.string.search);
        menu.add(0, R.string.reading, 3, R.string.reading);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == android.R.id.home || player == null || player.book() == null) return super.onOptionsItemSelected(item);
        String book = player.book().id;
        if (id == R.string.bookmark) {
            player.rememberPlace(true);
            Toast.makeText(this, "Bookmark saved at " + clock(player.position()), Toast.LENGTH_SHORT).show();
        } else if (id == R.string.places) {
            startActivity(new Intent(this, PlacesActivity.class).putExtra(PlacesActivity.BOOK, book));
        } else if (id == R.string.search) {
            startActivity(new Intent(this, SearchActivity.class).putExtra(SearchActivity.BOOK, book));
        } else if (id == R.string.reading) {
            askReading();
        }
        return true;
    }

    private void askReading() {
        PlayerMemory memory = new PlayerMemory(this);
        View view = getLayoutInflater().inflate(R.layout.dialog_reading, null);
        SeekBar size = view.findViewById(R.id.size);
        size.setMax(LARGEST - SMALLEST);
        size.setProgress(memory.textSize() - SMALLEST);
        size.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean byUser) {
                memory.setTextSize(SMALLEST + progress);
                adapter.notifyDataSetChanged();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        RadioGroup colors = view.findViewById(R.id.colors);
        int before = memory.colors();
        colors.check(before == 1 ? R.id.light : before == 2 ? R.id.dark : R.id.phone);
        new AlertDialog.Builder(this).setTitle(R.string.reading).setView(view)
                .setPositiveButton(android.R.string.ok, null)
                .setOnDismissListener(dialog -> {
                    int checked = colors.getCheckedRadioButtonId();
                    int now = checked == R.id.light ? 1 : checked == R.id.dark ? 2 : 0;
                    memory.setColors(now);
                    if (now != before && !isFinishing()) recreate();
                }).show();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (player != null) loadWanted();
    }

    @Override
    protected void onStart() {
        super.onStart();
        bound = bindService(new Intent(this, PlayerService.class), connection, BIND_AUTO_CREATE);
    }

    @Override
    protected void onStop() {
        handler.removeCallbacks(tick);
        if (bound) unbindService(connection);
        bound = false;
        player = null;
        super.onStop();
    }

    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder link) {
            player = ((PlayerService.Link) link).player();
            loadWanted();
            handler.removeCallbacks(tick);
            tick.run();
        }
        @Override public void onServiceDisconnected(ComponentName name) {
            player = null;
        }
    };

    private void loadWanted() {
        Intent intent = getIntent();
        String book = intent.getStringExtra(BOOK);
        int episode = intent.getIntExtra(EPISODE, 0);
        boolean start = intent.getBooleanExtra(START, false);
        // Only once: later it shows whatever plays, such as the next episode.
        intent.removeExtra(BOOK);
        intent.removeExtra(START);
        PlayerMemory memory = new PlayerMemory(this);
        int at = intent.getIntExtra(AT, -1);
        intent.removeExtra(AT);
        if (book != null) {
            if (at >= 0) keepPlace(book, memory.lastEpisodeOf(book));
            player.load(book, episode, start);
            if (at >= 0) player.seek(at * 1000);
        }
        else if (player.book() == null && memory.lastBook() != null) {
            player.load(memory.lastBook(), memory.lastEpisode(), false);
        }
        if (player.book() == null) finish(); // the novel was deleted
    }

    /** Before a jump to a bookmark or a search result, so there is a way back. */
    private void keepPlace(String id, int number) {
        Library library = ((App) getApplication()).library();
        Library.Book book = library.book(id);
        Library.Episode last = book == null ? null : book.episode(number);
        if (player.isLoaded(id, number)) player.rememberPlace(false);
        else if (last != null && last.position > 5) {
            try {
                library.addPlace(id, number, last.position, false, System.currentTimeMillis());
            } catch (IOException e) {
                Log.w("NovelVoice", "Could not save the place", e);
            }
        }
    }

    private void act(Runnable work) {
        if (player == null) return;
        work.run();
        show();
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            show();
            handler.postDelayed(this, 300);
        }
    };

    // --- show --------------------------------------------------------------------------

    private void show() {
        if (player == null || player.book() == null) return;
        Library.Book book = player.book();
        Library.Episode episode = player.episode();
        if (!shownBook.equals(book.id) || shownEpisode != episode.number) {
            shownBook = book.id;
            shownEpisode = episode.number;
            ((TextView) findViewById(R.id.title)).setText(book.title);
            ((TextView) findViewById(R.id.name)).setText(episode.number + ". " + episode.chapters());
            lines = ((App) getApplication()).library().lines(book.id, episode);
            current = -1;
            scrolledAt = -LEAVE_ALONE;
            adapter.notifyDataSetChanged();
            text.setSelection(0);
        }
        TextView problem = findViewById(R.id.problem);
        problem.setText(player.problem());
        problem.setVisibility(player.problem().isEmpty() ? View.GONE : View.VISIBLE);
        play.setText(player.playing() ? R.string.pause : R.string.play);
        speed.setText(times(player.speed()));
        String left = player.sleepLeft();
        sleep.setText(left.isEmpty() ? getString(R.string.sleep) : "Sleep: " + left);
        bar.setMax(Math.max(1, player.duration()));
        if (!seeking) {
            bar.setProgress(player.position());
            showTime(player.position());
        }
        if (player.playing()) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        TextView chapter = findViewById(R.id.chapter);
        int now = player.chapter();
        String title = now < 0 ? "" : player.chapters().get(now).text;
        if (!title.contentEquals(chapter.getText())) chapter.setText(title);
        chapter.setVisibility(title.isEmpty() ? View.GONE : View.VISIBLE);
        follow(player.position() / 1000.0);
    }

    private void follow(double second) {
        if (lines.isEmpty()) return;
        int now = Line.at(lines, second);
        boolean first = current < 0;
        boolean moved = now != current;
        if (moved) {
            current = now;
            adapter.notifyDataSetChanged();
        }
        if (SystemClock.elapsedRealtime() - scrolledAt < LEAVE_ALONE) return; // you are reading elsewhere
        boolean visible = now >= text.getFirstVisiblePosition() && now <= text.getLastVisiblePosition();
        int top = text.getHeight() / 3;
        if (first) text.post(() -> text.setSelectionFromTop(now, text.getHeight() / 3));
        else if (moved || !visible && player.playing()) text.smoothScrollToPositionFromTop(now, top, 400);
    }

    private void showTime(int position) {
        ((TextView) findViewById(R.id.time)).setText(clock(position) + " / " + clock(player == null ? 0 : player.duration()));
    }

    static String clock(int milliseconds) {
        int s = milliseconds / 1000;
        return s < 3600 ? String.format(Locale.US, "%d:%02d", s / 60, s % 60)
                : String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60);
    }

    private static String times(float speed) {
        return VoiceActivity.times(Math.round(speed * 100));
    }

    // --- ask ---------------------------------------------------------------------------

    private void chapter(int by) {
        if (player == null) return;
        scrolledAt = -LEAVE_ALONE;
        if (!player.goChapter(by)) {
            Toast.makeText(this, by > 0 ? "This is the last chapter with audio" : "This is the first chapter with audio",
                    Toast.LENGTH_SHORT).show();
        }
        show();
    }

    private void askChapter() {
        if (player == null || player.chapters().isEmpty()) return;
        List<Line> chapters = player.chapters();
        String[] names = new String[chapters.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = chapters.get(i).text + "\n" + MainActivity.time((int) chapters.get(i).start);
        }
        new AlertDialog.Builder(this).setTitle(R.string.chapters)
                .setSingleChoiceItems(names, player.chapter(), (dialog, i) -> {
                    dialog.dismiss();
                    scrolledAt = -LEAVE_ALONE;
                    act(() -> player.seek((int) Math.ceil(chapters.get(i).start * 1000)));
                }).show();
    }

    private void askSpeed() {
        String[] names = new String[SPEEDS.length];
        int now = -1;
        for (int i = 0; i < names.length; i++) {
            names[i] = times(SPEEDS[i]);
            if (Math.abs(SPEEDS[i] - player.speed()) < 0.01f) now = i;
        }
        new AlertDialog.Builder(this).setTitle(R.string.speed)
                .setSingleChoiceItems(names, now, (dialog, i) -> {
                    act(() -> player.setSpeed(SPEEDS[i]));
                    dialog.dismiss();
                }).show();
    }

    private void askSleep() {
        String[] names = new String[SLEEP.length];
        for (int i = 0; i < names.length; i++) {
            names[i] = SLEEP[i] == 0 ? "Off" : SLEEP[i] < 0 ? "At the end of this episode" : "In " + SLEEP[i] + " minutes";
        }
        new AlertDialog.Builder(this).setTitle(R.string.sleep)
                .setItems(names, (dialog, i) -> act(() -> player.sleepIn(SLEEP[i]))).show();
    }

    private final BaseAdapter adapter = new BaseAdapter() {
        private int textSize = 18;

        @Override public void notifyDataSetChanged() {
            textSize = new PlayerMemory(PlayerActivity.this).textSize();
            super.notifyDataSetChanged();
        }

        @Override public int getCount() { return lines.size(); }
        @Override public Object getItem(int i) { return lines.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int i, View row, ViewGroup parent) {
            if (row == null) row = getLayoutInflater().inflate(R.layout.row_line, parent, false);
            TextView view = (TextView) row;
            Line line = lines.get(i);
            view.setText(line.text);
            view.setTextSize(textSize);
            view.setTypeface(null, line.title ? Typeface.BOLD : Typeface.NORMAL);
            if (i == current) view.setBackgroundResource(R.color.marked);
            else view.setBackground(null);
            return row;
        }
    };
}
