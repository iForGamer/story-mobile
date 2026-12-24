package io.github.iforgamer.novelvoice.audio;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;

import io.github.iforgamer.novelvoice.book.Chapter;
import io.github.iforgamer.novelvoice.book.Dialogue;
import io.github.iforgamer.novelvoice.book.Line;
import io.github.iforgamer.novelvoice.book.TextSplitter;

/**
 * Makes one audio file from the text of an episode.
 *
 * First it records every piece, then it joins them. The recordings stay until
 * the episode is finished, so after a stop or a crash it continues there.
 */
public class EpisodeMaker {
    private static final int GAP_MS = 380;
    private static final int SAME_PARAGRAPH_GAP_MS = 120;
    private static final int CHAPTER_GAP_MS = 1100;
    private static final int[] WAIT_SECONDS = {2, 6, 20, 60};
    /** Nobody speaks faster than this. A shorter recording lost its end. */
    private static final double MOST_CHARS_PER_SECOND = 60;

    public interface Voice {
        /** `dialogue`: a character speaks, which can have a voice of its own. */
        void save(String text, File file, boolean dialogue) throws IOException, InterruptedException;
    }

    public interface Progress {
        /** Called often. It throws InterruptedException when the user pressed Stop. */
        void at(int percent) throws InterruptedException;
    }

    private final Voice voice;
    private final String voiceKey;
    private final File folder;
    private final int speed;
    private String dialogueKey; // null: one voice for everything
    private UnaryOperator<String> say = UnaryOperator.identity();

    public EpisodeMaker(Voice voice, String voiceKey, int speed, File folder) {
        this.voice = voice;
        this.voiceKey = voiceKey;
        this.speed = speed;
        this.folder = folder;
    }

    /** Uses a second voice for what characters say. */
    public EpisodeMaker dialogue(String key) {
        dialogueKey = key;
        return this;
    }

    /** Changes only what is said. The text to read along stays as it is. */
    public EpisodeMaker say(UnaryOperator<String> change) {
        say = change;
        return this;
    }

    private static final class Piece {
        final File file;
        final String text;
        final String said;
        final boolean startsChapter, title, spoken, continues;

        Piece(File file, String text, String said, boolean startsChapter, boolean title,
                boolean spoken, boolean continues) {
            this.said = said;
            this.spoken = spoken;
            this.continues = continues;
            this.file = file;
            this.text = text;
            this.startsChapter = startsChapter;
            this.title = title;
        }
    }

    /** What was made: its length, and when each paragraph starts. */
    public static final class Made {
        public final int seconds;
        public final List<Line> lines;

        Made(int seconds, List<Line> lines) {
            this.seconds = seconds;
            this.lines = lines;
        }
    }

    public Made make(List<Chapter> chapters, File output, Progress progress)
            throws IOException, InterruptedException {
        List<Piece> pieces = new ArrayList<>();
        for (Chapter chapter : chapters) {
            boolean first = true;
            for (String text : TextSplitter.split(chapter)) {
                boolean title = first && TextSplitter.hasWords(chapter.title);
                if (dialogueKey == null || title) {
                    pieces.add(piece(text, first, title, false, false));
                } else {
                    boolean start = first;
                    for (Dialogue.Run run : Dialogue.split(text)) {
                        pieces.add(piece(run.text, start, false, run.spoken, run.continues));
                        start = false;
                    }
                }
                first = false;
            }
        }
        if (pieces.isEmpty()) throw new IOException("Everything in this episode is left out. Press Preview to choose what to read");
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("There is no space left");
        removeOthers(pieces);
        for (int i = 0; i < pieces.size(); i++) {
            progress.at(i * 95 / pieces.size());
            if (!pieces.get(i).file.isFile()) record(pieces.get(i), progress, i * 95 / pieces.size());
        }
        return join(pieces, output, progress);
    }

    private Piece piece(String text, boolean startsChapter, boolean title, boolean spoken, boolean continues) {
        String said = say.apply(text);
        return new Piece(new File(folder, name(said, spoken ? dialogueKey : voiceKey)), text, said,
                startsChapter, title, spoken, continues);
    }

