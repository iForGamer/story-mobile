package io.github.iforgamer.novelvoice.audio;

/**
 * Makes a voice as loud as music. Voice apps record quietly, which is hard to hear
 * in a car.
 *
 * First add() measures all recordings of one voice, without the pauses. Then
 * apply() makes them all louder by the same amount. Only the few highest peaks are
 * turned down, smoothly, because they would crackle.
 */
final class Loudness {
    /** For one channel. It plays on both speakers, so this equals music at about -13. */
    private static final double GOAL_DB = -14;
    private static final double MOST_DB = 20, LEAST_DB = -10;
    private static final double PEAK = 32767 * Math.pow(10, -1.5 / 20);
    private static final double PAUSE_DB = -50, BELOW_AVERAGE_DB = 10;

    private final long[] blocks = new long[1000]; // how many moments have -0.1 dB, -0.2 dB...
    private double goal = GOAL_DB;

    void add(Wav wav) {
        goal = wav.channels == 1 ? GOAL_DB : GOAL_DB - 3; // two channels are louder together
        int size = Math.max(1, wav.rate / 10 * wav.channels);
        for (int from = 0; from + size <= wav.samples.length; from += size) {
            double sum = 0;
            for (int i = from; i < from + size; i++) sum += (double) wav.samples[i] * wav.samples[i];
            double db = 10 * Math.log10(sum / size / (32768.0 * 32768.0) + 1e-12);
            if (db > PAUSE_DB) blocks[(int) Math.max(0, Math.min(blocks.length - 1, -db * 10))]++;
        }
    }

    /** The average of the moments that aren't much quieter than the others. */
    private double measured() {
        double all = average(blocks.length);
        return average((int) Math.min(blocks.length, (BELOW_AVERAGE_DB - all) * 10));
    }

    private double average(int end) {
        double sum = 0;
        long count = 0;
        for (int i = 0; i < end; i++) {
            sum += blocks[i] * Math.pow(10, -(i + 0.5) / 100);
            count += blocks[i];
        }
        return count == 0 ? Double.NaN : 10 * Math.log10(sum / count);
    }

    double gain() {
        double now = measured();
        if (Double.isNaN(now)) return 1;
        return Math.pow(10, Math.max(LEAST_DB, Math.min(MOST_DB, goal - now)) / 20);
    }

    static void apply(Wav wav, double gain) {
        short[] samples = wav.samples;
        int channels = wav.channels, frames = samples.length / channels;
        float[] turn = new float[frames]; // how much each moment is turned down
        double down = Math.exp(-1 / (wav.rate * 0.060)), up = Math.exp(-1 / (wav.rate * 0.004));
        double now = 0;
        for (int f = 0; f < frames; f++) { // comes back slowly after a peak
            double high = 0;
            for (int c = 0; c < channels; c++) high = Math.max(high, Math.abs(samples[f * channels + c] * gain));
            now = Math.max(high > PEAK ? 1 - PEAK / high : 0, now * down);
            turn[f] = (float) now;
        }
        now = 0;
        for (int f = frames - 1; f >= 0; f--) { // and starts a little before it
            now = Math.max(turn[f], now * up);
            for (int c = 0; c < channels; c++) {
                int i = f * channels + c;
                samples[i] = (short) Math.max(-32768, Math.min(32767, Math.round(samples[i] * gain * (1 - now))));
            }
        }
    }
}
