package io.github.iforgamer.novelvoice;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.IBinder;
import android.os.PowerManager;
import android.provider.MediaStore;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;

import io.github.iforgamer.novelvoice.audio.EpisodeMaker;
import io.github.iforgamer.novelvoice.audio.Speaker;
import io.github.iforgamer.novelvoice.audio.VoiceSettings;
import io.github.iforgamer.novelvoice.book.BookFile;
import io.github.iforgamer.novelvoice.book.Library;
import io.github.iforgamer.novelvoice.ui.MainActivity;

/**
 * Makes the waiting episodes one by one, also when the screen is off.
 *
 * Android only allows long work in the background with a notification.
 */
public class MakerService extends Service {
    private static final String TAG = "NovelVoice";
    private static final String STOP = "stop";
    private static final int WORK_ID = 1;
    private static final int DONE_ID = 2;
    private static final int GIVE_UP_AFTER = 2; // failed episodes in a row

    private Library library;
    private Thread worker;
    private int newest; // the latest start, so a new one isn't lost while it ends

    public static void start(Context context) {
        context.startForegroundService(new Intent(context, MakerService.class));
    }

    public static void stop(Context context) {
        context.startService(new Intent(context, MakerService.class).setAction(STOP));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        library = ((App) getApplication()).library();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        synchronized (this) {
            newest = startId;
            if (intent != null && STOP.equals(intent.getAction())) {
                try {
                    library.stopAll();
                } catch (IOException e) {
                    Log.w(TAG, "Could not stop", e);
                }
                if (worker == null) stopSelf(startId);
                return START_NOT_STICKY;
            }
            try {
                startForeground(WORK_ID, notification("Starting", 0));
            } catch (IllegalStateException e) {
                // Newer Androids refuse this after a restart in the background. The queue
                // is saved, and it continues when the app is opened.
                Log.w(TAG, "Android didn't allow the restart", e);
                stopSelf();
                return START_NOT_STICKY;
            }
            if (worker == null) {
                worker = new Thread(this::work, "maker");
                worker.start();
            }
        }
        return START_STICKY; // Android starts it again if it had to end it
    }

