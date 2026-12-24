package io.github.iforgamer.novelvoice.audio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import io.github.iforgamer.novelvoice.Samples;
import io.github.iforgamer.novelvoice.book.Chapter;
import io.github.iforgamer.novelvoice.book.Line;

public class EpisodeMakerTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    private final List<Chapter> chapters = List.of(
            new Chapter("Chapter 1", List.of("One. ".repeat(100), "Two. ".repeat(100))),
            new Chapter("Chapter 2", List.of("Three.")));
    private final List<String> recorded = new ArrayList<>();
    private int problems = 0;

    /** Counts the sound instead of writing a real file. */
    private final class TestMaker extends EpisodeMaker {
        long samples;
        boolean finished;

        TestMaker(String voice) {
            super((text, file, dialogue) -> {
                if (problems-- > 0) throw new IOException("no internet");
                recorded.add((dialogue ? "D: " : "") + text);
                Samples.wav(file, 24000, 0.5, text.length() / 20.0);
            }, voice, 100, new File(folder.getRoot(), "pieces"));
        }

        @Override void pause() {}

        @Override Output open(File file, int rate, int channels) {
            assertEquals(24000, rate);
            return new Output() {
                @Override public void write(short[] sound) { samples += sound.length; }
                @Override public void finish() { finished = true; }
                @Override public int seconds() { return (int) (samples / 24000); }
                @Override public void close() {}
            };
        }
    }

    @Test public void joinsPiecesWithTheSameGaps() throws Exception {
        TestMaker maker = new TestMaker("andrew");
        List<Line> lines = maker.make(chapters, folder.newFile(), percent -> {}).lines;
        assertTrue(maker.finished);
        assertEquals("Chapter 1.", lines.get(0).text);
        assertTrue(lines.get(0).title && !lines.get(1).title);
        assertEquals(0, lines.get(0).start, 0);
        assertEquals(10 / 20.0 + 0.06 + 0.38, lines.get(1).start, 0.02); // after the title and the gap
        Line last = lines.get(lines.size() - 1);
        assertEquals("Three.", last.text);
        assertEquals(maker.samples / 24000.0 - 6 / 20.0 - 0.06, last.start, 0.05);
        assertEquals("Chapter 1.", recorded.get(0));
        double sound = 0;
        for (String text : recorded) sound += text.length() / 20.0 + 0.06; // and a small margin
        // The voice's own half seconds are gone. Between chapters the gap is longer.
        double gaps = (recorded.size() - 2) * 0.38 + 1.1;
        assertEquals(sound + gaps, maker.samples / 24000.0, 0.05);
        assertEquals(0, new File(folder.getRoot(), "pieces").listFiles().length);
    }

    @Test public void triesAgainAndThenGivesUp() throws Exception {
        problems = 3;
        new TestMaker("andrew").make(chapters, folder.newFile(), percent -> {});
        problems = 100;
        assertEquals("no internet", assertThrows(IOException.class, () ->
                new TestMaker("andrew").make(chapters, folder.newFile(), percent -> {})).getMessage());
    }

    @Test public void continuesAfterAStop() throws Exception {
        int[] calls = {0};
        assertThrows(InterruptedException.class, () -> new TestMaker("andrew").make(chapters, folder.newFile(), p -> {
            if (++calls[0] == 3) throw new InterruptedException();
        }));
        int before = recorded.size();
        assertEquals(2, before);
        new TestMaker("andrew").make(chapters, folder.newFile(), percent -> {});
        assertEquals(recorded.size(), recorded.stream().distinct().count()); // nothing twice
    }

    @Test public void silenceIsAProblem() {
        EpisodeMaker maker = new EpisodeMaker((text, file, dialogue) -> Samples.wav(file, 24000, 1, 0), "x", 100, folder.getRoot()) {
            @Override void pause() {}
        };
        assertTrue(assertThrows(IOException.class, () -> maker.make(chapters, folder.newFile(), p -> {}))
                .getMessage().contains("no sound"));
    }

    @Test public void aSecondVoiceSaysTheDialogue() throws Exception {
        List<Chapter> talk = List.of(new Chapter("Rain", List.of("“Go,” Xu said. “Now!”", "“Why?”", "He left.")));
        TestMaker maker = new TestMaker("andrew");
        maker.dialogue("ava").say(text -> text.replace("Xu", "Shoo"));
        List<Line> lines = maker.make(talk, folder.newFile(), percent -> {}).lines;
        assertEquals(List.of("Rain.", "D: “Go,”", "Shoo said.", "D: “Now!”\n“Why?”", "He left."), recorded);
        List<String> shown = new ArrayList<>();
        for (Line line : lines) shown.add(line.text);
        assertEquals(List.of("Rain.", "“Go,” Xu said. “Now!”", "“Why?”", "He left."), shown);
        for (int i = 1; i < lines.size(); i++) assertTrue(lines.get(i).start > lines.get(i - 1).start);
    }

    private static double level(short[] sound) {
        double sum = 0;
        for (short x : sound) sum += (double) x * x;
        return 10 * Math.log10(sum / sound.length / (32768.0 * 32768.0));
    }

    @Test public void quietAndLoudVoicesEndTheSame() {
        for (double size : new double[]{1200, 2500, 25000}) {
            short[] sound = new short[48000];
            for (int i = 0; i < 24000; i++) sound[i] = (short) (size * Math.sin(i / 9.0)); // then a pause
            Loudness loudness = new Loudness();
            loudness.add(new Wav(24000, 1, sound));
            Loudness.apply(new Wav(24000, 1, sound), loudness.gain());
            assertEquals(-14, level(java.util.Arrays.copyOf(sound, 24000)), 0.3);
        }
        assertEquals(1, new Loudness().gain(), 0);
    }

    @Test public void peaksDoNotCrackle() {
        short[] sound = new short[24000];
        for (int i = 0; i < sound.length; i++) sound[i] = (short) ((i / 4000 == 3 ? 12000 : 1500) * Math.sin(i / 9.0));
        Loudness.apply(new Wav(24000, 1, sound), 6);
        int most = 0;
        for (short x : sound) most = Math.max(most, Math.abs(x));
        assertTrue("" + most, most > 26000 && most < 27700);
        assertEquals(9000 * Math.sin(3000 / 9.0), sound[3000], 2); // far from the peak, nothing is turned down
    }
}
