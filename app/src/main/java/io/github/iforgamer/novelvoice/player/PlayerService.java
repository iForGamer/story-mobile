package io.github.iforgamer.novelvoice.player;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.audiofx.LoudnessEnhancer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import io.github.iforgamer.novelvoice.App;
import io.github.iforgamer.novelvoice.R;
import io.github.iforgamer.novelvoice.SaveFolder;
import io.github.iforgamer.novelvoice.book.Library;
import io.github.iforgamer.novelvoice.book.Line;
import io.github.iforgamer.novelvoice.ui.PlayerActivity;

/**
 * Plays episodes, also when the screen is off.
 *
 * The screen talks to it directly. Headphones, the car and the lock screen talk to
 * it through Android's media session.
 */
public class PlayerService extends Service {
    private static final String TAG = "NovelVoice";
    private static final String TOGGLE = "toggle", BACK = "back", FORWARD = "forward", CLOSE = "close", FORGET = "forget";
    private static final int ID = 3;
    private static final int SAVE_EVERY = 5000;
    /** So the play button of the headphones or the car still works after a stop on the way. */
    private static final int KEEP_PAUSED = 20 * 60_000;
    public static final int BACK_MS = -15_000, FORWARD_MS = 30_000;
    private static final int FAR = 60_000;
    /** For the sleep timer: stop when this episode ends. */
    public static final int END_OF_EPISODE = -1;

    /** Episodes from before version 1.7 are quiet, so the player makes them louder. */
    private static final int OLD_BOOST = 700; // 7 dB

    public final class Link extends Binder {
        public PlayerService player() {
            return PlayerService.this;
        }
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Library library;
    private PlayerMemory memory;
    private AudioManager audio;
    private AudioFocusRequest focus;
    private MediaSession session;
    private MediaPlayer media;
    private List<Line> chapters = new ArrayList<>();
    private long jumpedAt = -FAR;
    private LoudnessEnhancer louder;
    private Library.Book book;
    private Library.Episode episode;
    private boolean ready, wanted; // wanted: it plays, or it will when it is ready
    private boolean resumeLater; // paused only for a phone call or a direction
    private boolean listening; // for unplugged headphones
    private boolean foreground; // Android keeps it alive
    private int startAt;
    private int sleep; // minutes, END_OF_EPISODE, or 0
    private long sleepAt;
    private String problem = "";

    // --- life ------------------------------------------------------------------------

    @Override
    public void onCreate() {
        super.onCreate();
        library = ((App) getApplication()).library();
        memory = new PlayerMemory(this);
        audio = getSystemService(AudioManager.class);
        AudioAttributes speech = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(speech)
                .setWillPauseWhenDucked(true) // two voices at once can't be understood
                .setOnAudioFocusChangeListener(this::focusChanged, handler).build();
        session = new MediaSession(this, "Novel Voice");
        session.setCallback(buttons, handler);
        session.setSessionActivity(openPlayer());
    }

    /** Closes the player if it has one of these episodes open, because they will be deleted. */
    public static void forget(Context context, String id, List<Integer> numbers) {
        PlayerMemory memory = new PlayerMemory(context);
        if (!id.equals(memory.lastBook()) || !numbers.contains(memory.lastEpisode())) return;
        context.startService(new Intent(context, PlayerService.class).setAction(FORGET));
    }

