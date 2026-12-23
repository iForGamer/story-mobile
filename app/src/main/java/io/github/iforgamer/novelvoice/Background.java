package io.github.iforgamer.novelvoice;

import android.app.ActivityManager;
import android.app.AlarmManager;
import android.app.ApplicationExitInfo;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import java.util.List;

import io.github.iforgamer.novelvoice.audio.VoiceSettings;

/**
 * Keeps long work alive while the screen is off.
 *
 * Android and phone makers end apps to save battery. The user can allow this app
 * and the voice app to go on. And if the work is ended anyway, an alarm starts it
 * again. Without the permission, Android refuses such a start.
 */
public final class Background extends BroadcastReceiver {
    private static final long CHECK_EVERY = 10 * 60_000;

    // --- the permission -------------------------------------------------------------

    public static boolean allowed(Context context, String app) {
        return context.getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(app);
    }

    public static boolean allowed(Context context) {
        return allowed(context, context.getPackageName());
    }

    /** The voice app that is used: the chosen one, or the phone's own choice. */
    public static String voiceApp(Context context) {
        String chosen = new VoiceSettings(context).engine();
        if (!chosen.isEmpty()) return chosen;
        String usual = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.TTS_DEFAULT_SYNTH);
        return usual == null ? "" : usual;
    }

    public static String label(Context context, String app) {
        PackageManager packages = context.getPackageManager();
        try {
            return packages.getApplicationLabel(packages.getApplicationInfo(app, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    // --- was it ended? -----------------------------------------------------------------

    private static SharedPreferences saved(Context context) {
        return context.getSharedPreferences("background", Context.MODE_PRIVATE);
    }

    /** Called when the app starts and finds unfinished work: something ended it. */
    static void interrupted(Context context) {
        saved(context).edit().putString("interrupted", reason(context)).apply();
    }

    /** Why the last work was ended, or empty. */
    public static String interruption(Context context) {
        return saved(context).getString("interrupted", "");
    }

    public static boolean asked(Context context) {
        return saved(context).getBoolean("asked", false);
    }

    public static void setAsked(Context context) {
        saved(context).edit().putBoolean("asked", true).apply();
    }

    private static String reason(Context context) {
        if (Build.VERSION.SDK_INT >= 30) {
            List<ApplicationExitInfo> last = context.getSystemService(ActivityManager.class)
                    .getHistoricalProcessExitReasons(null, 0, 1);
            if (!last.isEmpty()) {
                ApplicationExitInfo info = last.get(0);
                String detail = " (code " + info.getReason() + ")";
                switch (info.getReason()) {
                    case ApplicationExitInfo.REASON_LOW_MEMORY: return "the phone needed the memory" + detail;
                    case ApplicationExitInfo.REASON_USER_REQUESTED:
                    case ApplicationExitInfo.REASON_USER_STOPPED: return "the app was closed or swiped away" + detail;
                    case ApplicationExitInfo.REASON_CRASH:
                    case ApplicationExitInfo.REASON_CRASH_NATIVE: return "the app had an error" + detail;
                    default: return "the phone ended it" + detail;
                }
            }
        }
        return "the phone ended it";
    }

    // --- start again ----------------------------------------------------------------------

    private static PendingIntent check(Context context) {
        return PendingIntent.getBroadcast(context, 0, new Intent(context, Background.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static void watch(Context context) {
        context.getSystemService(AlarmManager.class).setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + CHECK_EVERY, check(context));
    }

    static void stopWatching(Context context) {
        context.getSystemService(AlarmManager.class).cancel(check(context));
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (((App) context.getApplicationContext()).library().waiting() == 0) return;
        watch(context);
        try {
            MakerService.start(context); // changes nothing while it works
        } catch (IllegalStateException e) {
            Log.w("NovelVoice", "Android didn't allow the restart", e);
        }
    }
}
