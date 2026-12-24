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

    /** The size of the text to read along, in sp. */
    public int textSize() {
        return saved.getInt("text size", 18);
    }

    public void setTextSize(int size) {
        saved.edit().putInt("text size", size).apply();
    }

    /** The colors of the player: 0 is like the phone, 1 is light, 2 is dark. */
    public int colors() {
        return saved.getInt("colors", 0);
    }

    public void setColors(int colors) {
        saved.edit().putInt("colors", colors).apply();
    }

    /** Null when nothing was played yet. */
    public String lastBook() {
        return saved.getString("book", null);
    }

    public int lastEpisode() {
        return saved.getInt("episode", 0);
    }

    void setLast(String book, int episode) {
        saved.edit().putString("book", book).putInt("episode", episode).putInt("episode of " + book, episode).apply();
    }

    /** The episode of this novel that you heard last, or 0. */
    public int lastEpisodeOf(String book) {
        return saved.getInt("episode of " + book, book.equals(lastBook()) ? lastEpisode() : 0);
    }

    void setStopped(long time) {
        saved.edit().putLong("stopped", time).apply();
    }

    /** After a long break, go back a little, to find the way into the story again. */
    int goBack(long now) {
        return goBack(saved.getLong("stopped", now), now);
    }

    public static int goBack(long stopped, long now) {
        long minutes = (now - stopped) / 60_000;
        return minutes < 5 ? 0 : minutes < 60 ? 10_000 : minutes < 24 * 60 ? 20_000 : 30_000;
    }
}
