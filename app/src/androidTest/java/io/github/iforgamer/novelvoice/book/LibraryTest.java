package io.github.iforgamer.novelvoice.book;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.ArrayList;
import java.util.List;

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
}
