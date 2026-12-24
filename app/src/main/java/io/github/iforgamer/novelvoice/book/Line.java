package io.github.iforgamer.novelvoice.book;

import java.util.ArrayList;
import java.util.List;

/** A paragraph, and the second when the voice starts reading it. */
public final class Line {
    public final double start;
    public final String text;
    public final boolean title;

    public Line(double start, String text, boolean title) {
        this.start = start;
        this.text = text;
        this.title = title;
    }

    /**
     * Splits a recorded piece into its paragraphs. Inside a piece the times are a
     * guess from the length of the text, which is never far off in 45 seconds.
     */
    public static void addPiece(List<Line> lines, String piece, boolean title, double start, double seconds) {
        addPiece(lines, piece, title, start, seconds, false);
    }

    /** `continues`: it starts in the middle of the last paragraph, with another voice. */
    public static void addPiece(List<Line> lines, String piece, boolean title, double start, double seconds,
            boolean continues) {
        double each = seconds / Math.max(1, piece.length());
        int at = 0;
        for (String text : piece.split("\n")) {
            if (continues && at == 0 && !lines.isEmpty()) {
                Line last = lines.remove(lines.size() - 1);
                lines.add(new Line(last.start, last.text + " " + text, last.title));
            } else {
                lines.add(new Line(start + at * each, text, title));
            }
            at += text.length() + 1;
        }
    }

    /** For episodes made before version 1.2, which have no saved times. */
    public static List<Line> guess(List<Chapter> chapters, int seconds) {
        List<String> pieces = new ArrayList<>();
        List<Boolean> titles = new ArrayList<>();
        int length = 0;
        for (Chapter chapter : chapters) {
            boolean first = TextSplitter.hasWords(chapter.title);
            for (String piece : TextSplitter.split(chapter)) {
                pieces.add(piece);
                titles.add(first);
                first = false;
                length += piece.length();
            }
        }
        List<Line> lines = new ArrayList<>();
        double at = 0;
        for (int i = 0; i < pieces.size(); i++) {
            double part = (double) seconds * pieces.get(i).length() / length;
            addPiece(lines, pieces.get(i), titles.get(i), at, part);
            at += part;
        }
        return lines;
    }

    /** Only the titles: where the chapters of an episode start. */
    public static List<Line> chapters(List<Line> lines) {
        List<Line> chapters = new ArrayList<>();
        for (Line line : lines) {
            Line last = chapters.isEmpty() ? null : chapters.get(chapters.size() - 1);
            // A title can have two lines.
            if (line.title && (last == null || line.start - last.start > 4)) chapters.add(line);
        }
        return chapters;
    }

    /** The line that is read at this moment. */
    public static int at(List<Line> lines, double second) {
        int low = 0, high = lines.size() - 1;
        while (low < high) {
            int middle = (low + high + 1) / 2;
            if (lines.get(middle).start <= second + 0.15) low = middle;
            else high = middle - 1;
        }
        return low;
    }
}
