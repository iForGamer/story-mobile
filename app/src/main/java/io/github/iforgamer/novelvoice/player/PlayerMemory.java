package io.github.iforgamer.novelvoice.player;

import android.content.Context;
import android.content.SharedPreferences;

/** The playing speed and the last episode. Positions are saved with each episode. */
public final class PlayerMemory {
    private final SharedPreferences saved;

    public PlayerMemory(Context context) {
        saved = context.getSharedPreferences("player", Context.MODE_PRIVATE);
    }

    public float speed() {
        return saved.getFloat("speed", 1f);
    }

    void setSpeed(float speed) {
        saved.edit().putFloat("speed", speed).apply();
    }

    /** Delete the audio of an episode when you heard it to the end? */
    public boolean deletesHeard() {
        return saved.getBoolean("deletes heard", false);
    }

    public void setDeletesHeard(boolean on) {
        saved.edit().putBoolean("deletes heard", on).apply();
    }

    /** Null when nothing was played yet. */
    public String lastBook() {
        return saved.getString("book", null);
    }

    public int lastEpisode() {
        return saved.getInt("episode", 0);
    }

    void setLast(String book, int episode) {
        saved.edit().putString("book", book).putInt("episode", episode).apply();
    }
}
