package io.github.iforgamer.novelvoice.book;

/** A place in a novel: a bookmark, or where you stopped or jumped away. */
public final class Place {
    public final int episode, second;
    public final String text;
    public final long time; // when it was saved
    public final boolean bookmark;

    public Place(int episode, int second, String text, long time, boolean bookmark) {
        this.episode = episode;
        this.second = second;
        this.text = text;
        this.time = time;
        this.bookmark = bookmark;
    }

    boolean near(Place other) {
        return episode == other.episode && bookmark == other.bookmark && Math.abs(second - other.second) < 30;
    }
}
