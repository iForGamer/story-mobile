package io.github.iforgamer.novelvoice.book;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the chapters inside a page, because some books put a whole part, or the
 * whole novel, in one page. It looks for, in this order:
 *
 *   1. places the table of contents points to, and lines such as "Chapter 5: Rain"
 *   2. headings with enough text between them
 *   3. in a very long page, lines with only a number: 1, 2, 3
 *
 * A chapter that is still very long is cut by size.
 */
final class ChapterFinder {
    private static final int LONGEST_TITLE = 110;
    private static final int LEAST_WORDS = 30; // less than this isn't a chapter
    private static final int WORDS_UNDER_HEADING = 300; // on average, or it is only a scene
    private static final int CONTENTS = 4; // so many titles in a row are a table of contents

    private static final String NUMBER = "(?:\\d+(?:\\.\\d+)?|[IVXLC]+|(?i:one|two|three|four|five|six|seven|eight"
            + "|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen"
            + "|(?:twenty|thirty|forty|fifty)(?:[- ](?:one|two|three|four|five|six|seven|eight|nine))?))";
    /** After the number: the end, a sign, or a title with a capital letter. */
    private static final Pattern NUMBERED = Pattern.compile(
            "^[\\W_]*(?:Chapter|CHAPTER|Ch\\.|Part|PART|Episode|EPISODE|Ep\\.|Volume|VOLUME|Vol\\.|Act|ACT|Arc|ARC"
                    + "|Section|SECTION|Side Story|Extra|EXTRA)\\s*[-#.:]?\\s*" + NUMBER
                    + "(?![\\w.]*\\w)\\W*(?:$|(?<=[:.\\-–—,|)\\]~]\\W{0,3}).*|\\p{Lu}.*|\\d.*)");
    private static final Pattern NAMED = Pattern.compile("^[\\W_]*(?i:prologue|epilogue|interlude|intermission"
            + "|afterword|foreword|author's note|side story|short story|bonus chapter|extra chapter|final chapter)"
            + "\\W*(?:$|(?<=[:\\-–—]\\W{0,3})[^.]*$)");
    private static final Pattern ONLY_NUMBER = Pattern.compile("^\\W*(\\d{1,4})\\W*$");

    private ChapterFinder() {}

    static boolean isTitle(String text) {
        return text.length() <= LONGEST_TITLE
                && (NUMBERED.matcher(text).matches() || NAMED.matcher(text.replace('’', '\'')).matches());
    }

    /** `contents` has the table of contents of this page: names inside it, and their titles. */
    static List<Html> split(Html page, Map<String, String> contents) {
        List<Html.Block> blocks = page.blocks;
        TreeMap<Integer, String> starts = new TreeMap<>(); // with the title from the contents, or ""
        for (Map.Entry<String, String> entry : contents.entrySet()) {
            Integer at = page.anchors.get(entry.getKey());
            if (at != null && at < blocks.size()) starts.putIfAbsent(at, entry.getValue());
        }
        for (int i = 0; i < blocks.size(); i++) if (isTitle(blocks.get(i).text)) starts.putIfAbsent(i, "");
        if (starts.size() < 2) addHeadings(blocks, starts);
        if (starts.size() < 2) addNumbers(blocks, starts);
        if (starts.isEmpty() || starts.size() == 1 && starts.firstKey() == 0) return List.of(page);
        starts.putIfAbsent(0, "");

        List<Html> found = new ArrayList<>();
        List<Html.Block> before = new ArrayList<>(); // a few words at the start
        List<String> empty = new ArrayList<>(); // titles with nothing under them
        boolean hadContents = false;
        List<Integer> places = new ArrayList<>(starts.keySet());
        for (int n = 0; n < places.size(); n++) {
            int from = places.get(n), to = n + 1 < places.size() ? places.get(n + 1) : blocks.size();
            Html.Block first = blocks.get(from);
            String title = starts.get(from);
            if (first.level > 0 || isTitle(first.text) || ONLY_NUMBER.matcher(first.text).matches()
                    || Cleaner.same(first.text, title)) {
                if (first.text.length() > title.length()) title = first.text;
                from++;
            }
            List<Html.Block> body = blocks.subList(from, to);
            int words = words(body);
            if (words == 0) {
                empty.add(title);
                hadContents |= empty.size() >= CONTENTS;
            } else if (words < LEAST_WORDS) { // keep it, but not as a chapter
                List<Html.Block> small = new ArrayList<>();
                if (!title.isEmpty()) small.add(new Html.Block(title, 0));
                small.addAll(body);
                if (found.isEmpty()) before.addAll(small);
                else addTo(found, small);
                empty.clear();
            } else {
                if (empty.size() == 1) title = join(empty.get(0), title); // "Part One", then "Chapter 1"
                empty.clear();
                List<Html.Block> all = new ArrayList<>(before);
                before.clear();
                all.addAll(body);
                found.add(Html.of(title, all));
            }
        }
        return found.size() > 1 || hadContents ? found : List.of(page);
    }

