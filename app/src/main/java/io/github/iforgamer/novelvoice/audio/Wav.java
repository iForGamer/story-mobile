package io.github.iforgamer.novelvoice.audio;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;

/** A recording from the voice app: 16-bit sound without compression. */
public final class Wav {
    private static final int QUIET = 330; // about -40 dB
    private static final int MARGIN_MS = 30; // keeps soft first and last sounds

    public final int rate;
    public final int channels;
    /** One number for each moment and channel. */
    public final short[] samples;

    Wav(int rate, int channels, short[] samples) {
        this.rate = rate;
        this.channels = channels;
        this.samples = samples;
    }

    public static Wav read(File file) throws IOException {
        ByteBuffer data = ByteBuffer.wrap(Files.readAllBytes(file.toPath())).order(ByteOrder.LITTLE_ENDIAN);
        if (data.remaining() < 44 || data.getInt(0) != 0x46464952 || data.getInt(8) != 0x45564157) {
            throw new IOException("The voice app returned no sound");
        }
        int rate = 0, channels = 0, bits = 0;
        int at = 12;
        while (at + 8 <= data.limit()) {
            int name = data.getInt(at);
            int size = data.getInt(at + 4);
            int start = at + 8;
            // Some voice apps leave the size empty or wrong. Use what is there.
            if (size < 0 || start + (long) size > data.limit()) size = data.limit() - start;
            if (name == 0x20746d66) { // "fmt "
                channels = data.getShort(start + 2);
                rate = data.getInt(start + 4);
                bits = data.getShort(start + 14);
            } else if (name == 0x61746164) { // "data"
                if (size == 0) size = data.limit() - start;
                if (bits != 16 || channels < 1 || rate < 8000) {
                    throw new IOException("This voice's sound format isn't supported");
                }
                data.position(start);
                short[] samples = new short[size / 2 / channels * channels];
                data.asShortBuffer().get(samples);
                return new Wav(rate, channels, samples);
            }
            at = start + size + (size & 1);
        }
        throw new IOException("The voice app returned no sound");
    }

    public double seconds() {
        return samples.length / (double) channels / rate;
    }

    /** Removes the silence at both ends. The gaps are added later, all the same. */
    public Wav trimmed() {
        int first = 0, last = samples.length;
        while (first < last && Math.abs(samples[first]) < QUIET) first++;
        while (last > first && Math.abs(samples[last - 1]) < QUIET) last--;
        int margin = rate * MARGIN_MS / 1000 * channels;
        first = Math.max(0, first / channels * channels - margin);
        last = Math.min(samples.length, (last + channels - 1) / channels * channels + margin);
        short[] kept = new short[last - first];
        System.arraycopy(samples, first, kept, 0, kept.length);
        return new Wav(rate, channels, kept);
    }

    public static short[] silence(int rate, int channels, int milliseconds) {
        return new short[(int) ((long) rate * milliseconds / 1000) * channels];
    }
}
