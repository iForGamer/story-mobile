package io.github.iforgamer.novelvoice;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import io.github.iforgamer.novelvoice.audio.EpisodeMaker;
import io.github.iforgamer.novelvoice.audio.Speaker;
import io.github.iforgamer.novelvoice.audio.VoiceSettings;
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

    /** The user doesn't want these episodes any more, so their recordings can go. "Stop" keeps them. */
    private static final Set<String> cancelled = ConcurrentHashMap.newKeySet();

    private Library library;
    private Thread worker;
    private int newest; // the latest start, so a new one isn't lost while it ends

    public static void start(Context context) {
        context.startForegroundService(new Intent(context, MakerService.class));
    }

    public static void stop(Context context) {
        context.startService(new Intent(context, MakerService.class).setAction(STOP));
    }

    /** Takes one episode out of the queue and deletes what was recorded of it. */
    public static void cancel(Library library, String id, int number) throws IOException {
        cancelled.add(id + "/" + number);
        library.cancel(id, number);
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
                Background.watch(this);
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
                    Background.stopWatching(this);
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
                boolean gone = library.book(job.book.id) == null;
                if (cancelled.remove(job.book.id + "/" + job.episode.number) || gone) deletePieces();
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

    private File pieces() {
        return new File(getCacheDir(), "pieces");
    }

    private void deletePieces() {
        File[] files = pieces().listFiles();
        if (files != null) for (File f : files) f.delete();
    }

    private void make(Library.Job job) throws IOException, InterruptedException {
        String id = job.book.id;
        int number = job.episode.number;
        cancelled.remove(id + "/" + number); // from an earlier time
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
            EpisodeMaker maker = new EpisodeMaker(speaker::save, settings.key(), settings.speed(),
                    pieces()).say(library.fixes(id)::say);
            if (!settings.dialogue().isEmpty()) maker.dialogue(settings.key(settings.dialogue()));
            EpisodeMaker.Made made = maker.make(library.spoken(id, number), output, progress);
            library.saveLines(id, number, made.lines);
            SaveFolder folder = new SaveFolder(this);
            // The new file has the same name, so the old one must go first.
            if (!job.episode.audio.isEmpty()) {
                folder.delete(Uri.parse(job.episode.audio));
                change(id, number, e -> e.audio = "");
            }
            Uri audio = folder.save(output, job.book.title, String.format(Locale.ROOT, "%s%s.m4a",
                    SaveFolder.start(number), job.episode.chapters().replace('–', '-')));
            try {
                change(id, number, e -> {
                    e.state = Library.State.DONE;
                    e.percent = 100;
                    // Another voice or speed changes the length, so your place moves with it.
                    e.position = e.seconds == 0 ? 0 : (int) ((long) e.position * made.seconds / e.seconds);
                    e.seconds = made.seconds;
                    e.heard = false;
                    e.loud = true;
                    e.audio = audio.toString();
                });
            } catch (InterruptedException e) { // stopped or deleted in the last moment
                folder.delete(audio);
                throw e;
            }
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
                        .setContentText(problem.isEmpty() ? "In the folder " + new SaveFolder(this).name() : problem)
                        .setAutoCancel(true)
                        .setContentIntent(openApp())
                        .build());
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
