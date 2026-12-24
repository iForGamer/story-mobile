package io.github.iforgamer.novelvoice;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.util.Log;

import java.io.IOException;

import io.github.iforgamer.novelvoice.book.Library;

/** Makes the automatic backups. Android starts it, also when the app is closed. */
public class BackupJob extends JobService {
    private static final int ID = 1;
    private static final long HOUR = 60 * 60_000L;

    /** Plans the backups the way the settings say. */
    public static void plan(Context context) {
        JobScheduler jobs = context.getSystemService(JobScheduler.class);
        long every = new BackupFolder(context).every() * HOUR;
        if (every == 0) {
            jobs.cancel(ID);
            return;
        }
        JobInfo now = jobs.getPendingJob(ID);
        if (now != null && now.getIntervalMillis() == every) return; // planning again would start the wait again
        jobs.schedule(new JobInfo.Builder(ID, new ComponentName(context, BackupJob.class))
                .setPeriodic(every).setPersisted(true).setRequiresBatteryNotLow(true).build());
    }

    @Override
    public boolean onStartJob(JobParameters job) {
        new Thread(() -> {
            run(this, System.currentTimeMillis());
            jobFinished(job, false);
        }, "backup").start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters job) {
        return true; // try again later
    }

    /** Also called when the app opens, for phones that don't start closed apps. */
    public static void run(Context context, long now) {
        BackupFolder folder = new BackupFolder(context);
        Library library = ((App) context.getApplicationContext()).library();
        // An hour early is fine: Android isn't exact. And a new, empty app must not
        // push out the good backups.
        if (folder.every() == 0 || now - folder.last() < (folder.every() - 1) * HOUR || library.books().isEmpty()) return;
        try {
            Backup.make(context, library, true);
            folder.setResult(now, "");
        } catch (IOException e) {
            Log.w("NovelVoice", "The automatic backup failed", e);
            folder.setResult(now, e.getMessage());
        }
    }
}
