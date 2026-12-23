package io.github.iforgamer.novelvoice;

import android.media.AudioFormat;
import android.speech.tts.SynthesisCallback;
import android.speech.tts.SynthesisRequest;
import android.speech.tts.TextToSpeech;
import android.speech.tts.TextToSpeechService;
import android.speech.tts.Voice;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Speaks every text as a tone. A faster speed makes it shorter, as with a real voice. */
public class ToneVoice extends TextToSpeechService {
    static final int RATE = 24000;

    @Override protected int onIsLanguageAvailable(String lang, String country, String variant) {
        return TextToSpeech.LANG_COUNTRY_AVAILABLE;
    }

    @Override protected String[] onGetLanguage() {
        return new String[]{"eng", "USA", ""};
    }

    @Override protected int onLoadLanguage(String lang, String country, String variant) {
        return TextToSpeech.LANG_COUNTRY_AVAILABLE;
    }

    @Override public List<Voice> onGetVoices() {
        return List.of(voice("tone-high"), voice("tone-low"));
    }

    private static Voice voice(String name) {
        return new Voice(name, Locale.US, Voice.QUALITY_HIGH, Voice.LATENCY_LOW, false, Set.of());
    }

    @Override public int onIsValidVoiceName(String name) {
        return TextToSpeech.SUCCESS;
    }

    @Override public int onLoadVoice(String name) {
        return TextToSpeech.SUCCESS;
    }

    @Override public String onGetDefaultVoiceNameFor(String lang, String country, String variant) {
        return "tone-high";
    }

    @Override protected void onStop() {}

    @Override protected void onSynthesizeText(SynthesisRequest request, SynthesisCallback callback) {
        String text = request.getCharSequenceText().toString();
        if (text.contains("BROKEN")) {
            callback.error(TextToSpeech.ERROR_NETWORK);
            return;
        }
        callback.start(RATE, AudioFormat.ENCODING_PCM_16BIT, 1);
        int silent = RATE / 2; // like real voices, with quiet at both ends
        int loud = (int) (RATE * (text.length() / 16.0) * 100 / request.getSpeechRate());
        double pitch = "tone-low".equals(request.getVoiceName()) ? 220 : 440;
        byte[] buffer = new byte[4096];
        int used = 0;
        for (int i = 0; i < 2 * silent + loud; i++) {
            boolean on = i >= silent && i < silent + loud;
            short value = (short) (on ? 9000 * Math.cos((i - silent) * pitch * 2 * Math.PI / RATE) : 0);
            buffer[used++] = (byte) value;
            buffer[used++] = (byte) (value >> 8);
            if (used == buffer.length) {
                callback.audioAvailable(buffer, 0, used);
                used = 0;
            }
        }
        if (used > 0) callback.audioAvailable(buffer, 0, used);
        callback.done();
    }
}
