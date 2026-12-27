package io.github.iforgamer.novelvoice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.SeekBar;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

import io.github.iforgamer.novelvoice.audio.VoiceSettings;
import io.github.iforgamer.novelvoice.book.BookFile;
import io.github.iforgamer.novelvoice.book.Chapter;
import io.github.iforgamer.novelvoice.book.Library;
import io.github.iforgamer.novelvoice.book.Library.State;
import io.github.iforgamer.novelvoice.book.Place;
import io.github.iforgamer.novelvoice.player.PlayerMemory;
import io.github.iforgamer.novelvoice.player.PlayerService;
import io.github.iforgamer.novelvoice.ui.BackgroundActivity;
import io.github.iforgamer.novelvoice.ui.BackupActivity;
import io.github.iforgamer.novelvoice.ui.BookActivity;
import io.github.iforgamer.novelvoice.ui.ChapterActivity;
import io.github.iforgamer.novelvoice.ui.ChooseActivity;
import io.github.iforgamer.novelvoice.ui.FindActivity;
import io.github.iforgamer.novelvoice.ui.FixesActivity;
import io.github.iforgamer.novelvoice.ui.MainActivity;
import io.github.iforgamer.novelvoice.ui.PlacesActivity;
import io.github.iforgamer.novelvoice.ui.PlayerActivity;
import io.github.iforgamer.novelvoice.ui.PreviewActivity;
import io.github.iforgamer.novelvoice.ui.SearchActivity;
import io.github.iforgamer.novelvoice.ui.VoiceActivity;

/** The whole app on real Android: screens, background work and finished files. */
public class AppTest {
    private static final int SLOW = 240; // seconds. Emulators can be very slow

    private final TestRunner phone = TestRunner.self;
    private final App app = (App) phone.getTargetContext().getApplicationContext();
    private final Library library = app.library();
    private final VoiceSettings voice = new VoiceSettings(app);

    @Before public void empty() {
        for (Library.Book book : library.books()) library.delete(book.id);
        voice.setEngine(phone.getContext().getPackageName()); // the tone voice of the tests
        voice.setSpeed(100);
        voice.setPitch(100);
        voice.setDialogue("");
        new PlayerMemory(app).setDeletesHeard(false);
        new PlayerMemory(app).setColors(0);
        new PlayerMemory(app).setTextSize(18);
        Background.setAsked(app); // the question has its own test
    }

    @After public void stop() throws Exception {
        library.stopAll();
    }

    private static void waitFor(String what, Callable<Boolean> ready) throws Exception {
        long end = SystemClock.elapsedRealtime() + SLOW * 1000L;
        while (!ready.call()) {
            assertTrue("Waited too long: " + what, SystemClock.elapsedRealtime() < end);
            SystemClock.sleep(200);
        }
    }

