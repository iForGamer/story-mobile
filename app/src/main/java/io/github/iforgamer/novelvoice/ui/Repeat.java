package io.github.iforgamer.novelvoice.ui;

import android.os.Handler;
import android.os.Looper;

/** Runs something now and then every second, while the screen is visible. */
final class Repeat {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable work;
    private final Runnable loop = new Runnable() {
        @Override public void run() {
            work.run();
            handler.postDelayed(this, 1000);
        }
    };

    Repeat(Runnable work) {
        this.work = work;
    }

    void start() {
        stop();
        loop.run();
    }

    void stop() {
        handler.removeCallbacks(loop);
    }
}
