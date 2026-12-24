package io.github.iforgamer.novelvoice;

import android.app.Application;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.os.Build;

import java.io.File;

import dalvik.system.ZipPathValidator;

import io.github.iforgamer.novelvoice.book.Library;

/** Holds the one library that the screens and the background work share. */
public class App extends Application {
    static final String WORK_CHANNEL = "work";
    static final String DONE_CHANNEL = "done";
    public static final String PLAYER_CHANNEL = "player";

    private Library library;

    @Override
    public void onCreate() {
        super.onCreate();
        // Android 14 refuses a whole book when one name in it is unusual. Those names are
        // only dangerous when files are written to them, and this app never does that.
        if (Build.VERSION.SDK_INT >= 34) ZipPathValidator.clearCallback();
        library = new Library(new File(getFilesDir(), "books"));
        // The work goes on, but the user should know why it stopped.
        if (library.waiting() > 0) Background.interrupted(this);
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(
                WORK_CHANNEL, "Making audio", NotificationManager.IMPORTANCE_LOW));
        manager.createNotificationChannel(new NotificationChannel(
                DONE_CHANNEL, "Finished", NotificationManager.IMPORTANCE_DEFAULT));
        manager.createNotificationChannel(new NotificationChannel(
                PLAYER_CHANNEL, "Player", NotificationManager.IMPORTANCE_LOW));
    }

    public Library library() {
        return library;
    }
}