    private Activity open(Class<?> screen, String book) {
        return phone.startActivitySync(new Intent(app, screen).putExtra(BookActivity.ID, book)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
    }

    private void click(Activity screen, int id) {
        phone.runOnMainSync(() -> screen.findViewById(id).performClick());
    }

    private String text(Activity screen, int id) {
        String[] text = new String[1];
        phone.runOnMainSync(() -> text[0] = ((TextView) screen.findViewById(id)).getText().toString());
        return text[0];
    }

    /** Saves the screen to look at: adb pull /sdcard/Android/data/.../files */
    private void picture(String name) throws Exception {
        phone.waitForIdleSync();
        SystemClock.sleep(2500);
        Bitmap bitmap = phone.getUiAutomation().takeScreenshot();
        if (bitmap == null) return;
        try (FileOutputStream out = new FileOutputStream(new File(app.getExternalFilesDir(null), name + ".png"))) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    private static List<Chapter> chapters(int count, int size, String text) {
        List<Chapter> chapters = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            StringBuilder paragraph = new StringBuilder(text);
            while (paragraph.length() < size) paragraph.append(" Sentence ").append(paragraph.length()).append('.');
            chapters.add(new Chapter("Chapter " + i, new ArrayList<>(List.of(paragraph.toString()))));
        }
        return chapters;
    }

    private Library.Episode episode(String id, int number) {
        return library.book(id).episode(number);
    }

    /** Reads the finished file like a player does, and returns its length in seconds. */
    private double check(String address) throws Exception {
        MediaExtractor media = new MediaExtractor();
        try {
            media.setDataSource(app, Uri.parse(address), null);
            assertEquals(1, media.getTrackCount());
            MediaFormat format = media.getTrackFormat(0);
            assertEquals("audio/mp4a-latm", format.getString(MediaFormat.KEY_MIME));
            assertEquals(ToneVoice.RATE, format.getInteger(MediaFormat.KEY_SAMPLE_RATE));
            media.selectTrack(0);
            long last = 0;
            while (media.getSampleTime() >= 0) {
                last = media.getSampleTime();
                if (!media.advance()) break;
            }
            return last / 1e6;
        } finally {
            media.release();
        }
    }

    @Test public void makesAudioFromTheScreenToTheMusicFolder() throws Exception {
        String id = library.add("A Test: Novel?", chapters(3, 16000, "Hello.")).id; // 2 episodes
        Activity screen = open(BookActivity.class, id);
        assertEquals("Make audio", text(screen, R.id.make));
        click(screen, R.id.next);
        assertEquals("Make 2 episodes", text(screen, R.id.make));
        voice.setSpeed(200);
        click(screen, R.id.make);
        waitFor("recording", () -> episode(id, 1).state == State.WORKING && episode(id, 1).percent > 20);
        picture("working");
        waitFor("episode 2", () -> episode(id, 2).state != State.WAITING && episode(id, 2).state != State.WORKING);
        assertEquals(episode(id, 1).error, State.DONE, episode(id, 1).state);
        assertEquals(episode(id, 2).error, State.DONE, episode(id, 2).state);

        double length = check(episode(id, 1).audio);
        assertEquals(episode(id, 1).seconds, length, 2);
        double expected = 0; // twice as fast, and the silence of each piece replaced by a short gap
        for (Chapter c : library.text(id, 1)) for (String p : c.paragraphs) expected += p.length() / 16.0 / 2;
        assertTrue(length + " s for " + expected, length > expected && length < expected * 1.05 + 5);
        try (Cursor cursor = app.getContentResolver().query(Uri.parse(episode(id, 1).audio), new String[]{
                MediaStore.Audio.Media.RELATIVE_PATH, MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.IS_MUSIC}, null, null, null)) {
            assertTrue(cursor.moveToFirst());
            assertEquals("Music/Novel Voice/A Test Novel/", cursor.getString(0));
            assertEquals("001 - Chapters 1-2.m4a", cursor.getString(1));
            assertEquals(1, cursor.getInt(2));
        }
        String old = episode(id, 2).audio;
        library.queue(id, List.of(2)); // again: the new file replaces the old one
        MakerService.start(app);
        waitFor("again", () -> episode(id, 2).state == State.DONE && !episode(id, 2).audio.equals(old));
        SystemClock.sleep(1000);
        try (Cursor cursor = app.getContentResolver().query(Uri.parse(old), null, null, null, null)) {
            assertEquals(0, cursor.getCount());
        }
    }

    @Test public void stopsAndContinues() throws Exception {
        String id = library.add("Stop", chapters(1, 25000, "Hello.")).id;
        library.queue(id, List.of(1));
        MakerService.start(app);
        waitFor("recording", () -> episode(id, 1).percent > 20);
        MakerService.stop(app);
        waitFor("stop", () -> episode(id, 1).state == State.NEW);
        SystemClock.sleep(3000);
        assertEquals(State.NEW, episode(id, 1).state);
        int kept = new File(app.getCacheDir(), "pieces").listFiles().length;
        assertTrue("kept " + kept, kept > 5);
        library.queue(id, List.of(1));
        MakerService.start(app);
        waitFor("the end", () -> episode(id, 1).state == State.DONE);
        check(episode(id, 1).audio);
    }

    @Test public void showsWhyItFailed() throws Exception {
        String id = library.add("Broken", chapters(1, 200, "BROKEN.")).id;
        library.queue(id, List.of(1));
        MakerService.start(app);
        waitFor("the failure", () -> episode(id, 1).state == State.FAILED); // after its attempts
        assertEquals("The voice app returned nothing. Is it online?", episode(id, 1).error);
        Activity screen = open(BookActivity.class, id);
        click(screen, R.id.next); // a failed one can be chosen again
        assertEquals("Make 1 episode", text(screen, R.id.make));
        picture("failed");
    }

    @Test public void voiceScreen() throws Exception {
        Activity screen = open(VoiceActivity.class, null);
        waitFor("the voice app", () -> screen.findViewById(R.id.test).isEnabled());
        android.widget.Spinner voices = screen.findViewById(R.id.voice);
        waitFor("the voices", () -> voices.getCount() == 3); // its own choice, high and low
        phone.runOnMainSync(() -> {
            voices.setSelection(2);
            ((SeekBar) screen.findViewById(R.id.speed)).setProgress(8);
        });
        waitFor("the choice", () -> voice.voice().equals("tone-low"));
        click(screen, R.id.next_voice); // after the last one comes the first real voice
        waitFor("the next voice", () -> voice.voice().equals("tone-high"));
        click(screen, R.id.next_voice);
        waitFor("the voice after it", () -> voice.voice().equals("tone-low"));
        assertEquals(90, voice.speed());
        assertEquals("Speed: 0.9×", text(screen, R.id.speed_label));
        click(screen, R.id.test);
        picture("voice");
        assertEquals(View.GONE, screen.findViewById(R.id.problem).getVisibility());
    }

    private void tap(Activity screen, int list, int row) {
        phone.runOnMainSync(() -> {
            ListView view = screen.findViewById(list);
            view.performItemClick(view.getAdapter().getView(row, null, view), row, row);
        });
    }

    @Test public void previewLeavesTextOut() throws Exception {
        List<Chapter> chapters = chapters(3, 3000, "Hello.");
        chapters.add(0, new Chapter("Contents", new ArrayList<>(List.of("One, two and three", "The end"))));
        String id = library.add("Preview", chapters).id;
        Activity book = open(BookActivity.class, id);
        click(book, R.id.preview);
        Activity preview = phone.startActivitySync(new Intent(app, PreviewActivity.class).putExtra("book", id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        ListView list = preview.findViewById(R.id.chapters);
        waitFor("the chapters", () -> list.getCount() == 4);
        picture("preview");
        phone.runOnMainSync(() -> list.getChildAt(0).findViewById(R.id.check).performClick());
        assertEquals(3, library.spoken(id, 1).size());

        Activity chapter = phone.startActivitySync(new Intent(app, ChapterActivity.class).putExtra("book", id)
                .putExtra("episode", 1).putExtra("index", 1).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        tap(chapter, R.id.text, 0);
        picture("chapter");
        assertEquals("", library.spoken(id, 1).get(0).title);
        click(chapter, R.id.next);
        click(chapter, R.id.skip);
        assertEquals(2, library.spoken(id, 1).size());
        assertEquals("Put chapter back", text(chapter, R.id.skip));
    }

    @Test public void playsAndRemembers() throws Exception {
        String id = library.add("Player", chapters(3, 600, "Hello.")).id;
        library.queue(id, List.of(1));
        MakerService.start(app);
        waitFor("the audio", () -> episode(id, 1).state == State.DONE);
        Activity player = phone.startActivitySync(new Intent(app, PlayerActivity.class)
                .putExtra(PlayerActivity.BOOK, id).putExtra(PlayerActivity.EPISODE, 1)
                .putExtra(PlayerActivity.START, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitFor("playing", () -> text(player, R.id.play).equals("Pause") && !text(player, R.id.time).startsWith("0:00"));
        assertEquals(6, ((ListView) player.findViewById(R.id.text)).getCount()); // 3 titles and 3 paragraphs
        int third = (int) library.lines(id, episode(id, 1)).get(4).start;
        tap(player, R.id.text, 4);
        waitFor("the jump", () -> ((SeekBar) player.findViewById(R.id.bar)).getProgress() >= third * 1000);
        picture("player");
        click(player, R.id.play);
        waitFor("pause", () -> text(player, R.id.play).equals("Play"));
        waitFor("the saved place", () -> episode(id, 1).position >= third);
        phone.runOnMainSync(player::finish);
        Activity main = open(MainActivity.class, null);
        assertEquals(View.VISIBLE, main.findViewById(R.id.resume).getVisibility());
        assertTrue(text(main, R.id.resume), text(main, R.id.resume).contains(" left\nPlayer"));
        Activity book = open(BookActivity.class, id);
        String row = ((TextView) ((ListView) book.findViewById(R.id.episodes)).getChildAt(0)
                .findViewById(R.id.state)).getText().toString();
        assertTrue(row, row.startsWith("You stopped here, at 1:"));
        long now = System.currentTimeMillis();
        assertEquals(0, PlayerMemory.goBack(now - 60_000, now));
        assertEquals(20_000, PlayerMemory.goBack(now - 3 * 3_600_000, now));
        picture("continue");
    }

    @Test public void bookmarksSearchAndReading() throws Exception {
        List<Chapter> story = chapters(3, 1500, "Hello.");
        story.get(2).paragraphs.add("The blue umbrella was gone.");
        String id = library.add("Reading", story).id;
        library.queue(id, List.of(1));
        MakerService.start(app);
        waitFor("the audio", () -> episode(id, 1).state == State.DONE);

        Activity search = phone.startActivitySync(new Intent(app, SearchActivity.class).putExtra("book", id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        phone.runOnMainSync(() -> ((TextView) search.findViewById(R.id.query)).setText("BLUE umbrella"));
        click(search, R.id.search);
        ListView hits = search.findViewById(R.id.hits);
        waitFor("the result", () -> hits.getCount() == 1);
        picture("search");
        int second = library.search(id, episode(id, 1), "blue umbrella").get(0).second;
        assertTrue(second > 200);

        library.listened(id, 1, 90, false);
        new PlayerMemory(app).setTextSize(26);
        new PlayerMemory(app).setColors(2);
        Activity player = phone.startActivitySync(new Intent(app, PlayerActivity.class)
                .putExtra(PlayerActivity.BOOK, id).putExtra(PlayerActivity.EPISODE, 1)
                .putExtra(PlayerActivity.START, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        SeekBar bar = player.findViewById(R.id.bar);
        waitFor("playing", () -> text(player, R.id.play).equals("Pause") && bar.getProgress() > 80_000);
        assertEquals(0xFFE4EAF0, player.getColor(R.color.ink)); // dark
        phone.runOnMainSync(() -> player.getWindow().getCallback().onMenuItemSelected(0, item(player, R.string.bookmark)));
        // What a tap on the search result does, while the player is open.
        phone.runOnMainSync(() -> player.startActivity(new Intent(player, PlayerActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra(PlayerActivity.BOOK, id)
                .putExtra(PlayerActivity.EPISODE, 1).putExtra(PlayerActivity.AT, second).putExtra(PlayerActivity.START, true)));
        waitFor("the jump", () -> episode(id, 1).position >= second);
        picture("reading");
        List<Place> places = library.places(id);
        assertEquals(2, places.size()); // the bookmark, and the way back
        for (Place place : places) assertTrue("" + place.second, place.second >= 60 && place.second < 200);

        Activity list = phone.startActivitySync(new Intent(app, PlacesActivity.class).putExtra("book", id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        ListView rows = list.findViewById(R.id.places);
        waitFor("the places", () -> rows.getChildCount() >= 2);
        picture("places");
        phone.runOnMainSync(() -> rows.getChildAt(0).findViewById(R.id.remove).performClick());
        for (Place place : library.places(id)) assertFalse(place.bookmark);
        PlayerService.close(app);
    }

    private static MenuItem item(Activity screen, int id) {
        PopupMenu menu = new PopupMenu(screen, screen.findViewById(android.R.id.content));
        return menu.getMenu().add(0, id, 0, id);
    }

    @Test public void aBackupComesBack() throws Exception {
        String id = library.add("Saved", chapters(2, 1500, "Hello.")).id;
        voice.setSpeed(130);
        library.queue(id, List.of(1));
        MakerService.start(app);
        waitFor("the audio", () -> episode(id, 1).state == State.DONE);
        library.listened(id, 1, 33, false);
        String audio = episode(id, 1).audio;
        File file = new File(app.getCacheDir(), "backup.zip");
        new BackupFolder(app).setEvery(0);
        String name = Backup.make(app, library, false);
        BackupFolder.Item item = null;
        for (BackupFolder.Item i : new BackupFolder(app).list()) if (i.name.equals(name)) item = i;
        assertNotNull(item);
        try (java.io.InputStream in = app.getContentResolver().openInputStream(item.address);
             FileOutputStream out = new FileOutputStream(file)) {
            BookFile.copy(in, out);
        }
        assertTrue(Backup.is(file));
        library.delete(id);
        voice.setSpeed(100);
        assertEquals(1, Backup.restore(app, library, file));
        assertEquals(audio, episode(id, 1).audio); // it is still here
        assertEquals(33, episode(id, 1).position);
        assertEquals(130, new VoiceSettings(app).speed());
        file.delete();
        open(MainActivity.class, null);
        picture("restored");
    }

    @Test public void backsUpByItself() throws Exception {
        BackupFolder folder = new BackupFolder(app);
        for (BackupFolder.Item i : folder.list()) app.getContentResolver().delete(i.address, null, null);
        folder.setEvery(12);
        folder.setKeep(2);
        BackupJob.plan(app);
        android.app.job.JobInfo job = app.getSystemService(android.app.job.JobScheduler.class).getPendingJob(1);
        assertEquals(12 * 3_600_000L, job.getIntervalMillis());
        long now = System.currentTimeMillis() + 1_000_000_000L; // long after any backup of another test
        BackupJob.run(app, now);
        assertEquals(0, folder.list().size()); // nothing to save
        library.add("Kept", chapters(1, 1500, "Hello."));
        String mine = Backup.make(app, library, false);
        for (int i = 0; i < 4; i++) {
            SystemClock.sleep(1100); // the names have seconds
            BackupJob.run(app, now + i * 12 * 3_600_000L);
            BackupJob.run(app, now + i * 12 * 3_600_000L + 60_000); // too early, so nothing
        }
        assertEquals("", folder.problem());
        List<String> names = new ArrayList<>();
        for (BackupFolder.Item i : folder.list()) names.add(i.name);
        assertEquals(names.toString(), 3, names.size()); // two automatic ones, and mine
        assertEquals(mine, names.get(2));
        open(BackupActivity.class, null);
        picture("backup");
        folder.setEvery(0);
        BackupJob.plan(app);
        assertNull(app.getSystemService(android.app.job.JobScheduler.class).getPendingJob(1));
    }

    @Test public void skipsChapters() throws Exception {
        List<Chapter> story = chapters(3, 600, "Hello.");
        story.addAll(chapters(1, 63000, "Hello.")); // too long for the same episode
        voice.setSpeed(200);
        String id = library.add("Skip", story).id;
        library.queue(id, List.of(1, 2));
        MakerService.start(app);
        waitFor("the audio", () -> library.waiting() == 0);
        assertEquals(episode(id, 2).error, State.DONE, episode(id, 2).state);
        List<io.github.iforgamer.novelvoice.book.Line> chapters =
                io.github.iforgamer.novelvoice.book.Line.chapters(library.lines(id, episode(id, 1)));
        assertEquals(3, chapters.size());
        Activity player = phone.startActivitySync(new Intent(app, PlayerActivity.class)
                .putExtra(PlayerActivity.BOOK, id).putExtra(PlayerActivity.EPISODE, 1)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitFor("chapter 1", () -> text(player, R.id.chapter).equals("Chapter 1."));
        SystemClock.sleep(1500);
        click(player, R.id.next_chapter);
        waitFor("chapter 2", () -> text(player, R.id.chapter).equals("Chapter 2."));
        click(player, R.id.next_chapter);
        waitFor("chapter 3", () -> text(player, R.id.chapter).equals("Chapter 3."));
        picture("chapters");
        click(player, R.id.previous_chapter);
        waitFor("chapter 2 again", () -> text(player, R.id.chapter).equals("Chapter 2."));
        click(player, R.id.next_chapter);
        SystemClock.sleep(500);
        click(player, R.id.next_chapter); // over the end of the episode
        waitFor("episode 2", () -> text(player, R.id.name).startsWith("2."));
        SystemClock.sleep(1500);
        click(player, R.id.previous_chapter);
        waitFor("the last chapter of episode 1", () -> text(player, R.id.name).startsWith("1.")
                && text(player, R.id.chapter).equals("Chapter 3."));
        PlayerService.close(app);
    }

    @Test public void aSharedVideoGoesWithTheQuestion() throws Exception {
        android.content.ContentValues values = new android.content.ContentValues();
        values.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "story.mp4");
        values.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "video/mp4");
        Uri video = app.getContentResolver().insert(
                android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
        try {
            Intent share = new Intent(Intent.ACTION_SEND).setType("video/mp4").setPackage(app.getPackageName());
            assertEquals(FindActivity.class.getName(), app.getPackageManager().resolveActivity(share, 0).activityInfo.name);
            Activity screen = phone.startActivitySync(share.setClass(app, FindActivity.class)
                    .putExtra(Intent.EXTRA_STREAM, video).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            assertTrue(screen.findViewById(R.id.send).isEnabled());
            assertTrue(text(screen, R.id.prompt).contains("Start with the attached file"));
            assertEquals("Take away 1 file", text(screen, R.id.attach));
            assertEquals(View.VISIBLE, screen.findViewById(R.id.copied_note).getVisibility());
            picture("find");
            click(screen, R.id.attach);
            assertFalse(screen.findViewById(R.id.send).isEnabled());

            Intent one = FindActivity.question(app, "Which novel?", new ArrayList<>(List.of(video)));
            assertEquals("video/mp4", one.getType());
            assertEquals(video, one.getParcelableExtra(Intent.EXTRA_STREAM));
            assertEquals("Which novel?", one.getStringExtra(Intent.EXTRA_TEXT));
            assertEquals(video, one.getClipData().getItemAt(0).getUri());
            assertTrue((one.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
            Intent two = FindActivity.question(app, "Which novel?", new ArrayList<>(List.of(video, video)));
            assertEquals(Intent.ACTION_SEND_MULTIPLE, two.getAction());
            assertEquals("text/plain", FindActivity.question(app, "x", new ArrayList<>()).getType());
        } finally {
            app.getContentResolver().delete(video, null, null);
        }
    }

    @Test public void choosesFromAZipWithSeveralEpubs() throws Exception {
        List<BookFile.Found> books = List.of(new BookFile.Found("epub:1", "Fox, Volume 1", 5),
                new BookFile.Found("epub:2", "Fox, Volume 2", 7));
        for (int button : new int[]{R.id.join, R.id.each, 0}) {
            Activity screen = phone.startActivitySync(ChooseActivity.with(app, books)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            ListView list = screen.findViewById(R.id.choices);
            assertEquals(3, list.getCount());
            if (button == R.id.join) picture("choose");
            if (button == 0) tap(screen, R.id.choices, 2);
            else click(screen, button);
            java.lang.reflect.Field data = Activity.class.getDeclaredField("mResultData");
            data.setAccessible(true);
            String[] titles = ((Intent) data.get(screen)).getStringArrayExtra(ChooseActivity.TITLES);
            assertEquals(button == R.id.join ? List.of("Fox") : button == 0 ? List.of("Fox, Volume 2")
                    : List.of("Fox, Volume 1", "Fox, Volume 2"), List.of(titles));
        }
    }

    @Test public void deletesAndCancels() throws Exception {
        String id = library.add("Delete", chapters(3, 32000, "Hello.")).id;
        voice.setSpeed(200);
        library.queue(id, List.of(1, 2, 3));
        MakerService.start(app);
        waitFor("the second", () -> episode(id, 2).percent > 5);
        File pieces = new File(app.getCacheDir(), "pieces");
        assertTrue(pieces.list().length > 0);
        MakerService.cancel(library, id, 2);
        MakerService.cancel(library, id, 3);
        waitFor("the end", () -> library.waiting() == 0 && pieces.list().length == 0);
        assertEquals(State.NEW, episode(id, 2).state);
        assertEquals(State.DONE, episode(id, 1).state);
        assertTrue(episode(id, 1).loud);

        String address = episode(id, 1).audio;
        library.queue(id, List.of(1)); // an old, quiet episode
        library.update(id, 1, e -> { e.loud = false; e.state = State.DONE; });
        Activity player = phone.startActivitySync(new Intent(app, PlayerActivity.class)
                .putExtra(PlayerActivity.BOOK, id).putExtra(PlayerActivity.EPISODE, 1)
                .putExtra(PlayerActivity.START, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitFor("playing", () -> text(player, R.id.play).equals("Pause") && !text(player, R.id.time).startsWith("0:00"));
        phone.runOnMainSync(player::finish);

        Activity book = open(BookActivity.class, id);
        assertEquals(View.GONE, book.findViewById(R.id.delete_chosen).getVisibility());
        ListView list = book.findViewById(R.id.episodes);
        phone.runOnMainSync(() -> list.getChildAt(0).findViewById(R.id.check).performClick());
        assertEquals(View.VISIBLE, book.findViewById(R.id.delete_chosen).getVisibility());
        picture("delete");
        java.lang.reflect.Method delete = BookActivity.class.getDeclaredMethod("deleteAudio", List.class);
        delete.setAccessible(true); // what the question's button does
        phone.runOnMainSync(() -> {
            try {
                delete.invoke(book, List.of(1));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        SystemClock.sleep(1500);
        assertEquals(State.NEW, episode(id, 1).state);
        try (Cursor cursor = app.getContentResolver().query(Uri.parse(address), null, null, null, null)) {
            assertEquals(0, cursor.getCount());
        }
        Activity main = open(MainActivity.class, null);
        assertEquals(View.GONE, main.findViewById(R.id.resume).getVisibility());
    }

    /** Leaves two long episodes in the queue. */
    static void leaveWork() {
        App app = (App) TestRunner.self.getTargetContext().getApplicationContext();
        Library library = app.library();
        try {
            for (Library.Book book : library.books()) library.delete(book.id);
            new VoiceSettings(app).setEngine(TestRunner.self.getContext().getPackageName());
            library.queue(library.add("Ended", chapters(2, 60000, "Hello.")).id, List.of(1, 2));
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private void shell(String command) throws Exception {
        try (java.io.InputStream out = new android.os.ParcelFileDescriptor.AutoCloseInputStream(
                phone.getUiAutomation().executeShellCommand(command))) {
            while (out.read() >= 0) { /* wait for the end */ }
        }
    }

    /** Only with "sleep", because the phone can stay locked after it. */
    @Test public void worksWhileThePhoneSleeps() throws Exception {
        org.junit.Assume.assumeTrue(TestRunner.self.sleep);
        String app = this.app.getPackageName();
        shell("dumpsys deviceidle whitelist -" + app);
        Activity screen = open(BackgroundActivity.class, null);
        assertEquals(View.VISIBLE, screen.findViewById(R.id.allow).getVisibility());
        picture("background");
        shell("dumpsys deviceidle whitelist +" + app);
        phone.callActivityOnResume(screen);
        assertTrue(Background.allowed(this.app));
        phone.runOnMainSync(() -> screen.onWindowFocusChanged(true));
        assertEquals("Allowed", text(screen, R.id.app_state));

        String id = library.add("Sleep", chapters(1, 25000, "Hello.")).id;
        library.queue(id, List.of(1));
        MakerService.start(this.app);
        waitFor("recording", () -> episode(id, 1).percent > 5);
        try {
            shell("input keyevent KEYCODE_SLEEP");
            shell("dumpsys battery unplug");
            shell("dumpsys deviceidle force-idle");
            waitFor("the end", () -> episode(id, 1).state == State.DONE);
        } finally {
            shell("dumpsys deviceidle unforce");
            shell("dumpsys battery reset");
            shell("input keyevent KEYCODE_WAKEUP");
        }
        check(episode(id, 1).audio);
    }

    @Test public void wordFixesScreen() throws Exception {
        String id = library.add("Fixes", chapters(2, 300, "Xu Yicheng waited.")).id;
        Activity screen = phone.startActivitySync(new Intent(app, FixesActivity.class).putExtra("book", id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        phone.runOnMainSync(() -> {
            ((TextView) screen.findViewById(R.id.written)).setText("Xu Yicheng");
            ((TextView) screen.findViewById(R.id.said)).setText(" Shoo  Ee-chung ");
        });
        SystemClock.sleep(2000); // the voice app starts
        click(screen, R.id.listen);
        click(screen, R.id.add);
        assertEquals("Shoo Ee-chung waited.", library.fixes(id).say("Xu Yicheng waited."));
        assertEquals(1, ((ListView) screen.findViewById(R.id.fixes)).getCount());
        picture("fixes");
    }

    @Test public void twoVoicesAndDeletingWhatWasHeard() throws Exception {
        List<Chapter> talk = new ArrayList<>();
        for (int i = 1; i <= 5; i++) { // two episodes: one long, then a short one
            talk.add(new Chapter("Chapter " + i, new ArrayList<>(List.of("“Is it number " + i + "?” she asked.", "He nodded."))));
        }
        talk.add(1, chapters(1, 40000, "Hello.").get(0));
        String id = library.add("Two voices", talk).id;
        assertEquals(2, library.book(id).episodes.size());
        voice.setVoice("tone-high");
        voice.setDialogue("tone-low");
        voice.setSpeed(200);
        library.queue(id, List.of(1, 2));
        MakerService.start(app);
        waitFor("both", () -> library.waiting() == 0);
        assertEquals(episode(id, 1).error, State.DONE, episode(id, 1).state);
        assertEquals(episode(id, 2).error, State.DONE, episode(id, 2).state);
        check(episode(id, 2).audio);

        String address = episode(id, 1).audio;
        new PlayerMemory(app).setDeletesHeard(true);
        library.listened(id, 1, episode(id, 1).seconds - 4, false);
        phone.startActivitySync(new Intent(app, PlayerActivity.class)
                .putExtra(PlayerActivity.BOOK, id).putExtra(PlayerActivity.EPISODE, 1)
                .putExtra(PlayerActivity.START, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitFor("the next episode", () -> episode(id, 1).heard && episode(id, 1).audio.isEmpty());
        SystemClock.sleep(1000);
        try (Cursor cursor = app.getContentResolver().query(Uri.parse(address), null, null, null, null)) {
            assertEquals(0, cursor.getCount());
        }
        waitFor("episode 2 to end", () -> episode(id, 2).heard);
        assertFalse(episode(id, 2).audio.isEmpty()); // the last one stays
        Activity book = open(BookActivity.class, id);
        picture("heard");
        click(book, R.id.all);
        assertEquals("Make audio", text(book, R.id.make)); // nothing new
    }

    @Test public void theListOfNovels() throws Exception {
        Activity empty = open(MainActivity.class, null);
        assertEquals(View.VISIBLE, empty.findViewById(R.id.empty).getVisibility());
        picture("empty");
        library.add("After a Breakup, I Found Out That My Best Friend is a Cool School Girl", chapters(30, 8000, "Hi."));
        String id = library.add("An Iceberg CEO? Clearly a Cunning Little Devil!", chapters(40, 8000, "Hi.")).id;
        library.queue(id, List.of(1, 2, 3, 4));
        library.update(id, 1, e -> { e.state = State.DONE; e.seconds = 1790; e.audio = "content://media/1"; });
        library.update(id, 2, e -> { e.state = State.DONE; e.seconds = 1874; e.audio = "content://media/2"; });
        library.update(id, 3, e -> { e.state = State.WORKING; e.percent = 42; });
        Activity main = open(MainActivity.class, null);
        assertEquals(2, ((ListView) main.findViewById(R.id.books)).getCount());
        picture("main");
        Activity book = open(BookActivity.class, id);
        click(book, R.id.next);
        assertTrue(((Button) book.findViewById(R.id.make)).isEnabled());
        assertEquals(View.VISIBLE, book.findViewById(R.id.stop).getVisibility());
        picture("book");
        library.stopAll();
        assertFalse(library.wanted(id, 3));
    }
}
