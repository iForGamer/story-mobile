package io.github.iforgamer.novelvoice.book;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.iforgamer.novelvoice.Samples;

public class BookFileTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test public void readsABackupWithBrokenPages() throws Exception {
        Map<String, Integer> novels = new LinkedHashMap<>();
        novels.put("Zeta", 2);
        novels.put("Alpha", 12);
        novels.put("Empty", 0);
        BookFile file = new BookFile(Samples.backup(folder.newFile(), novels, 90));
        List<BookFile.Found> found = file.contents();
        assertEquals(2, found.size());
        assertEquals("Alpha", found.get(0).title);
        assertEquals(12, found.get(0).chapters);
        List<Chapter> chapters = file.read(found.get(0), folder.getRoot());
        assertEquals(12, chapters.size());
        assertEquals("Chapter 1: Go", chapters.get(0).title);
        assertEquals("Chapter 12: Go", chapters.get(11).title);
        assertEquals(1, chapters.get(0).paragraphs.size()); // no notes, and the title only once
        assertTrue(chapters.get(0).paragraphs.get(0).startsWith("Text 1 & more word"));
    }

    @Test public void readsAnEpub() throws Exception {
        BookFile file = new BookFile(Samples.epub(folder.newFile()));
        BookFile.Found found = file.contents().get(0);
        assertEquals("My Novel", found.title);
        assertEquals(2, found.chapters); // not the cover, not the table of contents
        List<Chapter> chapters = file.read(found, folder.getRoot());
        assertEquals("Chapter 1", chapters.get(0).title);
        assertEquals("“Hi,” she said.", chapters.get(0).paragraphs.get(0));
        assertEquals("Chapter 2", chapters.get(1).title);
    }

    @Test public void explainsAWrongFile() throws Exception {
        File text = folder.newFile();
        Files.write(text.toPath(), "hello".getBytes());
        assertThrows(BookException.class, () -> new BookFile(text).contents());
        File nothing = Samples.backup(folder.newFile(), Map.of("Empty", 0), 90);
        assertTrue(assertThrows(BookException.class, () -> new BookFile(nothing).contents())
                .getMessage().contains("download them first"));
    }

    @Test public void htmlSurvivesMistakes() {
        assertEquals(List.of("one", "two", "5 < 6 and she said \"hi\" bold", "a & b &nosuch; c…"),
                Html.parse("<p title=\"a > b\">one</p><img alt=x\">two<p>5 < 6 and she said \"hi\" "
                        + "<b>bold</b></p><!-- <p>no</p> --><script>if (a<b) \"</p>\"</script>"
                        + "<p>a &amp; b &nosuch; c&hellip;</p><p").paragraphs);
    }

    @Test public void longTextsAreCutAfterASentence() {
        String sentence = "This is a sentence of forty letters now. ";
        List<String> pieces = TextSplitter.split(new Chapter("Chapter 1", new ArrayList<>(List.of(
                sentence.repeat(50).trim(), "* * *", "x".repeat(1500), "“End.”"))));
        assertEquals("Chapter 1.", pieces.get(0));
        StringBuilder all = new StringBuilder();
        for (String p : pieces) {
            assertTrue(p.length() <= TextSplitter.SIZE);
            all.append(p.replaceAll("\\s", ""));
        }
        assertEquals("Chapter1." + (sentence.repeat(50)).replace(" ", "") + "x".repeat(1500) + "“End.”", all.toString());
        assertTrue(pieces.get(1).endsWith("now."));
    }

    private static final String STORY = "word ".repeat(60).trim();

    private static String p(String text) {
        return "<p>" + text + "</p>";
    }

    private static List<String> titles(String page, Map<String, String> contents) {
        List<String> titles = new ArrayList<>();
        for (Html part : ChapterFinder.split(Html.parse(page), contents)) titles.add(part.heading);
        return titles;
    }

    @Test public void knowsAChapterTitle() {
        for (String yes : List.of("Chapter 5", "Chapter 12: The Rain", "CHAPTER ONE", "Part II", "Chapter 7 A New Day.",
                "[Chapter 3]", "Ch. 4 - Home", "Prologue", "Epilogue: Snow", "Side Story 2", "Volume 3 Chapter 2",
                "Chapter Twenty-One", "Author’s Note", "Chapter 5.5: Extra", "Part 1 “Hello”")) {
            assertTrue(yes, ChapterFinder.isTitle(yes));
        }
        for (String no : List.of("Part of me wanted to go", "Part one of the plan was done.", "Chapter", "Hello",
                "Chapter 5 was the one she liked", "Act like you know me", "Extra cheese, please",
                "The epilogue was sad.", "Prologue or not, he read it.", "Chapter 5: " + "long ".repeat(30))) {
            assertTrue(no, !ChapterFinder.isTitle(no));
        }
    }

    @Test public void findsChaptersInsideAPart() {
        String page = "<h1>Part One</h1>" + p("Chapter 1") + p(STORY) + p("<b>Chapter 2: Rain</b>") + p(STORY)
                + p("Chapter 3") + p("Chapter 3: Snow") + p(STORY);
        assertEquals(List.of("Part One, Chapter 1", "Chapter 2: Rain", "Chapter 3: Snow"), titles(page, Map.of()));
        // A contents list goes away, and a few words stay with the story.
        String contents = p("Chapter 1") + p("Chapter 2") + p("Chapter 3") + p("Chapter 4");
        List<Html> found = ChapterFinder.split(Html.parse(contents + p("Chapter 1") + p(STORY) + p("Chapter 2")
                + p("To be continued.")), Map.of());
        assertEquals(1, found.size());
        assertEquals(List.of(STORY, "Chapter 2", "To be continued."), found.get(0).paragraphs);
        assertEquals(0, ChapterFinder.split(Html.parse(contents), Map.of()).size());
    }

    @Test public void findsChaptersWithoutThatWord() {
        String longer = p("word ".repeat(400));
        String named = "<h2>Rain<br/>falls</h2>" + longer + "<h2>Snow</h2>" + longer + "<h2>Sun</h2>" + longer;
        assertEquals(List.of("Rain falls", "Snow", "Sun"), titles(named, Map.of()));
        assertEquals(1, titles("<h4>Rain</h4>" + p(STORY) + "<h4>Snow</h4>" + p(STORY), Map.of()).size()); // scenes
        String pointed = "<div id=\"a\">" + p(STORY) + "</div><a name='b'></a>" + p("<img src='t.png'/>") + p(STORY);
        Map<String, String> contents = new LinkedHashMap<>();
        contents.put("a", "The Fox");
        contents.put("b", "The Crow");
        assertEquals(List.of("The Fox", "The Crow"), titles(pointed, contents));
        String numbers = p("1") + p(STORY.repeat(90)) + p("2") + p(STORY.repeat(90)) + p("3") + p(STORY.repeat(90));
        assertEquals(List.of("1", "2", "3"), titles(numbers, Map.of()));
        assertEquals(1, titles(p("1") + p(STORY) + p("2") + p(STORY) + p("3") + p(STORY), Map.of()).size());
    }

    @Test public void readsAnEpubWithOnePageForEachPart() throws Exception {
        BookFile file = new BookFile(Samples.parts(folder.newFile()));
        BookFile.Found found = file.contents().get(0);
        List<Chapter> chapters = file.read(found, folder.getRoot());
        List<String> titles = new ArrayList<>();
        for (Chapter c : chapters) titles.add(c.title);
        assertEquals(List.of("The Fox", "The Crow", "A Picture Title", "Chapter 3", "Chapter 4"), titles);
        assertEquals(5, found.chapters);
        assertEquals(1, chapters.get(1).paragraphs.size());
    }

    @Test public void cutsAChapterThatIsTooLong() {
        List<String> paragraphs = new ArrayList<>();
        for (int i = 0; i < 1000; i++) paragraphs.add("p".repeat(99) + i);
        List<Chapter> cut = ChapterFinder.cutLong(List.of(new Chapter("Part 1", paragraphs)));
        assertEquals(4, cut.size());
        assertEquals("Part 1", cut.get(0).title);
        assertEquals("Part 1, part 4", cut.get(3).title);
        List<String> all = new ArrayList<>();
        for (Chapter c : cut) {
            assertTrue(c.length() < Library.EPISODE_CHARS);
            all.addAll(c.paragraphs);
        }
        assertEquals(paragraphs, all);
    }

    private static String voices(String text) {
        StringBuilder all = new StringBuilder();
        for (Dialogue.Run run : Dialogue.split(text)) all.append(run.spoken ? "[" + run.text + "]" : run.text).append('|');
        return all.toString();
    }

    @Test public void findsTheDialogue() {
        assertEquals("[\"Go,\"]|he said.|[\"Now.\"]|", voices("\"Go,\" he said. \"Now.\""));
        assertEquals("The so-called “genius” laughed.|", voices("The so-called “genius” laughed."));
        assertEquals("[“This goes on.\n“And ends.”]|He left.|", voices("“This goes on.\n“And ends.”\nHe left."));
        assertEquals("The box was 6\" wide.|", voices("The box was 6\" wide."));
        assertEquals("[“Yes”]|", voices("“Yes”"));
        assertEquals("[“Stop!” ...]|", voices("“Stop!” ..."));
    }

    @Test public void saysWordsAnotherWay() {
        Fixes fixes = new Fixes();
        fixes.words.put("Xu", "Shoo");
        fixes.words.put("Xu Yicheng", "Shoo Ee-chung");
        fixes.words.put("$5", "five $ and \\1");
        assertEquals("Shoo Ee-chung's friend, SHOO? Shoo. Xuan has five $ and \\1",
                fixes.say("Xu Yicheng's friend, SHOO? xu. Xuan has $5"));
    }

    private File zipOf(Map<String, File> epubs) throws Exception {
        Map<String, byte[]> files = new LinkedHashMap<>();
        for (Map.Entry<String, File> e : epubs.entrySet()) files.put(e.getKey(), java.nio.file.Files.readAllBytes(e.getValue().toPath()));
        files.put("__MACOSX/._Vol 1.epub", new byte[]{1, 2});
        files.put("read me.txt", new byte[]{1});
        files.put("damaged.epub", new byte[]{1, 2, 3});
        File zip = folder.newFile();
        java.nio.file.Files.write(zip.toPath(), Samples.zip(files));
        return zip;
    }

    @Test public void readsAZipWithSeveralEpubs() throws Exception {
        File epub = Samples.parts(folder.newFile()); // each one has the title "Parts" and 5 chapters
        Map<String, File> epubs = new LinkedHashMap<>();
        epubs.put("My series/Fox Vol 10.epub", epub);
        epubs.put("My series/Fox Vol 2.EPUB", epub);
        epubs.put("My series/Fox Vol 1.epub", epub);
        BookFile file = new BookFile(zipOf(epubs));
        List<BookFile.Found> found = file.contents();
        List<String> titles = new ArrayList<>();
        for (BookFile.Found f : found) titles.add(f.title);
        assertEquals(List.of("Fox Vol 1", "Fox Vol 2", "Fox Vol 10"), titles);
        assertEquals(5, file.read(found.get(1), folder.getRoot()).size());

        BookFile.Found all = BookFile.join(found);
        assertEquals("Fox", all.title);
        List<Chapter> chapters = file.read(all, folder.getRoot());
        assertEquals(15, chapters.size());
        assertEquals("Fox Vol 2, The Fox", chapters.get(5).title);
        assertEquals("The Crow", chapters.get(6).title);
        for (File left : folder.getRoot().listFiles()) assertTrue(left.getName(), !left.getName().startsWith("inside"));

        assertEquals(null, BookFile.join(found.subList(0, 1)));
        assertEquals("Rain and more", BookFile.join(List.of(new BookFile.Found("epub:a", "Rain", 1),
                new BookFile.Found("epub:b", "Snow", 1))).title);
        assertEquals("Re:Zero", BookFile.join(List.of(new BookFile.Found("epub:a", "Re:Zero, Vol. 1", 1),
                new BookFile.Found("epub:b", "Re:Zero, Vol. 12", 1))).title);
    }

    @Test public void theSearchQuestion() {
        String link = FindPrompt.write(" 【和白月光在一起后】 https://b23.tv/abc ");
        assertTrue(link.contains("和白月光在一起后") && link.contains("Open it if you can"));
        String file = FindPrompt.write("", true);
        assertTrue(file.contains("<clues>\nThe attached file: the video that tells the story, or a part of it.\n</clues>"));
        assertTrue(file.contains("up to 5 similar novels that I can read in English on WTR-LAB"));
        assertTrue(file.contains("Start with the attached file") && file.contains("How to search:"));
        String story = FindPrompt.write("A boy reborn in high school");
        assertTrue(!story.contains("The link goes to"));
        assertTrue(story.contains("<clues>\nA boy reborn in high school\n</clues>\n\nHow to search:\n1. "));
    }
}
