package io.github.iforgamer.novelvoice.book;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What you changed in one novel: how words are said, and lines that are never read. */
public final class Fixes {
    /** The written word, and what the voice says instead. */
    public final Map<String, String> words = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    /** Lines to leave out of every chapter. Numbers in them can be different. */
    public final List<String> lines = new ArrayList<>();

    /** Writes the words the way the voice should say them. */
    public String say(String text) {
        if (words.isEmpty()) return text;
        List<String> longest = new ArrayList<>(words.keySet()); // "Xu Yicheng" before "Xu"
        longest.sort((a, b) -> b.length() - a.length());
        StringBuilder any = new StringBuilder();
        for (String word : longest) any.append(any.length() == 0 ? "" : "|").append(Pattern.quote(word));
        Matcher matcher = Pattern.compile("(?<![\\p{L}\\p{N}])(?:" + any + ")(?![\\p{L}\\p{N}])",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(text);
        StringBuffer said = new StringBuffer();
        while (matcher.find()) {
            String now = words.get(matcher.group());
            matcher.appendReplacement(said, Matcher.quoteReplacement(now == null ? matcher.group() : now));
        }
        return matcher.appendTail(said).toString();
    }

    /** Returns the rule that leaves this line out, or null. */
    public String ruleFor(String line) {
        if (lines.isEmpty()) return null;
        String shape = Cleaner.shape(line.trim());
        for (String rule : lines) if (Cleaner.shape(rule.trim()).equals(shape)) return rule;
        return null;
    }
}