    private static void addTo(List<Html> found, List<Html.Block> more) {
        Html last = found.remove(found.size() - 1);
        List<Html.Block> all = new ArrayList<>(last.blocks);
        all.addAll(more);
        found.add(Html.of(last.heading, all));
    }

    private static String join(String above, String title) {
        if (title.isEmpty()) return above;
        String a = above.toLowerCase(Locale.ROOT), b = title.toLowerCase(Locale.ROOT);
        if (b.startsWith(a)) return title; // "Chapter 5", then "Chapter 5: Rain"
        if (a.startsWith(b)) return above;
        return above.replaceAll("[\\s.:,]+$", "") + ", " + title;
    }

    private static int words(List<Html.Block> blocks) {
        int words = 0;
        for (Html.Block b : blocks) if (TextSplitter.hasWords(b.text)) words += b.text.split(" ").length;
        return words;
    }

    /** Uses the biggest headings that look like chapters. */
    private static void addHeadings(List<Html.Block> blocks, TreeMap<Integer, String> starts) {
        int all = words(blocks);
        for (int level = 1; level <= 6; level++) {
            List<Integer> places = new ArrayList<>();
            int same = 0;
            for (int i = 0; i < blocks.size(); i++) {
                int its = blocks.get(i).level;
                if (its >= 1 && its <= level) places.add(i);
                if (its == level) same++;
            }
            if (same < 2) continue;
            if (all / places.size() >= WORDS_UNDER_HEADING) for (int i : places) starts.putIfAbsent(i, "");
            return;
        }
    }

    /** Lines with 1, 2, 3 are often only scenes, so this is for pages that must be cut anyway. */
    private static void addNumbers(List<Html.Block> blocks, TreeMap<Integer, String> starts) {
        int length = 0, next = 0;
        List<Integer> places = new ArrayList<>();
        for (int i = 0; i < blocks.size(); i++) {
            length += blocks.get(i).text.length();
            Matcher number = ONLY_NUMBER.matcher(blocks.get(i).text);
            if (!number.matches()) continue;
            int value = Integer.parseInt(number.group(1));
            if (places.isEmpty() || value == next) {
                places.add(i);
                next = value + 1;
            }
        }
        if (length > 2 * Library.EPISODE_CHARS && places.size() >= 3) {
            for (int i : places) starts.putIfAbsent(i, "");
        }
    }

    /** Cuts chapters that are much longer than an episode, between two paragraphs. */
    static List<Chapter> cutLong(List<Chapter> chapters) {
        List<Chapter> result = new ArrayList<>();
        for (Chapter chapter : chapters) {
            int length = chapter.length();
            if (length <= Library.EPISODE_CHARS * 1.4) {
                result.add(chapter);
                continue;
            }
            int parts = (int) Math.ceil((double) length / Library.EPISODE_CHARS), part = 1, used = 0;
            List<String> now = new ArrayList<>();
            for (String paragraph : chapter.paragraphs) {
                if (!now.isEmpty() && used >= (long) length * part / parts) {
                    result.add(new Chapter(partTitle(chapter.title, part++), now));
                    now = new ArrayList<>();
                }
                now.add(paragraph);
                used += paragraph.length();
            }
            result.add(new Chapter(partTitle(chapter.title, part), now));
        }
        return result;
    }

    private static String partTitle(String title, int part) {
        if (part == 1) return title;
        return title.isEmpty() ? "Part " + part : title.replaceAll("[\\s.:,]+$", "") + ", part " + part;
    }
}
