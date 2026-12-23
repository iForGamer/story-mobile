package io.github.iforgamer.novelvoice.book;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Gets the paragraphs and the first heading out of a page.
 *
 * It never refuses a page. LNReader's own export stops at the first mistake in
 * the HTML, and that is why this app exists.
 */
final class Html {
    private static final Set<String> BLOCKS = Set.of("p", "div", "br", "li", "h1", "h2", "h3",
            "h4", "h5", "h6", "section", "blockquote", "tr", "body", "hr");
    private static final Set<String> INSIDE_HEADING = Set.of("br", "div", "section");
    private static final int LONGEST_HEADING = 200;
    private static final Pattern ANCHOR = Pattern.compile("\\b(?:id|name)\\s*=\\s*[\"']?([^\"'\\s>]+)");
    private static final Set<String> HIDDEN = Set.of("script", "style", "head");
    private static final Map<String, String> ENTITIES = new HashMap<>();

    static {
        String[] pairs = {"amp", "&", "lt", "<", "gt", ">", "quot", "\"", "apos", "'", "nbsp", " ",
                "hellip", "…", "mdash", "—", "ndash", "–", "lsquo", "‘", "rsquo", "’",
                "ldquo", "“", "rdquo", "”", "eacute", "é", "middot", "·", "shy", "", "zwnj", ""};
        for (int i = 0; i < pairs.length; i += 2) ENTITIES.put(pairs[i], pairs[i + 1]);
    }

    /** A piece of text. The level is 1 to 6 for a heading, and 0 for a paragraph. */
    static final class Block {
        final String text;
        final int level;

        Block(String text, int level) {
            this.text = text;
            this.level = level;
        }
    }

    final List<Block> blocks = new ArrayList<>();
    /** Names inside the page, and the block that each one points to. */
    final Map<String, Integer> anchors = new HashMap<>();
    /** The blocks again: the first big heading, and everything else. */
    final List<String> paragraphs = new ArrayList<>();
    String heading = "";

    private final StringBuilder now = new StringBuilder();
    private int level;

    static Html parse(String page) {
        Html html = new Html();
        html.read(page);
        html.endBlock();
        html.sort();
        return html;
    }

    /** A part of a page, with a known title. */
    static Html of(String heading, List<Block> blocks) {
        Html html = new Html();
        html.heading = heading;
        html.blocks.addAll(blocks);
        for (Block b : blocks) html.paragraphs.add(b.text);
        return html;
    }

    private void sort() {
        for (Block b : blocks) {
            if (heading.isEmpty() && b.level >= 1 && b.level <= 3) heading = b.text;
            else paragraphs.add(b.text);
        }
    }

    private void read(String page) {
        int at = 0;
        while (at < page.length()) {
            int open = page.indexOf('<', at);
            if (open < 0) open = page.length();
            now.append(page, at, open);
            if (open == page.length()) return;
            at = open;
            if (page.startsWith("<!--", at)) {
                int end = page.indexOf("-->", at + 4);
                at = end < 0 ? page.length() : end + 3;
                continue;
            }
            char next = at + 1 < page.length() ? page.charAt(at + 1) : ' ';
            boolean closing = next == '/';
            int nameStart = at + (closing ? 2 : 1);
            int nameEnd = nameStart;
            while (nameEnd < page.length() && Character.isLetterOrDigit(page.charAt(nameEnd))) nameEnd++;
            if (nameEnd == nameStart && next != '!' && next != '?' && !closing) {
                now.append('<'); // "5 < 6" is text, not a tag
                at++;
                continue;
            }
            String name = page.substring(nameStart, nameEnd).toLowerCase(Locale.ROOT);
            at = tagEnd(page, nameEnd);
            if (!closing) {
                Matcher anchor = ANCHOR.matcher(page).region(nameEnd, at);
                while (anchor.find()) anchors.putIfAbsent(anchor.group(1), blocks.size());
            }
            boolean empty = at >= 2 && page.charAt(at - 2) == '/';
            if (HIDDEN.contains(name) && !closing && !empty) {
                int end = indexOfClosing(page, name, at);
                at = end < 0 ? page.length() : tagEnd(page, end + 2);
            } else if (BLOCKS.contains(name)) {
                boolean isHeading = name.length() == 2 && name.charAt(0) == 'h' && name.charAt(1) != 'r';
                if (level > 0 && !isHeading && INSIDE_HEADING.contains(name) && now.length() < LONGEST_HEADING) {
                    now.append(' '); // "Chapter 1<br>The start" is one heading
                    continue;
                }
                endBlock();
                level = isHeading && !closing ? name.charAt(1) - '0' : 0;
            }
        }
    }

    private static int indexOfClosing(String page, String name, int from) {
        for (int i = page.indexOf("</", from); i >= 0; i = page.indexOf("</", i + 2)) {
            if (page.regionMatches(true, i + 2, name, 0, name.length())) return i;
        }
        return -1;
    }

    /**
     * Returns where the text continues after a tag.
     *
     * A correct attribute may contain ">". When a quotation mark is missing or
     * doubled, the attributes make no sense, so the tag ends at the next ">".
     */
    private static int tagEnd(String page, int from) {
        int simple = page.indexOf('>', from);
        if (simple < 0) return page.length();
        int i = from;
        while (i < page.length()) {
            char c = page.charAt(i);
            if (c == '>') return i + 1;
            if (c == '"' || c == '\'') {
                boolean value = previous(page, i) == '=';
                int end = page.indexOf(c, i + 1);
                char after = end < 0 || end + 1 >= page.length() ? 0 : page.charAt(end + 1);
                if (!value || !(Character.isWhitespace(after) || after == '>' || after == '/')) {
                    return simple + 1;
                }
                i = end;
            } else if (c == '<') {
                return simple + 1;
            }
            i++;
        }
        return simple + 1;
    }

    private static char previous(String page, int i) {
        do i--; while (i > 0 && Character.isWhitespace(page.charAt(i)));
        return page.charAt(i);
    }

    private void endBlock() {
        String text = clean(now.toString());
        now.setLength(0);
        if (text.isEmpty()) return;
        blocks.add(new Block(text, level));
    }

    private static String clean(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            int end = c == '&' ? text.indexOf(';', i) : -1;
            String value = end > i && end - i < 12 ? entity(text.substring(i + 1, end)) : null;
            if (value != null) {
                out.append(value);
                i = end;
            } else {
                out.append(c);
            }
        }
        return out.toString().replaceAll("[\\s\\u00a0\\u200b\\ufeff]+", " ").trim();
    }

    private static String entity(String name) {
        if (!name.startsWith("#")) return ENTITIES.get(name);
        try {
            boolean hex = name.length() > 1 && Character.toLowerCase(name.charAt(1)) == 'x';
            int code = hex ? Integer.parseInt(name.substring(2), 16) : Integer.parseInt(name.substring(1));
            return new String(Character.toChars(code));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