    /** The name comes from the text and the voice, so a change records it again. */
    private static String name(String text, String voiceKey) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest((voiceKey + "|" + text).getBytes(StandardCharsets.UTF_8));
            StringBuilder name = new StringBuilder();
            for (int i = 0; i < 12; i++) name.append(String.format("%02x", hash[i]));
            return name + ".wav";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Old recordings from another episode or voice only fill the phone. */
    private void removeOthers(List<Piece> pieces) {
        Set<String> needed = new HashSet<>();
        for (Piece p : pieces) needed.add(p.file.getName());
        File[] files = folder.listFiles();
        if (files != null) for (File f : files) if (!needed.contains(f.getName())) f.delete();
    }

    private void record(Piece piece, Progress progress, int percent)
            throws IOException, InterruptedException {
        File partial = new File(folder, piece.file.getName() + ".new");
        for (int attempt = 0; ; attempt++) {
            try {
                partial.delete();
                voice.save(piece.said, partial, piece.spoken);
                double least = piece.said.length() / (MOST_CHARS_PER_SECOND * Math.max(1, speed / 100.0));
                if (Wav.read(partial).trimmed().seconds() < least) {
                    throw new IOException("The voice app returned no sound. Is it online?");
                }
                if (!partial.renameTo(piece.file)) throw new IOException("There is no space left");
                return;
            } catch (IOException e) {
                partial.delete();
                if (attempt == WAIT_SECONDS.length) throw e;
                for (int s = 0; s < WAIT_SECONDS[attempt]; s++) {
                    progress.at(percent); // Stop works while it waits
                    pause();
                }
            }
        }
    }

    void pause() throws InterruptedException {
        Thread.sleep(1000);
    }

    /** Where the sound goes. Tests use their own. */
    interface Output extends AutoCloseable {
        void write(short[] samples);
        void finish();
        int seconds();
        @Override void close();
    }

    Output open(File file, int rate, int channels) throws IOException {
        AacFile aac = new AacFile(file, rate, channels);
        return new Output() {
            @Override public void write(short[] samples) { aac.write(samples); }
            @Override public void finish() { aac.finish(); }
            @Override public int seconds() { return aac.seconds(); }
            @Override public void close() { aac.close(); }
        };
    }

    private Made join(List<Piece> pieces, File output, Progress progress)
            throws IOException, InterruptedException {
        Output out = null;
        int rate = 0, channels = 0;
        long samples = 0;
        List<Line> lines = new ArrayList<>();
        Loudness story = new Loudness(), dialogue = new Loudness(); // one voice can be louder than the other
        for (Piece p : pieces) {
            progress.at(95);
            (p.spoken ? dialogue : story).add(Wav.read(p.file));
        }
        double storyGain = story.gain(), dialogueGain = dialogue.gain();
        try {
            for (int i = 0; i < pieces.size(); i++) {
                progress.at(95 + i * 5 / pieces.size());
                Wav wav = Wav.read(pieces.get(i).file).trimmed();
                if (out == null) {
                    rate = wav.rate;
                    channels = wav.channels;
                    out = open(output, rate, channels);
                } else {
                    if (wav.rate != rate || wav.channels != channels) {
                        throw new IOException(dialogueKey == null ? "The voice changed in the middle. Make this episode again."
                                : "These two voices don't fit together. Choose another dialogue voice.");
                    }
                    short[] gap = Wav.silence(rate, channels,
                            pieces.get(i).startsChapter ? CHAPTER_GAP_MS
                                    : pieces.get(i).continues ? SAME_PARAGRAPH_GAP_MS : GAP_MS);
                    out.write(gap);
                    samples += gap.length;
                }
                Line.addPiece(lines, pieces.get(i).text, pieces.get(i).title,
                        samples / (double) channels / rate, wav.seconds(), pieces.get(i).continues);
                Loudness.apply(wav, pieces.get(i).spoken ? dialogueGain : storyGain);
                out.write(wav.samples);
                samples += wav.samples.length;
            }
            out.finish();
            int seconds = out.seconds();
            for (Piece p : pieces) p.file.delete();
            return new Made(seconds, lines);
        } catch (IllegalStateException | IllegalArgumentException e) { // from Android's encoder
            throw new IOException("The audio file couldn't be written", e);
        } finally {
            if (out != null) out.close();
        }
    }
}
