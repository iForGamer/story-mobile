package io.github.iforgamer.novelvoice.book;

import java.util.ArrayList;
import java.util.List;

/** Tells the words a character says from the story around them, by the quotation marks. */
public final class Dialogue {
    /** Text for one voice. It can have several paragraphs. */
    public static final class Run {
        public final String text;
        public final boolean spoken;
        /** It starts in the middle of a paragraph: "Go," | she said. */
        public final boolean continues;

        Run(String text, boolean spoken, boolean continues) {
            this.text = text;
            this.spoken = spoken;
            this.continues = continues;
        }
    }

    private Dialogue() {}

    public static List<Run> split(String text) {
        List<Run> runs = new ArrayList<>();
        for (String paragraph : text.split("\n")) {
            boolean first = true;
            for (Run part : parts(paragraph)) {
                Run last = runs.isEmpty() ? null : runs.get(runs.size() - 1);
                boolean join = last != null && (last.spoken == part.spoken || !TextSplitter.hasWords(part.text));
                if (join) {
                    runs.set(runs.size() - 1, new Run(last.text + (first ? "\n" : " ") + part.text,
                            last.spoken, last.continues));
                } else {
                    runs.add(new Run(part.text, part.spoken, !first));
                }
                first = false;
            }
        }
        return runs;
    }

    /** One paragraph. A quotation without an end goes on in the next paragraph. */
    private static List<Run> parts(String paragraph) {
        List<Run> parts = new ArrayList<>();
        int from = 0, open = -1;
        for (int i = 0; i < paragraph.length(); i++) {
            char c = paragraph.charAt(i);
            if (open < 0 && (c == '“' || c == '"' || c == '「')) {
                open = i;
            } else if (open >= 0 && (c == '”' || c == '"' || c == '」')) {
                if (isSpeech(paragraph, open, i)) {
                    add(parts, paragraph.substring(from, open), false);
                    add(parts, paragraph.substring(open, i + 1), true);
                    from = i + 1;
                }
                open = -1;
            }
        }
        boolean rest = open >= 0 && open == from && paragraph.substring(0, open).trim().isEmpty();
        add(parts, paragraph.substring(from), rest);
        return parts;
    }

    /** A so-called “genius” isn't speech. Speech ends with a sign: “Go,” or “Go!” */
    private static boolean isSpeech(String paragraph, int open, int close) {
        if (close == open + 1) return false;
        boolean alone = paragraph.substring(0, open).trim().isEmpty() && paragraph.substring(close + 1).trim().isEmpty();
        return alone || ".,!?…—–-~".indexOf(paragraph.charAt(close - 1)) >= 0;
    }

    private static void add(List<Run> parts, String text, boolean spoken) {
        if (!text.trim().isEmpty()) parts.add(new Run(text.trim(), spoken, false));
    }
}
