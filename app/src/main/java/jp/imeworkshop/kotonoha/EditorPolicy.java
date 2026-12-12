package jp.imeworkshop.kotonoha;

import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import jp.imeworkshop.kotonoha.engine.ConversionEngine.Mode;

/**
 * Editor attributes describe independent capabilities, not a single "sensitive" mode.
 * NO_PERSONALIZED_LEARNING prohibits retaining input-derived data, not kana conversion.
 * NO_SUGGESTIONS/AUTO_COMPLETE suppress our optional predictions, not explicit Japanese
 * composition/conversion. FORCE_ASCII requests an ASCII-capable initial keyboard; it is
 * not a character whitelist. See the EditorInfo and InputType Android API references.
 */
record EditorPolicy(Mode initialMode, boolean sensitive, boolean convert, boolean context,
                    boolean personalization, boolean suggestions, boolean forceAscii,
                    boolean pinOnly, boolean privateSession, int inputClass, int inputFlags) {
    // Kept for the original host harness; production policies are created by from().
    EditorPolicy(Mode initialMode, boolean sensitive, boolean convert, boolean context,
                 boolean forceAscii, boolean pinOnly) {
        this(initialMode, sensitive, convert, context, convert && !sensitive,
                convert && !sensitive, forceAscii, pinOnly, sensitive,
                pinOnly ? InputType.TYPE_CLASS_NUMBER : InputType.TYPE_CLASS_TEXT, 0);
    }

    static EditorPolicy from(EditorInfo editor) {
        return editor == null ? from(InputType.TYPE_NULL, 0) : from(editor.inputType, editor.imeOptions);
    }

    static EditorPolicy from(int input, int imeOptions) {
        int type = input & InputType.TYPE_MASK_CLASS;
        int variant = input & InputType.TYPE_MASK_VARIATION;
        boolean text = type == InputType.TYPE_CLASS_TEXT;
        boolean pin = type == InputType.TYPE_CLASS_NUMBER && variant == InputType.TYPE_NUMBER_VARIATION_PASSWORD;
        boolean password = pin || (text && (
                variant == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || variant == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                || variant == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD));
        boolean privateSession = password || (imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0;
        boolean number = type == InputType.TYPE_CLASS_NUMBER || type == InputType.TYPE_CLASS_PHONE
                || type == InputType.TYPE_CLASS_DATETIME;
        boolean forceAscii = (imeOptions & EditorInfo.IME_FLAG_FORCE_ASCII) != 0;
        boolean structured = text && (variant == InputType.TYPE_TEXT_VARIATION_URI
                || variant == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                || variant == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS);
        boolean convert = text && !password;
        boolean suggestions = convert && !structured
                && (input & InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) == 0
                && (input & InputType.TYPE_TEXT_FLAG_AUTO_COMPLETE) == 0;
        // Context is ephemeral and allowed in a no-learning session. Structured fields
        // and editors supplying their own completions receive context-free conversion.
        boolean context = suggestions;
        Mode mode = number ? Mode.NUMBER : forceAscii || password || structured || !text ? Mode.LATIN : Mode.KANA;
        return new EditorPolicy(mode, password, convert, context, suggestions && !privateSession,
                suggestions, forceAscii, pin, privateSession, type, input & InputType.TYPE_MASK_FLAGS);
    }

    boolean composing() { return inputClass == InputType.TYPE_CLASS_TEXT && !sensitive; }
    boolean diagnostics() { return !privateSession; }
    boolean numberOnly() {
        return inputClass == InputType.TYPE_CLASS_NUMBER || inputClass == InputType.TYPE_CLASS_PHONE
                || inputClass == InputType.TYPE_CLASS_DATETIME;
    }
    boolean signedNumber() {
        return inputClass == InputType.TYPE_CLASS_NUMBER && !pinOnly
                && (inputFlags & InputType.TYPE_NUMBER_FLAG_SIGNED) != 0;
    }
    boolean decimalNumber() {
        return inputClass == InputType.TYPE_CLASS_NUMBER && !pinOnly
                && (inputFlags & InputType.TYPE_NUMBER_FLAG_DECIMAL) != 0;
    }

    /** Legacy accessor: FORCE_ASCII never means that Japanese characters are forbidden. */
    boolean asciiOnly() { return false; }

    Mode nextMode(Mode mode, boolean qwerty) {
        if (numberOnly()) return Mode.NUMBER;
        // Passwords and TYPE_NULL use direct keys. Do not enter a dead kana conversion mode.
        if (!composing()) return mode == Mode.LATIN && !qwerty ? Mode.NUMBER : Mode.LATIN;
        return switch (mode) {
            case KANA -> Mode.LATIN;
            case LATIN -> qwerty ? Mode.KANA : Mode.NUMBER;
            case NUMBER -> Mode.KANA;
        };
    }

    // Character eligibility only. The editor's InputFilter validates the completed
    // numeric value (sign position, number of separators and locale-specific format).
    boolean allowsDirect(String text) {
        if (text == null) return false;
        if (pinOnly) return text.chars().allMatch(c -> c >= '0' && c <= '9');
        if (inputClass == InputType.TYPE_CLASS_NUMBER) {
            return text.chars().allMatch(c -> c >= '0' && c <= '9'
                    || signedNumber() && (c == '+' || c == '-')
                    || decimalNumber() && (c == '.' || c == ','));
        }
        if (inputClass == InputType.TYPE_CLASS_PHONE) {
            return text.chars().allMatch(c -> c >= '0' && c <= '9' || "+*#,;()- .".indexOf(c) >= 0);
        }
        if (inputClass == InputType.TYPE_CLASS_DATETIME) {
            return text.chars().allMatch(c -> c >= '0' && c <= '9' || "/-:. +APMapm".indexOf(c) >= 0);
        }
        return true;
    }
}
