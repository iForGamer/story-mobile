package io.github.iforgamer.novelvoice.book;

/** A problem the reader can fix. The message is shown as it is. */
public class BookException extends Exception {
    public BookException(String message) {
        super(message);
    }
}
