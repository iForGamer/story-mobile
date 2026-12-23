package io.github.iforgamer.novelvoice.audio;

import android.content.Context;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;

import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Asks a voice app to save text as sound, and waits for it.
 *
 * Android gives every voice app the same doors, so this works with any of them,
 * online or offline. Don't use it on the main thread.
 */
public final class Speaker implements AutoCloseable {
    private static final int START_SECONDS = 40;
    private static final int PIECE_SECONDS = 180;
    private static final String AFTER = "-after";

    private final Context context;
    private final VoiceSettings settings;
    private TextToSpeech speech;
    private boolean lost; // the phone may have ended the voice app
    private Voice story, dialogue; // dialogue is null when one voice reads everything
    private boolean inDialogue;
    private final Map<String, CompletableFuture<String>> running = new ConcurrentHashMap<>();

    public Speaker(Context context, VoiceSettings settings) throws IOException, InterruptedException {
        this.context = context;
        this.settings = settings;
        connect();
    }

    private void connect() throws IOException, InterruptedException {
        inDialogue = false;
        CountDownLatch ready = new CountDownLatch(1);
        int[] status = {TextToSpeech.ERROR};
        String engine = settings.engine().isEmpty() ? null : settings.engine();
        TextToSpeech speech = this.speech = new TextToSpeech(context.getApplicationContext(), result -> {
            status[0] = result;
            ready.countDown();
        }, engine);
        try {
            if (!ready.await(START_SECONDS, TimeUnit.SECONDS) || status[0] != TextToSpeech.SUCCESS) {
                throw new IOException("The voice app didn't start. Choose another one in Voice and speed.");
            }
            speech.setOnUtteranceProgressListener(listener);
            Set<Voice> voices = speech.getVoices();
            apply(speech, settings, voices);
            dialogue = find(settings.dialogue(), voices);
            if (dialogue != null) story = speech.getVoice();
            if (story == null) dialogue = null; // no way back to the first voice
        } catch (IOException | InterruptedException e) {
            speech.shutdown();
            throw e;
        }
    }

    /** Sets the voice, speed and pitch. It can be slow: don't use it on the main thread. */
    public static void apply(TextToSpeech speech, VoiceSettings settings, Set<Voice> voices) {
        Voice chosen = find(settings.voice(), voices);
        boolean found = chosen != null && speech.setVoice(chosen) == TextToSpeech.SUCCESS;
        // Android starts with the phone's language. The books are in English.
        Voice now = found ? null : speech.getVoice();
        if (!found && (now == null || !now.getLocale().getLanguage().equals("en"))) {
            speech.setLanguage(Locale.US);
        }
        speech.setSpeechRate(settings.speed() / 100f);
        speech.setPitch(settings.pitch() / 100f);
    }

    /** Null when nothing is chosen, or the voice app doesn't have it any more. */
    public static Voice find(String name, Set<Voice> voices) {
        if (name.isEmpty() || voices == null) return null;
        for (Voice voice : voices) if (voice.getName().equals(name)) return voice;
        return null;
    }

    /** Saves the text as a .wav file. */
    public void save(String text, File file, boolean spoken) throws IOException, InterruptedException {
        if (lost) {
            speech.shutdown();
            connect();
            lost = false;
        }
        if (dialogue != null && spoken != inDialogue) {
            speech.setVoice(spoken ? dialogue : story);
            inDialogue = spoken;
        }
        String id = UUID.randomUUID().toString();
        CompletableFuture<String> done = new CompletableFuture<>();
        running.put(id, done);
        try {
            if (speech.synthesizeToFile(text, new Bundle(), file, id) != TextToSpeech.SUCCESS) {
                lost = true;
                throw new IOException("The voice app stopped");
            }
            // When a voice app fails before its first sound, Android says nothing. This
            // silence comes next in line, so when it is reached, the text is over.
            speech.playSilentUtterance(1, TextToSpeech.QUEUE_ADD, id + AFTER);
            String problem = done.get(PIECE_SECONDS, TimeUnit.SECONDS);
            if (!problem.isEmpty()) throw new IOException(problem);
        } catch (TimeoutException e) {
            speech.stop();
            lost = true;
            throw new IOException("The voice app didn't answer");
        } catch (ExecutionException e) {
            throw new IOException(e);
        } finally {
            running.remove(id);
        }
    }

    private void end(String id, String problem) {
        if (id.endsWith(AFTER)) {
            id = id.substring(0, id.length() - AFTER.length());
            problem = "The voice app returned nothing. Is it online?";
        }
        CompletableFuture<String> done = running.get(id);
        if (done != null) done.complete(problem);
    }

    private final UtteranceProgressListener listener = new UtteranceProgressListener() {
        @Override public void onStart(String id) {}

        @Override public void onDone(String id) {
            end(id, "");
        }

        @Override public void onStop(String id, boolean interrupted) {
            end(id, "The voice app stopped");
        }

        @Override public void onError(String id) {
            end(id, "The voice app had a problem");
        }

        @Override public void onError(String id, int code) {
            boolean network = code == TextToSpeech.ERROR_NETWORK || code == TextToSpeech.ERROR_NETWORK_TIMEOUT;
            end(id, network ? "The voice app has no internet" : "The voice app had a problem (" + code + ")");
        }
    };

    @Override
    public void close() {
        speech.shutdown();
    }
}