    private void work() {
        PowerManager.WakeLock awake = getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NovelVoice:maker");
        awake.setReferenceCounted(false); // so releasing it after its time limit is no error
        int made = 0, failed = 0;
        String problem = "";
        while (true) {
            Library.Job job = failed >= GIVE_UP_AFTER ? null : library.next();
            if (job == null) {
                synchronized (this) {
                    if (failed < GIVE_UP_AFTER && library.next() != null) continue;
                    worker = null;
                    stopForeground(STOP_FOREGROUND_REMOVE);
                    if (failed >= GIVE_UP_AFTER) stopTheRest(problem);
                    if (made > 0 || failed > 0) tellResult(made, problem);
                    stopSelf(newest);
                    return;
                }
            }
            awake.acquire(3 * 60 * 60 * 1000L); // for one episode, never forever
            try {
                make(job);
                made++;
                failed = 0;
                problem = "";
            } catch (InterruptedException e) {
                Log.i(TAG, "Stopped");
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "Episode failed", e);
                failed++;
                problem = e.getMessage() == null ? "Something went wrong" : e.getMessage();
                fail(job, problem);
            } finally {
                awake.release();
            }
        }
    }

    private void make(Library.Job job) throws IOException, InterruptedException {
        String id = job.book.id;
        int number = job.episode.number;
        String name = job.book.title + ", episode " + number;
        int[] shown = {-1};
        EpisodeMaker.Progress progress = percent -> {
            if (percent == shown[0]) {
                if (!library.wanted(id, number)) throw new InterruptedException();
                return;
            }
            shown[0] = percent;
            change(id, number, e -> {
                e.state = Library.State.WORKING;
                e.percent = percent;
            });
            getSystemService(NotificationManager.class).notify(WORK_ID, notification(name, percent));
        };
        progress.at(0);
        VoiceSettings settings = new VoiceSettings(this);
        File output = File.createTempFile("episode", ".m4a", getCacheDir());
        try (Speaker speaker = new Speaker(this, settings)) {
            int seconds = new EpisodeMaker(speaker::save, settings.key(), settings.speed(),
                    new File(getCacheDir(), "pieces")).make(library.text(id, number), output, progress);
            Uri audio = publish(job, output);
            String old = job.episode.audio;
            try {
                change(id, number, e -> {
                    e.state = Library.State.DONE;
                    e.percent = 100;
                    e.seconds = seconds;
                    e.audio = audio.toString();
                });
            } catch (InterruptedException e) { // stopped or deleted in the last moment
                remove(audio);
                throw e;
            }
            if (!old.isEmpty()) remove(Uri.parse(old));
        } finally {
            output.delete();
        }
    }

    private void change(String id, int number, Library.Change change) throws InterruptedException {
        try {
            if (!library.update(id, number, change)) throw new InterruptedException();
        } catch (IOException e) {
            Log.w(TAG, "Could not save the progress", e);
        }
    }

    private void fail(Library.Job job, String problem) {
        try {
            library.update(job.book.id, job.episode.number, e -> {
                e.state = Library.State.FAILED;
                e.error = problem;
            });
        } catch (IOException e) {
            Log.w(TAG, "Could not save the problem", e);
        }
    }

    /** After repeated failures the others would fail too, for example without internet. */
    private void stopTheRest(String problem) {
        for (Library.Job job; (job = library.next()) != null; ) {
            String id = job.book.id;
            int number = job.episode.number;
            fail(job, problem);
            if (library.wanted(id, number)) return; // it can't be saved: don't loop forever
        }
    }

    // --- the finished file ---------------------------------------------------------

    /** Copies the file to Music, where every player finds it. */
    private Uri publish(Library.Job job, File file) throws IOException {
        String title = fileName(job.book.title);
        ContentValues values = new ContentValues();
        values.put(MediaStore.Audio.Media.DISPLAY_NAME, String.format(Locale.ROOT, "%03d - %s.m4a",
                job.episode.number, job.episode.chapters().replace('–', '-')));
        values.put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4");
        values.put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/Novel Voice/" + title);
        values.put(MediaStore.Audio.Media.IS_PENDING, 1); // hidden until it is complete
        Uri uri = getContentResolver().insert(MediaStore.Audio.Media.getContentUri(
                MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
        if (uri == null) throw new IOException("The file couldn't be saved in Music");
        try {
            try (InputStream in = new FileInputStream(file);
                 OutputStream out = getContentResolver().openOutputStream(uri)) {
                if (out == null) throw new IOException("The file couldn't be saved in Music");
                BookFile.copy(in, out);
            }
            values.clear();
            values.put(MediaStore.Audio.Media.IS_PENDING, 0);
            getContentResolver().update(uri, values, null, null);
            return uri;
        } catch (IOException | RuntimeException e) {
            remove(uri);
            throw e;
        }
    }

    private void remove(Uri uri) {
        try {
            getContentResolver().delete(uri, null, null);
        } catch (RuntimeException e) {
            Log.i(TAG, "The old file is not ours any more: " + e.getMessage());
        }
    }

    static String fileName(String title) {
        String name = title.replaceAll("[\\\\/:*?\"<>|\\x00-\\x1f]", " ").replaceAll("\\s+", " ").trim();
        if (name.length() > 80) name = name.substring(0, 80).trim();
        name = name.replaceAll("[. ]+$", "");
        return name.isEmpty() ? "Novel" : name;
    }

    // --- notifications -----------------------------------------------------------

    private PendingIntent openApp() {
        return PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
    }

    private Notification notification(String text, int percent) {
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, MakerService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, App.WORK_CHANNEL)
                .setSmallIcon(R.drawable.ic_voice)
                .setContentTitle("Making audio, " + percent + "%")
                .setContentText(text)
                .setProgress(100, percent, false)
                .setOngoing(true)
                .setContentIntent(openApp())
                .addAction(new Notification.Action.Builder(null, "Stop", stop).build())
                .build();
    }

    private void tellResult(int made, String problem) {
        String title = made == 1 ? "1 episode is ready" : made + " episodes are ready";
        getSystemService(NotificationManager.class).notify(DONE_ID,
                new Notification.Builder(this, App.DONE_CHANNEL)
                        .setSmallIcon(R.drawable.ic_voice)
                        .setContentTitle(problem.isEmpty() ? title : "Making audio stopped")
                        .setContentText(problem.isEmpty() ? "In Music, Novel Voice" : problem)
                        .setAutoCancel(true)
                        .setContentIntent(openApp())
                        .build());
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