    /** Closes the player and saves the position, for example before a backup comes back. */
    public static void close(Context context) {
        if (new PlayerMemory(context).lastBook() == null) return;
        context.startService(new Intent(context, PlayerService.class).setAction(FORGET));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (TOGGLE.equals(action)) {
            if (book == null) loadLast();
            if (wanted) pause();
            else play();
        } else if (BACK.equals(action)) {
            skip(BACK_MS);
        } else if (FORWARD.equals(action)) {
            skip(FORWARD_MS);
        } else if (CLOSE.equals(action)) {
            pause();
            stopSelf();
        } else if (FORGET.equals(action)) {
            pause();
            release();
            session.setActive(false);
            handler.removeCallbacks(settle);
            foreground = false;
            stopForeground(STOP_FOREGROUND_REMOVE);
            book = null;
            episode = null;
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return new Link();
    }

    @Override
    public void onTaskRemoved(Intent root) {
        if (!wanted) stopSelf(); // the app was swiped away while paused
    }

    @Override
    public void onDestroy() {
        savePosition();
        handler.removeCallbacksAndMessages(null);
        release();
        ignoreUnplugging();
        audio.abandonAudioFocusRequest(focus);
        session.release();
        getSystemService(NotificationManager.class).cancel(ID);
        super.onDestroy();
    }

    // --- what the screen uses -----------------------------------------------------------

    public boolean isLoaded(String id, int number) {
        return book != null && book.id.equals(id) && episode.number == number;
    }

    public Library.Book book() {
        return book;
    }

    public Library.Episode episode() {
        return episode;
    }

    public boolean playing() {
        return wanted;
    }

    /** Empty when everything is fine. */
    public String problem() {
        return problem;
    }

    public int position() {
        return ready ? media.getCurrentPosition() : startAt;
    }

    public int duration() {
        return ready ? media.getDuration() : episode == null ? 0 : episode.seconds * 1000;
    }

    /** Opens an episode where you stopped. It starts only when you ask. */
    public void load(String id, int number, boolean start) {
        if (isLoaded(id, number) && problem.isEmpty()) {
            if (start) play();
            return;
        }
        savePosition();
        release();
        book = library.book(id);
        episode = book == null ? null : book.episode(number);
        if (episode == null || episode.audio.isEmpty()) {
            book = null;
            episode = null;
            wanted = false;
            return;
        }
        boolean same = id.equals(memory.lastBook()) && number == memory.lastEpisode();
        startAt = Math.max(0, episode.position * 1000 - (same ? memory.goBack(System.currentTimeMillis()) : 0));
        chapters = Line.chapters(library.lines(id, episode));
        memory.setLast(id, number);
        memory.setStopped(System.currentTimeMillis());
        problem = "";
        wanted = start;
        media = new MediaPlayer();
        media.setAudioAttributes(focus.getAudioAttributes());
        if (!episode.loud) boost();
        media.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
        media.setOnPreparedListener(m -> {
            ready = true;
            if (startAt > 0) m.seekTo(startAt, MediaPlayer.SEEK_CLOSEST);
            tellMetadata();
            if (wanted) play();
            else tellState();
        });
        media.setOnCompletionListener(m -> ended());
        media.setOnErrorListener((m, what, extra) -> {
            broken("This file couldn't be played (" + what + ", " + extra + ")");
            return true;
        });
        try {
            media.setDataSource(this, Uri.parse(episode.audio));
            media.prepareAsync();
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Could not open the audio", e);
            broken("The audio file isn't there any more. Make this episode again.");
        }
        tellState();
    }

    private void boost() {
        try {
            louder = new LoudnessEnhancer(media.getAudioSessionId());
            louder.setTargetGain(OLD_BOOST);
            louder.setEnabled(true);
        } catch (RuntimeException e) { // some phones don't have this effect
            Log.i(TAG, "No boost: " + e.getMessage());
        }
    }

    public void play() {
        if (episode == null || !problem.isEmpty()) return;
        wanted = true;
        resumeLater = false;
        try {
            startService(new Intent(this, PlayerService.class)); // so it lives when the screen closes
        } catch (IllegalStateException e) { // from the background, where it is started already
            Log.i(TAG, "Already started");
        }
        if (ready) {
            if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                wanted = false; // during a phone call
            } else {
                int back = media.isPlaying() ? 0 : memory.goBack(System.currentTimeMillis());
                if (back > 0) seek(position() - back);
                media.start();
                media.setPlaybackParams(media.getPlaybackParams().setSpeed(memory.speed()));
                session.setActive(true);
                watchUnplugging();
                handler.removeCallbacks(saver);
                handler.postDelayed(saver, SAVE_EVERY);
            }
        }
        tellState();
    }

    public void pause() {
        if (wanted && ready) rememberPlace(false); // but not for a short direction in the car
        resumeLater = false;
        halt();
        audio.abandonAudioFocusRequest(focus);
    }

    private void halt() {
        wanted = false;
        if (ready && media.isPlaying()) media.pause();
        handler.removeCallbacks(saver);
        ignoreUnplugging();
        savePosition();
        tellState();
    }

    public void seek(int position) {
        int to = Math.max(0, Math.min(duration(), position));
        long now = SystemClock.elapsedRealtime();
        if (Math.abs(to - position()) > FAR) { // a wrong tap must not lose your place
            if (now - jumpedAt > FAR) rememberPlace(false); // only the first of many jumps
            jumpedAt = now;
        }
        startAt = to;
        if (ready) media.seekTo(to, MediaPlayer.SEEK_CLOSEST);
        savePosition(to);
        tellState();
    }

    public void skip(int by) {
        if (episode != null) seek(position() + by);
    }

