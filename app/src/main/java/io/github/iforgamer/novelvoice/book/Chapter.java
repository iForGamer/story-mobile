package io.github.iforgamer.novelvoice.book;

import java.util.List;

/** One chapter: its title and its paragraphs, ready to be read aloud. */
public final class Chapter {
    public final String title;
    public final List<String> paragraphs;

    public Chapter(String title, List<String> paragraphs) {
        this.title = title;
        this.paragraphs = paragraphs;
    }

    public int length() {
        int length = title.length();
        for (String p : paragraphs) length += p.length();
        return length;
    }
}
