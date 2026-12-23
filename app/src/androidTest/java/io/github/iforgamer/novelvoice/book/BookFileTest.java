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

    @Test public void theSearchQuestion() {
        String link = FindPrompt.write(" 【和白月光在一起后】 https://b23.tv/abc ");
        assertTrue(link.contains("和白月光在一起后") && link.contains("Open it if you can"));
        assertTrue(!FindPrompt.write("A boy reborn in high school").contains("The link goes to"));
    }
}