    /** Saves this moment as a bookmark, or in the list of places where you stopped. */
    public void rememberPlace(boolean bookmark) {
        if (episode == null || !bookmark && position() < 5000) return;
        try {
            library.addPlace(book.id, episode.number, position() / 1000, bookmark, System.currentTimeMillis());
        } catch (IOException e) {
            Log.w(TAG, "Could not save the place", e);
        }
    }

    public float speed() {
        return memory.speed();
    }

    public void setSpeed(float speed) {
        memory.setSpeed(speed);
        // Android starts a paused player when it gets a speed, so only while it plays.
        if (ready && media.isPlaying()) media.setPlaybackParams(media.getPlaybackParams().setSpeed(speed));
        tellState();
    }

    /** Opens the next or the previous finished episode. */
    public boolean go(int by, boolean start) {
        if (episode == null) return false;
        Library.Book now = library.book(book.id);
        Library.Episode other = now == null ? null : now.episode(episode.number + by);
        if (other == null || other.audio.isEmpty()) return false;
        load(now.id, other.number, start);
        return true;
    }

    /** Where the chapters of this episode start. Empty when they have no titles. */
    public List<Line> chapters() {
        return chapters;
    }

    /** The chapter that is read now, or -1. */
    public int chapter() {
        return chapters.isEmpty() ? -1 : Line.at(chapters, position() / 1000.0);
    }

    /** Goes to the next chapter, or to the start of this one and then to the one before. */
    public boolean goChapter(int by) {
        if (episode == null) return false;
        int now = chapter();
        if (by > 0) {
            if (now >= 0 && now + 1 < chapters.size()) {
                seek((int) Math.ceil(chapters.get(now + 1).start * 1000));
                return true;
            }
            if (!go(1, wanted)) return false;
            seek(0);
            return true;
        }
        int start = now < 0 ? 0 : (int) Math.ceil(chapters.get(now).start * 1000);
        if (position() - start > 5000) {
            seek(start);
            return true;
        }
        if (now > 0) {
            seek((int) Math.ceil(chapters.get(now - 1).start * 1000));
            return true;
        }
        if (!go(-1, wanted)) {
            seek(0);
            return false;
        }
        seek(chapters.isEmpty() ? 0 : (int) Math.ceil(chapters.get(chapters.size() - 1).start * 1000));
        return true;
    }

    private void loadLast() {
        if (memory.lastBook() != null) load(memory.lastBook(), memory.lastEpisode(), false);
    }

    /** Only after the next episode is open, so there is always something to play. */
    private void deleteAudio(String id, int number) {
        try {
            String address = library.forgetAudio(id, number);
            if (!address.isEmpty()) new SaveFolder(this).delete(Uri.parse(address));
        } catch (IOException e) {
            Log.w(TAG, "Could not delete the audio", e);
        }
    }

    // --- sleep timer -------------------------------------------------------------------

    public void sleepIn(int minutes) {
        sleep = minutes;
        handler.removeCallbacks(sleeper);
        if (minutes > 0) {
            sleepAt = System.currentTimeMillis() + minutes * 60_000L;
            handler.postDelayed(sleeper, minutes * 60_000L);
        }
    }

    /** What to show: "", "End" or the minutes that are left. */
    public String sleepLeft() {
        if (sleep == 0) return "";
        if (sleep == END_OF_EPISODE) return "End";
        return Math.max(1, (sleepAt - System.currentTimeMillis() + 59_999) / 60_000) + " min";
    }

    private final Runnable sleeper = () -> {
        sleep = 0;
        pause();
    };

    // --- inside ------------------------------------------------------------------------

    private void ended() {
        library.listened(book.id, episode.number, 0, true);
        boolean stopHere = sleep == END_OF_EPISODE;
        if (stopHere) sleep = 0;
        episode.position = 0;
        String id = book.id;
        int number = episode.number;
        // The next load would save the position of this one, so forget it first.
        release();
        startAt = 0;
        Library.Book now = library.book(id);
        Library.Episode next = now == null ? null : now.episode(number + 1);
        if (next != null && !next.audio.isEmpty()) {
            book = null;
            episode = null;
            load(id, next.number, !stopHere);
            if (memory.deletesHeard()) deleteAudio(id, number);
            if (!stopHere) return;
        } else {
            book = null;
            episode = null;
            load(id, number, false); // the last one: ready to hear again
        }
        audio.abandonAudioFocusRequest(focus);
        ignoreUnplugging();
        handler.removeCallbacks(saver);
        tellState();
    }

    private void broken(String text) {
        problem = text;
        release();
        wanted = false;
        ignoreUnplugging();
        tellState();
    }

