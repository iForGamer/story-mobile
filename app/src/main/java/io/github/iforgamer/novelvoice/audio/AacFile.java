package io.github.iforgamer.novelvoice.audio;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Writes sound to an .m4a file with the encoder that every Android has.
 *
 * Android can't make MP3 by itself. M4A plays in the same players, and sounds
 * better at the same size.
 */
public final class AacFile implements AutoCloseable {
    private static final long WAIT = 10_000; // microseconds

    private final MediaCodec codec;
    private final MediaMuxer muxer;
    private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
    private final int rate, channels;
    private long written; // moments, not numbers
    private int track = -1;

    public AacFile(File file, int rate, int channels) throws IOException {
        this.rate = rate;
        this.channels = channels;
        MediaFormat format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels);
        format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        format.setInteger(MediaFormat.KEY_BIT_RATE, 56_000 * channels);
        codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();
            muxer = new MediaMuxer(file.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        } catch (IOException | RuntimeException e) {
            codec.release();
            throw e;
        }
    }

    public void write(short[] samples) {
        int at = 0;
        while (at < samples.length) {
            int index = codec.dequeueInputBuffer(WAIT);
            if (index >= 0) {
                ByteBuffer buffer = codec.getInputBuffer(index).order(ByteOrder.LITTLE_ENDIAN);
                int count = Math.min(samples.length - at, buffer.remaining() / 2 / channels * channels);
                buffer.asShortBuffer().put(samples, at, count);
                codec.queueInputBuffer(index, 0, count * 2, time(), 0);
                at += count;
                written += count / channels;
            }
            drain(false);
        }
    }

    public int seconds() {
        return (int) (written / rate);
    }

    /** Writes the end. Without it the file can't be played. */
    public void finish() {
        int index;
        while ((index = codec.dequeueInputBuffer(WAIT)) < 0) drain(false);
        codec.queueInputBuffer(index, 0, 0, time(), MediaCodec.BUFFER_FLAG_END_OF_STREAM);
        drain(true);
        muxer.stop();
    }

    private long time() {
        return written * 1_000_000 / rate;
    }

    private void drain(boolean untilEnd) {
        while (true) {
            int index = codec.dequeueOutputBuffer(info, untilEnd ? WAIT : 0);
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                track = muxer.addTrack(codec.getOutputFormat());
                muxer.start();
            } else if (index >= 0) {
                boolean config = (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0;
                if (info.size > 0 && !config) {
                    muxer.writeSampleData(track, codec.getOutputBuffer(index), info);
                }
                codec.releaseOutputBuffer(index, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return;
            } else if (index == MediaCodec.INFO_TRY_AGAIN_LATER && !untilEnd) {
                return;
            }
        }
    }

    @Override
    public void close() {
        codec.release();
        muxer.release();
    }
}
