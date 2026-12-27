package io.github.iforgamer.novelvoice.book;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Writes a question for an AI app that can search the web, to find a novel. */
public final class FindPrompt {
    private static final Pattern LINK = Pattern.compile("https?://\\S+");
    /** The laptop app uses the same steps: finder.py. */
    private static final String STEPS = ""
            + "How to search:\n"
            + "1. Write a two-sentence synopsis first: who the leads are, their relationship, and what starts the story. Leave out what the clues don't say.\n"
            + "2. Search for the plot in Chinese, in the words that Chinese novel sites use in titles and tags, together with the leads' names. Video titles are often invented to get clicks, so don't trust them.\n"
            + "3. Names are often misheard. Try other Chinese characters that sound the same.\n"
            + "4. If the clues have Chinese sentences from the story, use them: these videos usually read the novel word for word. Take three unusual sentences without names, and search for each one in quotation marks.\n"
            + "5. Look for people who asked for the title of this video or story (求书名, 小说名), and for the same story under other video titles. Comments often name the novel.\n"
            + "6. Look on Fanqie (番茄小说), Qidian (起点), Faloo (飞卢), Ciweimao (刺猬猫) and Qimao (七猫), then on WTR-LAB (wtr-lab.com) and NovelUpdates. If WTR-LAB doesn't show the title, open its page for the author: https://wtr-lab.com/en/author/ followed by the Chinese name.\n"
            + "7. Check each candidate before you name it: open its page, and the first chapter if you can. Compare the leads' names and the opening scene with the clues.\n"
            + "\n"
            + "Answer with up to 3 candidates, the best one first. For each one:\n"
            + "- Chinese title, author, and a link to a page that you opened\n"
            + "- Match: certain, likely or weak\n"
            + "- What fits, and what doesn't fit\n"
            + "\n"
            + "Then, for the best one: how many chapters it has in Chinese, if it is finished, and each English version with its link and number of chapters. If you can't find a number, say so and don't guess.\n"
            + "\n"
            + "If nothing fits well, say so. Don't fill the list with weak guesses. Ask me up to 3 questions about the story that would help you most.\n"
            + "\n"
            + "Always end with up to 5 similar novels that I can read in English on WTR-LAB, also when you found the right one. Similar means the same kind of leads, relationship and mood, not only the same genre. Put finished novels first. For each one: the title, the link, the number of chapters, if it is finished, and one sentence about why it is similar. Open each page before you list it. If you can't open a page, say that you didn't check it.\n"
            + "\n"
            + "If I answer \"not this one\", never suggest it again. Go back to steps 3 to 5 with other names and other words.";

    private FindPrompt() {}

    /** The text can be a link, a title, what you remember, or what a video app shares. */
    public static String write(String about) {
        return write(about, false);
    }

    /** `attached`: the video, a recording or pictures of it go with the question. */
    public static String write(String about, boolean attached) {
        about = about.trim();
        if (attached) {
            about = ("The attached file: the video that tells the story, or a part of it.\n" + about).trim();
        }
        Matcher link = LINK.matcher(about);
        String video = link.find()
                ? "The link goes to a video that tells the story. Open it if you can, and use its title, description, "
                + "comments and subtitles. If you can't open it, say so, and use the other clues.\n\n"
                : "";
        return "Find the written Chinese web novel behind these clues, and find out if I can read it in English. "
                + "Search the web for every step. Don't answer from memory.\n\n"
                + "<clues>\n" + about + "\n</clues>\n\n"
                + (attached ? "Start with the attached file. Write down the first Chinese sentences exactly as they are "
                + "spoken or shown in the subtitles, before you search. They are the best clue. If you can't hear or "
                + "read the file, say so.\n\n" : "") + video + STEPS;
    }
}