    private void release() {
        ready = false;
        if (louder != null) louder.release();
        louder = null;
        if (media != null) media.release();
        media = null;
    }

    private final Runnable saver = new Runnable() {
        @Override public void run() {
            savePosition();
            handler.postDelayed(this, SAVE_EVERY);
        }
    };

    private void savePosition() {
        if (ready && episode != null) savePosition(media.getCurrentPosition());
    }

    private void savePosition(int position) {
        if (episode == null) return;
        episode.position = position / 1000;
        memory.setStopped(System.currentTimeMillis());
        library.listened(book.id, episode.number, position / 1000, false);
    }

    private void focusChanged(int change) {
        if (change == AudioManager.AUDIOFOCUS_GAIN) {
            if (resumeLater) play();
        } else if (change == AudioManager.AUDIOFOCUS_LOSS) {
            pause(); // another player started
        } else {
            boolean was = wanted;
            halt();
            resumeLater = was;
        }
    }

    private final BroadcastReceiver unplugged = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            pause(); // don't go on loudly when the headphones or the car disconnect
        }
    };

    private void watchUnplugging() {
        if (!listening) registerReceiver(unplugged, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        listening = true;
    }

    private void ignoreUnplugging() {
        if (listening) unregisterReceiver(unplugged);
        listening = false;
    }

    // --- headphones, car, lock screen and notification -----------------------------------

    private final MediaSession.Callback buttons = new MediaSession.Callback() {
        @Override public void onPlay() {
            play();
        }
        @Override public void onPause() {
            pause();
        }
        @Override public void onStop() {
            pause();
        }
        @Override public void onSeekTo(long position) {
            seek((int) position);
        }
        @Override public void onRewind() {
            skip(BACK_MS);
        }
        @Override public void onFastForward() {
            skip(FORWARD_MS);
        }
        @Override public void onSkipToNext() {
            goChapter(1);
        }
        @Override public void onSkipToPrevious() {
            goChapter(-1);
        }
    };

    private void tellMetadata() {
        session.setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, episode.number + ". " + episode.chapters())
                .putString(MediaMetadata.METADATA_KEY_ARTIST, book.title)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, book.title)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, duration()).build());
    }

    private void tellState() {
        if (episode == null) return;
        boolean moving = wanted && ready;
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                        | PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_REWIND
                        | PlaybackState.ACTION_FAST_FORWARD | PlaybackState.ACTION_SKIP_TO_NEXT
                        | PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                .setState(moving ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                        position(), moving ? memory.speed() : 0f).build());
        if (wanted) {
            try {
                handler.removeCallbacks(settle);
                startForeground(ID, notification());
                foreground = true;
                return;
            } catch (IllegalStateException e) { // not allowed now: it plays, but Android may end it
                Log.w(TAG, "No foreground", e);
            }
        }
        if (foreground) {
            getSystemService(NotificationManager.class).notify(ID, notification());
            handler.removeCallbacks(settle);
            handler.postDelayed(settle, KEEP_PAUSED);
        }
    }

    /** After a long pause: let Android end the player, and let the user swipe the notification away. */
    private final Runnable settle = new Runnable() {
        @Override public void run() {
            foreground = false;
            stopForeground(STOP_FOREGROUND_DETACH);
        }
    };

    private PendingIntent openPlayer() {
        return PendingIntent.getActivity(this, 2, new Intent(this, PlayerActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE);
    }

    private Notification.Action action(int icon, String title, String action, int request) {
        PendingIntent intent = PendingIntent.getService(this, request,
                new Intent(this, PlayerService.class).setAction(action), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(Icon.createWithResource(this, icon), title, intent).build();
    }

    private Notification notification() {
        return new Notification.Builder(this, App.PLAYER_CHANNEL)
                .setSmallIcon(R.drawable.ic_voice)
                .setContentTitle(episode.number + ". " + episode.chapters())
                .setContentText(book.title)
                .setContentIntent(openPlayer())
                .setDeleteIntent(PendingIntent.getService(this, 13,
                        new Intent(this, PlayerService.class).setAction(CLOSE), PendingIntent.FLAG_IMMUTABLE))
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(wanted)
                .addAction(action(R.drawable.ic_back, "Back 15 seconds", BACK, 10))
                .addAction(wanted ? action(R.drawable.ic_pause, "Pause", TOGGLE, 11)
                        : action(R.drawable.ic_play, "Play", TOGGLE, 11))
                .addAction(action(R.drawable.ic_forward, "Forward 30 seconds", FORWARD, 12))
                .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken())
                        .setShowActionsInCompactView(0, 1, 2))
                .build();
    }
}
