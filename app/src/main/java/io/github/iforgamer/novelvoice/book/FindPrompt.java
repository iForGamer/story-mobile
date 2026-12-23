package io.github.iforgamer.novelvoice.book;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Writes a question for an AI app that can search the web, to find a novel. */
public final class FindPrompt {
    private static final Pattern LINK = Pattern.compile("https?://\\S+");

    private FindPrompt() {}

    /** The text can be a link, a title, what you remember, or what a video app shares. */
    public static String write(String about) {
        about = about.trim();
        Matcher link = LINK.matcher(about);
        String video = link.find()
                ? "\n\nThe link goes to a video that tells the story. Open it if you can, and use its title, "
                + "description and subtitles. If you can't open it, say so, and use the words around the link."
                : "";
        return "Search the web for the written Chinese web novel behind this. Don't answer from memory.\n\n"
                + about + video + "\n\n"
                + "Video titles are often changed and names can be misspelled, so match the plot: who the leads "
                + "are, their relationship, and what starts the story. First write a two-sentence synopsis. Then "
                + "try several searches in Chinese and in English.\n\n"
                + "Search WTR-LAB (wtr-lab.com) first, then NovelUpdates and Chinese novel sites. If WTR-LAB "
                + "doesn't show the title, find the author's Chinese name and open the author's page there: "
                + "https://wtr-lab.com/en/author/ followed by the name.\n\n"
                + "Give me up to 3 possible matches with a link, the Chinese title, the author, and what fits or "
                + "doesn't fit. Say so if none of them fits well.\n\n"
                + "For the best match, find out if I can read all of it in English: the number of chapters in "
                + "Chinese and if it is finished, and for each English version its link and its number of "
                + "chapters. If you can't find a number, say so and don't guess.";
    }
}
