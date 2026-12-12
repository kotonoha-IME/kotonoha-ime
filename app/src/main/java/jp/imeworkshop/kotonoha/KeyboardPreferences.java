package jp.imeworkshop.kotonoha;

import android.content.Context;
import android.content.SharedPreferences;
import jp.imeworkshop.kotonoha.engine.EngineRegistry;
import jp.imeworkshop.kotonoha.engine.EngineRegistry.Choice;

/** Adapted from Sumire AppPreference's typed SharedPreferences access. MIT, Kazuma Naka. */
final class KeyboardPreferences {
    static final String ENGINE = "engine";
    static final String SENSITIVITY = "flick_sensitivity";
    static final String GUIDES = "flick_guides";
    static final String PREDICTION = "prefix_prediction";
    static final String LATIN_QWERTY = "latin_qwerty";
    static final String ROMAJI_QWERTY = "romaji_qwerty";
    static final String KANA_TOGGLE = "kana_toggle";
    static final String NUMBER_PAD = "number_pad";
    static final String INLINE_AUTOFILL = "inline_autofill";
    static final String LEARNING = "learn_choices";
    static final String CLIPBOARD = "clipboard_history";
    static final String HEIGHT = "key_height_percent";
    static final String WIDTH = "key_width_percent";
    static final String SIDE = "key_alignment";
    private final SharedPreferences preferences;

    KeyboardPreferences(Context context) {
        preferences = context.getSharedPreferences("keyboard_settings", Context.MODE_PRIVATE);
    }

    SharedPreferences values() { return preferences; }

    Choice engine() {
        Choice defaultChoice = EngineRegistry.defaultChoice();
        String value = preferences.getString(ENGINE, defaultChoice.name());
        for (Choice choice : EngineRegistry.choices()) {
            if (choice.name().equals(value)) return choice;
        }
        return defaultChoice;
    }

    int sensitivity() { return preferences.getInt(SENSITIVITY, 100); }
    boolean guides() { return preferences.getBoolean(GUIDES, true); }
    boolean prediction() { return preferences.getBoolean(PREDICTION, true); }
    boolean latinQwerty() { return preferences.getBoolean(LATIN_QWERTY, true); }
    boolean romajiQwerty() { return preferences.getBoolean(ROMAJI_QWERTY, false); }
    // An absent setting enables both taps and flicks; an explicitly saved false is retained.
    boolean toggleKana() { return preferences.getBoolean(KANA_TOGGLE, true); }
    boolean numberPad() { return preferences.getBoolean(NUMBER_PAD, true); }
    void setRomajiQwerty(boolean enabled) { preferences.edit().putBoolean(ROMAJI_QWERTY, enabled).apply(); }
    void setLatinQwerty(boolean enabled) { preferences.edit().putBoolean(LATIN_QWERTY, enabled).apply(); }
    void setNumberPad(boolean enabled) { preferences.edit().putBoolean(NUMBER_PAD, enabled).apply(); }
    boolean inlineAutofill() { return preferences.getBoolean(INLINE_AUTOFILL, true); }
    boolean learning() { return preferences.getBoolean(LEARNING, false); }
    boolean clipboard() { return preferences.getBoolean(CLIPBOARD, false); }
    int height() { return preferences.getInt(HEIGHT, 100); }
    int width() { return Math.max(66, Math.min(100, preferences.getInt(WIDTH, 100))); }
    int side() {
        int side = preferences.getInt(SIDE, 0);
        return side == 1 || side == 2 ? side : 0;
    }
    int effectiveWidth() { return side() == 0 ? 100 : width(); }

    void setSide(int side) {
        int next = side == 1 || side == 2 ? side : 0;
        SharedPreferences.Editor change = preferences.edit().putInt(SIDE, next);
        // Choosing one-handed mode is explicit. Do not overwrite a width the user saved.
        if (next != 0 && !preferences.contains(WIDTH)) change.putInt(WIDTH, 82);
        change.apply();
    }
}
