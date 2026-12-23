package io.github.iforgamer.novelvoice.book;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/** One chapter: its title and its paragraphs, ready to be read aloud. */
public final class Chapter {
    /** The place of the title in leftOut. Paragraphs count from 0. */
    public static final int TITLE = -1;

    public final String title;
    public final List<String> paragraphs;
    /** What you chose in the preview: the whole chapter, or some paragraphs. */
    public boolean skip;
    public final TreeSet<Integer> leftOut = new TreeSet<>();

    public Chapter(String title, List<String> paragraphs) {
        this.title = title;
        this.paragraphs = paragraphs;
    }

    public int length() {
        int length = title.length();
        for (String p : paragraphs) length += p.length();
        return length;
    }

    public int words() {
        int words = 0;
        for (String p : paragraphs) if (!p.trim().isEmpty()) words += p.trim().split("\\s+").length;
        return words;
    }

    /** The chapter without the parts you left out. */
    Chapter spoken(Fixes fixes) {
        List<String> kept = new ArrayList<>();
        for (int i = 0; i < paragraphs.size(); i++) {
            if (!leftOut.contains(i) && fixes.ruleFor(paragraphs.get(i)) == null) kept.add(paragraphs.get(i));
        }
        return new Chapter(leftOut.contains(TITLE) ? "" : title, kept);
    }
}
