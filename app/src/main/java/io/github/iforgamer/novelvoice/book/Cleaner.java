package io.github.iforgamer.novelvoice.book;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Removes what isn't story: notes from a site or an app, and repeated titles. */
final class Cleaner {
    private static final int EDGE = 4; // notes stand in the first or last lines
    private static final int LONGEST_NOTE = 300;
    /** Such as "Translation: ai, signed in as ..." and "Skipped: Sign-in: ... HTTP 200". */
    private static final Pattern NOTE = Pattern.compile(
            "^\\W*(?:translation|skipped)\\s*:|signed in as|sign-in:|INVALID_TOKEN|\\bHTTP \\d{3}\\b"
                    + "|\\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-", Pattern.CASE_INSENSITIVE);
    private static final Pattern HAS_DIGIT = Pattern.compile("\\w*\\d\\w*");

    private Cleaner() {}

    /** Returns null for a page without a story, such as a cover. */
    static Chapter chapter(Html page, String title) {
        List<String> texts = page.paragraphs;
        int words = 0;
        for (String t : texts) words += t.split(" ").length;
        if (words < 30) return null;
        int from = 0;
        while (from < texts.size() && isNote(texts.get(from))) from++;
        if (title.isEmpty()) title = page.heading;
        if (title.isEmpty() && from < texts.size() && texts.get(from).length() < 120) {
            title = texts.get(from);
        }
        // Many sites repeat the title as the first line. Reading it once is enough.
        while (from < texts.size() && !title.isEmpty() && same(texts.get(from), title)) from++;
        return new Chapter(title, new ArrayList<>(texts.subList(from, texts.size())));
    }

    /** Removes known notes, and short lines that most chapters repeat. */
    static void removeNotes(List<Chapter> chapters) {
        Map<String, Integer> seen = new HashMap<>();
        for (Chapter chapter : chapters) {
            Set<String> shapes = new HashSet<>();
            for (int i = 0; i < chapter.paragraphs.size(); i++) {
                if (atEdge(i, chapter)) shapes.add(shape(chapter.paragraphs.get(i)));
            }
            for (String shape : shapes) seen.merge(shape, 1, Integer::sum);
        }
        double often = Math.max(4, chapters.size() / 2.0);
        for (Chapter chapter : chapters) {
            List<String> kept = new ArrayList<>();
            for (int i = 0; i < chapter.paragraphs.size(); i++) {
                String text = chapter.paragraphs.get(i);
                boolean note = atEdge(i, chapter) && text.length() < LONGEST_NOTE
                        && (isNote(text) || seen.getOrDefault(shape(text), 0) >= often);
                if (!note) kept.add(text);
            }
            chapter.paragraphs.clear();
            chapter.paragraphs.addAll(kept);
        }
    }

    private static boolean atEdge(int i, Chapter chapter) {
        return i < EDGE || i >= chapter.paragraphs.size() - EDGE;
    }

    private static boolean isNote(String text) {
        return text.length() < LONGEST_NOTE && NOTE.matcher(text).find();
    }

    /** The same note can have another number or code in each chapter. */
    private static String shape(String text) {
        return HAS_DIGIT.matcher(text.toLowerCase(Locale.ROOT)).replaceAll("0");
    }

    static boolean same(String a, String b) {
        a = letters(a);
        b = letters(b);
        return !a.isEmpty() && (a.equals(b) || a.length() > 8 && Math.abs(a.length() - b.length()) < 15
                && (a.contains(b) || b.contains(a)));
    }

    private static String letters(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }
}
