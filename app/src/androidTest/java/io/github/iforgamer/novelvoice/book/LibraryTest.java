package io.github.iforgamer.novelvoice.book;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import io.github.iforgamer.novelvoice.book.Library.Book;
import io.github.iforgamer.novelvoice.book.Library.State;

public class LibraryTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private Library library;

    @Before public void open() {
        library = new Library(folder.getRoot());
    }

    private static List<Chapter> chapters(int count, int size) {
        List<Chapter> chapters = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            chapters.add(new Chapter("Chapter " + i, new ArrayList<>(List.of("a".repeat(size)))));
        }
        return chapters;
    }

    @Test public void fillsEpisodesWithWholeChapters() throws Exception {
        Book book = library.add("One", chapters(10, 8000));
        assertEquals(3, book.episodes.size());
        assertEquals("Chapters 1–4", book.episodes.get(0).chapters());
        assertEquals("Chapters 9–10", book.episodes.get(2).chapters());
        assertEquals(4, library.text(book.id, 1).size());
        assertEquals("Chapter 9", library.text(book.id, 3).get(0).title);
        assertEquals("Chapter 1", library.add("Long", chapters(2, 90_000)).episodes.get(0).chapters());
    }

    @Test public void newChaptersContinueTheNovel() throws Exception {
        library.add("One", chapters(5, 8000));
        assertEquals(2, library.add("One", chapters(5, 8000)).episodes.size());
        assertEquals(2, library.add("One", chapters(3, 8000)).episodes.size()); // an old backup
        Book book = library.add("One", chapters(7, 8000));
        assertEquals("Chapters 6–7", book.episodes.get(2).chapters());
        assertEquals(1, library.books().size());
    }

    @Test public void queueAndStop() throws Exception {
        String id = library.add("One", chapters(12, 8000)).id;
        library.queue(id, List.of(1, 2));
        assertEquals(1, library.next().episode.number);
        assertTrue(library.update(id, 1, e -> e.state = State.WORKING));
        assertEquals(1, library.next().episode.number); // continues after a crash
        assertTrue(library.update(id, 1, e -> { e.state = State.DONE; e.audio = "x"; }));
        assertEquals(2, library.next().episode.number);
        library.stopAll();
        assertNull(library.next());
        assertFalse(library.update(id, 2, e -> e.state = State.DONE)); // too late
        assertEquals(State.DONE, library.book(id).episode(1).state);
        assertEquals(State.NEW, library.book(id).episode(2).state);
        library.delete(id);
        assertTrue(library.books().isEmpty());
    }

    @Test public void theTextFollowsTheVoice() throws Exception {
        List<Line> lines = new ArrayList<>();
        Line.addPiece(lines, "Chapter 1.", true, 0, 1);
        Line.addPiece(lines, "aaaa\nbbbbb", false, 2, 10);
        assertEquals(3, lines.size());
        assertEquals(7, lines.get(2).start, 0.01);
        assertEquals(0, Line.at(lines, 0));
        assertEquals(0, Line.at(lines, 1.5));
        assertEquals(1, Line.at(lines, 6));
        assertEquals(2, Line.at(lines, 99));

        Book book = library.add("One", chapters(4, 8000));
        Library.Episode episode = book.episode(1);
        episode.seconds = 1800;
        List<Line> guessed = library.lines(book.id, episode); // made by an older version
        assertEquals("Chapter 1.", guessed.get(0).text);
        assertEquals(450, guessed.stream().filter(l -> l.text.equals("Chapter 2.")).findFirst().get().start, 5);
        library.saveLines(book.id, 1, lines);
        assertEquals("bbbbb", library.lines(book.id, episode).get(2).text);
    }

    @Test public void remembersWhereYouStopped() throws Exception {
        String id = library.add("One", chapters(4, 8000)).id;
        library.listened(id, 1, 754, false);
        assertEquals(754, library.book(id).episode(1).position);
        library.listened(id, 1, 0, true);
        library.listened(id, 1, 20, false);
        assertTrue(library.book(id).episode(1).heard);
        library.listened("gone", 1, 5, false); // deleted while it played
    }

    @Test public void leavesOutWhatYouChose() throws Exception {
        List<Chapter> chapters = chapters(2, 8000);
        chapters.add(new Chapter("Three", new ArrayList<>(List.of("Picture 1", "The story goes on.", "Credits"))));
        String id = library.add("One", chapters).id;
        assertEquals(3, library.spoken(id, 1).size());
        library.leaveOut(id, 1, 0, true, Set.of());
        library.leaveOut(id, 1, 2, false, Set.of(Chapter.TITLE, 0, 2));

        library = new Library(folder.getRoot()); // it is on the disk
        List<Chapter> spoken = library.spoken(id, 1);
        assertEquals(2, spoken.size());
        assertEquals("Chapter 2", spoken.get(0).title);
        assertEquals("", spoken.get(1).title);
        assertEquals(List.of("The story goes on."), spoken.get(1).paragraphs);
        assertEquals(List.of("The story goes on."), TextSplitter.split(spoken.get(1)));

        List<Chapter> all = library.text(id, 1); // the preview still shows everything
        assertTrue(all.get(0).skip);
        assertEquals(3, all.get(2).paragraphs.size());
        assertEquals(7, all.get(2).words());
        all.get(2).leftOut.clear();
        library.leaveOut(id, 1, 2, false, all.get(2).leftOut);
        assertEquals("Three", library.spoken(id, 1).get(1).title);
        library.add("One", chapters(5, 8000)); // new chapters keep your choices
        assertTrue(library.text(id, 1).get(0).skip);
    }

    @Test public void fixesAreKeptForEveryChapter() throws Exception {
        List<Chapter> chapters = new ArrayList<>();
        for (int i = 1; i <= 3; i++) {
            chapters.add(new Chapter("Chapter " + i, new ArrayList<>(List.of("Read page " + i + " on my site!", "Story " + i))));
        }
        String id = library.add("One", chapters).id;
        Fixes fixes = library.fixes(id);
        fixes.lines.add("Read page 1 on my site!");
        fixes.words.put("Xu", "Shoo");
        library.saveFixes(id, fixes);
        library = new Library(folder.getRoot());
        for (Chapter c : library.spoken(id, 1)) assertEquals(1, c.paragraphs.size());
        assertEquals("Shoo", library.fixes(id).say("Xu"));
        library.delete(id);
        assertTrue(library.fixes(id).words.isEmpty());
    }

    @Test public void forgetsAudio() throws Exception {
        String id = library.add("One", chapters(2, 8000)).id;
        library.queue(id, List.of(1));
        library.update(id, 1, e -> { e.state = State.DONE; e.audio = "content://1"; });
        library.queue(id, List.of(1)); // it is made again, so the file is still needed
        assertEquals("", library.forgetAudio(id, 1));
        library.cancel(id, 1);
        assertEquals(State.DONE, library.book(id).episode(1).state);
        library.listened(id, 1, 0, true);
        assertEquals("content://1", library.forgetAudio(id, 1));
        assertEquals(State.NEW, library.book(id).episode(1).state);
        assertTrue(library.book(id).episode(1).heard);
        assertEquals("", library.forgetAudio(id, 1));
    }

    private File backup() throws Exception {
        File file = folder.newFile();
        try (ZipOutputStream zip = new ZipOutputStream(new java.io.FileOutputStream(file))) {
            library.backup(zip);
        }
        return file;
    }

    @Test public void backsUpAndRestores() throws Exception {
        String id = library.add("One", chapters(3, 30000)).id, other = library.add("Two", chapters(1, 9000)).id;
        library.queue(id, List.of(1, 2, 3));
        library.update(id, 1, e -> { e.state = State.DONE; e.audio = "old://1"; e.seconds = 1800; });
        library.saveLines(id, 1, List.of(new Line(0, "Backup", false)));
        library.listened(id, 1, 700, false);
        library.addPlace(id, 1, 700, true, 5);
        Fixes fixes = new Fixes();
        fixes.words.put("Xu", "Shoo");
        library.saveFixes(id, fixes);
        File file = backup();

        // On another phone, where a folder has the audio of episode 1.
        library = new Library(folder.newFolder());
        try (ZipFile zip = new ZipFile(file)) {
            assertEquals(2, library.restore(zip, (novel, e) -> novel.equals("One") && e.number == 1 ? "new://1" : ""));
        }
        Library.Episode first = library.book(id).episode(1);
        assertEquals("new://1", first.audio);
        assertEquals(State.DONE, first.state);
        assertEquals(700, first.position);
        assertEquals(State.NEW, library.book(id).episode(2).state); // it was waiting
        assertEquals("Shoo", library.fixes(id).say("Xu"));
        assertEquals("Backup", library.places(id).get(0).text);
        assertEquals(1, library.text(other, 1).size());

        // Audio that is here already stays, with its own times.
        library.queue(id, List.of(1));
        library.update(id, 1, e -> { e.state = State.DONE; e.audio = "mine://1"; e.seconds = 1500; });
        library.saveLines(id, 1, List.of(new Line(0, "Mine", false)));
        try (ZipFile zip = new ZipFile(file)) {
            library.restore(zip, (novel, e) -> "");
        }
        assertEquals("mine://1", library.book(id).episode(1).audio);
        assertEquals(1500, library.book(id).episode(1).seconds);
        assertEquals("Mine", library.lines(id, library.book(id).episode(1)).get(0).text);
    }

    @Test public void aBackupCannotWriteElsewhere() throws Exception {
        java.util.Map<String, byte[]> files = new java.util.LinkedHashMap<>();
        for (String name : List.of("books/../../evil.json", "books/0123456789abcdef/../x.json", "evil.json",
                "books/0123456789abcdef/evil.txt", "/books/0123456789abcdef/book.json")) files.put(name, new byte[]{'{', '}'});
        File file = folder.newFile();
        java.nio.file.Files.write(file.toPath(), io.github.iforgamer.novelvoice.Samples.zip(files));
        File books = folder.newFolder();
        try (ZipFile zip = new ZipFile(file)) {
            assertEquals(0, new Library(books).restore(zip, (novel, e) -> ""));
        }
        assertEquals(0, books.list().length);
    }

    @Test public void findsAudioLater() throws Exception {
        String id = library.add("One", chapters(3, 30000)).id;
        library.queue(id, List.of(1));
        library.update(id, 1, e -> { e.state = State.NEW; e.seconds = 1800; e.position = 60; }); // from a backup
        assertEquals(1, library.findAudio((novel, e) -> "found://" + e.number)); // the others were never made
        assertEquals("found://1", library.book(id).episode(1).audio);
        assertEquals(60, library.book(id).episode(1).position);
        assertEquals(0, library.findAudio((novel, e) -> "found://" + e.number));
    }

    @Test public void remembersPlaces() throws Exception {
        String id = library.add("One", chapters(2, 8000)).id;
        library.saveLines(id, 1, List.of(new Line(0, "Rain", true), new Line(100, "Snow", false)));
        library.addPlace(id, 1, 120, true, 1);
        for (int i = 1; i <= 15; i++) library.addPlace(id, 1, i * 60, false, i + 1);
        library.addPlace(id, 1, 910, false, 99); // near the last one, so it takes its place
        List<Place> places = library.places(id);
        assertEquals(11, places.size()); // 10 and the bookmark
        assertEquals(910, places.get(0).second);
        assertEquals("Snow", places.get(0).text);
        assertTrue(places.get(10).bookmark);
        library.removePlace(id, places.get(10));
        assertEquals(10, library.places(id).size());
        library.addPlace("gone", 1, 5, true, 1);
    }

    @Test public void searchesTextAndAudio() throws Exception {
        List<Chapter> chapters = new ArrayList<>(List.of(
                new Chapter("Rain", new ArrayList<>(List.of("“Don’t go,” she said.", "XU left. " + "a ".repeat(15000)))),
                new Chapter("Two", new ArrayList<>(List.of("Then Xu came back. " + "a ".repeat(15000))))));
        Book book = library.add("One", chapters);
        assertEquals(1, library.search(book.id, book.episode(1), "don't GO,\" she").size());
        Library.Hit title = library.search(book.id, book.episode(1), "rain").get(0);
        assertEquals(Chapter.TITLE, title.paragraph);
        Library.Hit hit = library.search(book.id, book.episode(1), " xu ").get(0);
        assertEquals(1, hit.paragraph);
        assertEquals(-1, hit.second);
        assertEquals(1, library.search(book.id, book.episode(2), "xu").size());
        library.queue(book.id, List.of(1));
        library.update(book.id, 1, e -> { e.state = State.DONE; e.audio = "x"; });
        library.saveLines(book.id, 1, List.of(new Line(0, "Rain", true), new Line(42.7, "XU left.", false)));
        assertEquals(42, library.search(book.id, library.book(book.id).episode(1), "xu").get(0).second);
        assertEquals(0, library.search(book.id, book.episode(1), "  ").size());
    }
}
