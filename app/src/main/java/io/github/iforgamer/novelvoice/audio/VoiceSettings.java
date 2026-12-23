package io.github.iforgamer.novelvoice.audio;

import android.content.Context;
import android.content.SharedPreferences;

/** The voice app, the voice, its speed and its pitch. */
public final class VoiceSettings {
    private final SharedPreferences saved;

    public VoiceSettings(Context context) {
        saved = context.getSharedPreferences("voice", Context.MODE_PRIVATE);
    }

    /** Empty: the phone's own choice. */
    public String engine() {
        return saved.getString("engine", "");
    }

    /** Empty: what is chosen inside the voice app. */
    public String voice() {
        return saved.getString("voice", "");
    }

    /** The voice for what characters say. Empty: the same voice as the story. */
    public String dialogue() {
        return saved.getString("dialogue", "");
    }

    /** 100 is normal. */
    public int speed() {
        return saved.getInt("speed", 100);
    }

    public int pitch() {
        return saved.getInt("pitch", 100);
    }

    public void setEngine(String engine) {
        saved.edit().putString("engine", engine).putString("voice", "").putString("dialogue", "").apply();
    }

    public void setVoice(String voice) {
        saved.edit().putString("voice", voice).apply();
    }

    public void setDialogue(String voice) {
        saved.edit().putString("dialogue", voice).apply();
    }

    public void setSpeed(int percent) {
        saved.edit().putInt("speed", percent).apply();
    }

    public void setPitch(int percent) {
        saved.edit().putInt("pitch", percent).apply();
    }

    /** Changes when any of them changes. */
    public String key() {
        return key(voice());
    }

    public String key(String voice) {
        return engine() + "|" + voice + "|" + speed() + "|" + pitch();
    }
}
