package io.github.iforgamer.novelvoice.book;

import java.util.ArrayList;
import java.util.List;

/** Cuts a chapter into pieces that a voice accepts, at the best places. */
public final class TextSplitter {
    /** Voices accept up to 4000. Shorter pieces lose less work when one fails. */
    public static final int SIZE = 700;

    private TextSplitter() {}

    public static List<String> split(Chapter chapter) {
        List<String> pieces = new ArrayList<>();
        if (hasWords(chapter.title)) pieces.add(sentence(chapter.title)); // alone, so a pause follows
        StringBuilder now = new StringBuilder();
        for (String paragraph : chapter.paragraphs) {
            for (String part : cut(paragraph)) {
                if (!hasWords(part)) continue; // "* * *" makes some voices fail
                if (now.length() > 0 && now.length() + part.length() > SIZE) {
                    pieces.add(now.toString());
                    now.setLength(0);
                }
                if (now.length() > 0) now.append('\n');
                now.append(part);
            }
        }
        if (now.length() > 0) pieces.add(now.toString());
        return pieces;
    }

    /** Cuts a long paragraph after a sentence, or else at a space. */
    static List<String> cut(String text) {
        List<String> parts = new ArrayList<>();
        while (text.length() > SIZE) {
            int at = -1;
            for (int i = SIZE - 1; i > SIZE / 3 && at < 0; i--) {
                if (text.charAt(i) == ' ' && ".!?…\"”".indexOf(text.charAt(i - 1)) >= 0) at = i;
            }
            if (at < 0) at = text.lastIndexOf(' ', SIZE);
            if (at <= 0) at = SIZE;
            parts.add(text.substring(0, at).trim());
            text = text.substring(at).trim();
        }
        if (!text.isEmpty()) parts.add(text);
        return parts;
    }

    public static boolean hasWords(String text) {
        return text.codePoints().anyMatch(Character::isLetterOrDigit);
    }

    private static String sentence(String title) {
        return ".!?…".indexOf(title.charAt(title.length() - 1)) >= 0 ? title : title + ".";
    }
}
