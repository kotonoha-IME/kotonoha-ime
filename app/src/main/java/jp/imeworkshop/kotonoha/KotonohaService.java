package jp.imeworkshop.kotonoha;

import jp.codex.d8.PhoneTrace;
import android.content.Intent;
import android.content.ClipboardManager;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.res.AssetFileDescriptor;
import android.content.res.Configuration;
import android.content.SharedPreferences;
import android.icu.text.BreakIterator;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.InlineSuggestionsRequest;
import android.view.inputmethod.InlineSuggestionsResponse;
import android.view.inputmethod.SurroundingText;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import jp.imeworkshop.kotonoha.engine.ConversionEngine;
import jp.imeworkshop.kotonoha.engine.ConversionEngine.*;
import jp.imeworkshop.kotonoha.engine.ConversionSession;
import jp.imeworkshop.kotonoha.engine.EngineRegistry;
import jp.imeworkshop.kotonoha.engine.EngineRegistry.Choice;
import jp.imeworkshop.kotonoha.engine.EngineWorker;
import jp.imeworkshop.kotonoha.engine.ModelPreparation;
import jp.imeworkshop.kotonoha.DailySuggestions.Kind;

/** Android editing lifecycle, adapted from Sumire IMEService. MIT, Copyright (c) 2024 Kazuma Naka. */
public final class KotonohaService extends InputMethodService implements KeyboardView.Keys {
    private Request paintedRequest;
    private long callbackTime;
    private boolean paintedError;







    private final ConversionSession requests = new ConversionSession();
    private static final int DRAFT_LIMIT = 160;
    private final MultiTap multiTap = new MultiTap();
    private final BreakIterator graphemes = BreakIterator.getCharacterInstance(Locale.ROOT);
    private KeyboardPreferences preferences;
    private final SharedPreferences.OnSharedPreferenceChangeListener settingsListener =
            (p, key) -> {
                if (KeyboardPreferences.ROMAJI_QWERTY.equals(key)) resolveFinalN(getCurrentInputConnection());
                configure();
                if (KeyboardPreferences.PREDICTION.equals(key)
                        || KeyboardPreferences.LEARNING.equals(key)) refresh();
                if (KeyboardPreferences.INLINE_AUTOFILL.equals(key)) updateAutofillEditor(getCurrentInputEditorInfo());
            };
    private EngineWorker worker;
    private Handler main, predictionQueue;
    private HandlerThread predictionThread;
    private DailyIndex completionIndex;
    private boolean completionUnavailable;
    private volatile long predictionRevision;
    private boolean researchReady;
    private ConversionEngine engine;
    private Choice engineChoice;
    private KeyboardView keyboard;
    private InlineAutofill inlineAutofill;
    private DailyData data;
    private ClipboardManager clipboard;
    private long excludedClipboardTimestamp = Long.MIN_VALUE;
    private boolean excludeNextClipboardEvent;
    private final ClipboardManager.OnPrimaryClipChangedListener clipListener = this::captureClipboard;
    private EditorPolicy policy;
    private Mode mode = Mode.KANA;
    private boolean symbols, moreSymbols, upper, capsLock;
    private String romajiInput = "";
    private int romajiStart, romajiWidth;
    private CompositionState draft = CompositionState.empty();
    private CompositionState.Target requestTarget;
    private String boundaryText = "";
    private int boundaryStart, boundaryEnd;
    private int[] dictionaryBoundaries = new int[0];
    private boolean recoveryPending;
    private boolean adjustingRange;
    private int conversionSelectionStart = -1, conversionSelectionEnd = -1;
    private int recoverySelectionStart = -1, recoverySelectionEnd = -1;
    private String leftContext = "";
    private int selectionStart = -1, selectionEnd = -1, anchor = -1;
    private record SelectionEcho(int anchor, int end, int start, int finish, long time) {}
    private final ArrayDeque<SelectionEcho> selectionEchoes = new ArrayDeque<>();
    private int selectionOrigin = -1;
    private EditorRange reconversion;
    private String reconversionReading = "";
    private DailySuggestions.Entry lastSelection;
    private List<DailySuggestions.Choice> normal = Collections.emptyList(), predictions = Collections.emptyList();
    private String menuStatus = "";
    private DailyTools.Tab toolsTab = DailyTools.Tab.EDIT;

    @Override public void onCreate() {
        super.onCreate();

        main = new Handler(Looper.getMainLooper());
        worker = new EngineWorker(new EngineWorker.Dispatcher() {
            @Override public void post(Runnable task) { main.post(task); }
            @Override public void schedule(Runnable task, long delayMs) { main.postDelayed(task, delayMs); }
            @Override public void remove(Runnable task) { main.removeCallbacks(task); }
        }, 8000, 1800);
        preferences = new KeyboardPreferences(this);
        data = new DailyData(this);
        clipboard = getSystemService(ClipboardManager.class);
        if (clipboard != null) clipboard.addPrimaryClipChangedListener(clipListener);
        if (Build.VERSION.SDK_INT >= 30) inlineAutofill = new InlineAutofill(this);
        preferences.values().registerOnSharedPreferenceChangeListener(settingsListener);
        configure();
    }

    @Override public View onCreateInputView() {
        keyboard = new KeyboardView(this, this);
        updateKeys();
        render(null, Collections.emptyList(), status(), true);
        return keyboard;
    }

    @Override public boolean onEvaluateFullscreenMode() { return false; }

    @Override public void onConfigurationChanged(Configuration config) {
        commitRaw();
        if (keyboard != null) keyboard.resetInteraction();
        super.onConfigurationChanged(config);
        updateKeys();
    }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        if (inlineAutofill != null) inlineAutofill.showIn(keyboard);
        updateKeys();
    }

    @Override public InlineSuggestionsRequest onCreateInlineSuggestionsRequest(Bundle uiExtras) {
        return inlineAutofill == null ? null : inlineAutofill.request(uiExtras);
    }

    @Override public boolean onInlineSuggestionsResponse(InlineSuggestionsResponse response) {
        return inlineAutofill != null && inlineAutofill.respond(response);
    }

    private void updateAutofillEditor(EditorInfo info) {
        if (inlineAutofill != null) {
            inlineAutofill.editorChanged(info != null && info.inputType != 0
                    && !getPackageName().equals(info.packageName) && preferences.inlineAutofill());
        }
    }

    @Override public void onStartInput(EditorInfo info, boolean restarting) {
        protectPrivateClipboard();
        super.onStartInput(info, restarting);
        // A restart may still own an editor composing span. Never send the old text to it.
        if (restarting && (recoveryPending || !draft.text().isEmpty())) {
            if (conversionSelectionStart >= 0) {
                recoverySelectionStart = conversionSelectionStart;
                recoverySelectionEnd = conversionSelectionEnd;
            }
            recoveryPending = !finishEditor(getCurrentInputConnection());
            if (!recoveryPending) recoveryPending = !collapseRecoverySelection(getCurrentInputConnection());
        } else {
            recoveryPending = false;
            recoverySelectionStart = recoverySelectionEnd = -1;
        }
        if (keyboard != null) keyboard.resetInteraction();
        updateAutofillEditor(info);
        requests.restart();
        clearComposition();
        if (info == null) info = new EditorInfo();
        selectionStart = info.initialSelStart;
        selectionEnd = info.initialSelEnd;
        selectionOrigin = -1;
        lastSelection = null;
        policy = EditorPolicy.from(info);
        if (!policy.diagnostics()) PhoneTrace.stop();
        mode = policy.initialMode();
        symbols = moreSymbols = upper = capsLock = false;
        updateKeys();
        render(null, Collections.emptyList(), status(), true);
    }

    @Override public void onFinishInputView(boolean finishingInput) {
        if (inlineAutofill != null) inlineAutofill.showIn(null);
        if (keyboard != null) keyboard.resetInteraction();
        commitRaw();
        super.onFinishInputView(finishingInput);
    }

    @Override public void onFinishInput() {
        protectPrivateClipboard();
        updateAutofillEditor(null);
        if (keyboard != null) keyboard.resetInteraction();
        requests.restart();
        if (!draft.text().isEmpty()) finishEditor(getCurrentInputConnection());
        policy = null;
        recoveryPending = false;
        clearComposition();
        super.onFinishInput();
    }

    @Override public void onDestroy() {

        preferences.values().unregisterOnSharedPreferenceChangeListener(settingsListener);
        if (clipboard != null) clipboard.removePrimaryClipChangedListener(clipListener);
        updateAutofillEditor(null);
        if (inlineAutofill != null) inlineAutofill.showIn(null);
        ++predictionRevision;
        if (keyboard != null) keyboard.resetInteraction();
        worker.shutdown();
        if (predictionQueue != null) {
            predictionQueue.removeCallbacksAndMessages(null);
            predictionThread.quitSafely();
        }
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void configure() {
        Choice current = preferences.engine();
        if (current != engineChoice) {
            worker.release();
            engineChoice = current;
            researchReady = false;
            engine = EngineRegistry.create(this, current);
            leftContext = "";
            // New capability can read context only at the start of the next composition.
            refresh();
        }
        updateKeys();
    }

    private void updateKeys() {
        if (keyboard == null) return;
        keyboard.configure(mode, symbols, moreSymbols, upper, capsLock, usingRomaji(), policy, preferences);
        EditorInfo info = getCurrentInputEditorInfo();
        if (info != null && info.actionLabel != null && info.actionLabel.length() > 0
                && (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0) {
            keyboard.editorAction(info.actionLabel.toString());
            return;
        }
        int action = actionId();
        keyboard.editorAction(switch (action) {
            case EditorInfo.IME_ACTION_GO -> "移動";
            case EditorInfo.IME_ACTION_SEARCH -> "検索";
            case EditorInfo.IME_ACTION_SEND -> "送信";
            case EditorInfo.IME_ACTION_NEXT -> "次へ";
            case EditorInfo.IME_ACTION_DONE -> "完了";
            case EditorInfo.IME_ACTION_PREVIOUS -> "前へ";
            default -> "改行";
        });
    }

    @Override public void type(String text) {
        multiTap.clear();
        typeText(text);
    }

    @Override public void tapGroup(String group, String direct) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || policy == null || group.isEmpty() || !readyForInput(ic)) return;
        adjustingRange = false;
        boolean japanese = mode == Mode.KANA && !symbols && !usingRomaji();
        boolean latin = mode == Mode.LATIN && !symbols && policy.composing() && !preferences.latinQwerty();
        if (diagnosticField() || (!japanese || !preferences.toggleKana()) && !latin) {
            type(direct);
            return;
        }
        long now = SystemClock.uptimeMillis();
        int end = editEnd();
        MultiTap.Step key = multiTap.tap(group, now, editStart() == end && end > 0);
        if (key.replace()) {
            int start = boundary(draft.text(), end, false);
            writeDraft(ic, draft.edit(start, end, key.text(), start + key.text().length()),
                    start + key.text().length(), start + key.text().length(), false);
        } else if (latin) {
            multiTap.tap(group, now, false);
            if (draft.text().isEmpty()) startComposition(ic);
            editComposition(ic, key.text());
        } else {
            typeText(key.text());
        }
    }

    private void typeText(String text) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || policy == null || text.isEmpty() || !policy.allowsDirect(text) || !readyForInput(ic)) return;
        adjustingRange = false;
        if (!draft.text().isEmpty() && snapshot(ic) == null) {
            // An editor which cannot expose its current text cannot safely accept another
            // whole-draft replacement. Finish the visible text, then insert only this new key.
            recoverEditor(ic, "この入力欄では文字を確定しながら入力します");
            if (!readyForInput(ic)) return;
        }
        if (reconversion != null) clearComposition();
        if (usingRomaji() && !symbols && text.length() == 1) {
            char key = text.charAt(0);
            if ((key >= 'a' && key <= 'z') || key == '\'' || key == 'ー') {
                typeRomaji(ic, key == 'ー' ? '-' : key);
                return;
            }
        }
        boolean japaneseDraft = policy.composing() && (!draft.text().isEmpty()
                || mode == Mode.KANA && (isReading(text) || policy.convert()));
        if (!japaneseDraft) {
            commitTyped(ic);
            commitDirect(ic, text);
            if (mode == Mode.LATIN && !symbols && upper && !capsLock && latinQwertyLayout()
                    && text.length() == 1 && Character.isLetter(text.charAt(0))) {
                upper = false;
                updateKeys();
            }
            return;
        }
        resolveFinalN(ic);
        romajiInput = "";
        if (draft.text().isEmpty()) startComposition(ic);
        if (draft.text().length() - (editEnd() - editStart()) + text.length() > DRAFT_LIMIT) {
            commitRaw();
            commitDirect(ic, text);
        } else {
            editComposition(ic, text);
        }
        if (mode == Mode.LATIN && upper && !capsLock && preferences.latinQwerty()
                && text.codePoints().anyMatch(Character::isLetter)) {
            upper = false;
            updateKeys();
        }
    }

    private boolean usingRomaji() {
        if (mode != Mode.KANA || policy == null || policy.sensitive() || !preferences.romajiQwerty()) return false;
        EditorInfo info = getCurrentInputEditorInfo();
        return true;
    }

    private boolean latinQwertyLayout() {
        return preferences.latinQwerty() || policy != null && !policy.composing();
    }

    private void startComposition(InputConnection ic) {
        anchor = selectionStart >= 0 && selectionEnd >= 0 ? Math.min(selectionStart, selectionEnd) : -1;
        leftContext = policy.context() && engine.capabilities().leftContext() ? context(ic) : "";
    }

    private void typeRomaji(InputConnection ic, char key) {
        if (draft.text().isEmpty()) startComposition(ic);
        if (romajiInput.isEmpty()) {
            romajiStart = editStart();
            romajiWidth = editEnd() - romajiStart;
        }
        String next = romajiInput + key;
        String reading = Romaji.reading(next, false);
        if (next.length() > 192 || draft.text().length() - romajiWidth + reading.length() > DRAFT_LIMIT) {
            commitTyped(ic);
            next = String.valueOf(key);
            reading = Romaji.reading(next, false);
            startComposition(ic);
            romajiStart = romajiWidth = 0;
        }
        romajiInput = next;
        replaceRomaji(ic, reading);
    }

    private void replaceRomaji(InputConnection ic, String reading) {
        if (romajiStart < 0 || romajiStart + romajiWidth > draft.text().length()) {
            romajiInput = "";
            return;
        }
        int caret = romajiStart + reading.length();
        CompositionState proposed = draft.edit(romajiStart, romajiStart + romajiWidth, reading, caret);
        if (writeDraft(ic, proposed, caret, caret, false)) romajiWidth = reading.length();
    }

    private static boolean isReading(String text) {
        return DailySuggestions.reading(text);
    }

    private static String context(InputConnection ic) {
        try {
            CharSequence value = ic.getTextBeforeCursor(128, 0);
            if (value == null) return "";
            String text = value.toString();
            if (!text.isEmpty() && Character.isLowSurrogate(text.charAt(0))) text = text.substring(1);
            return text.substring(text.offsetByCodePoints(text.length(),
                    -Math.min(64, text.codePointCount(0, text.length()))));
        } catch (RuntimeException ignored) {
            return "";
        }
    }

    @Override public void action(KeyboardView.Action action) {
        multiTap.clear();
        InputConnection ic = getCurrentInputConnection();
        if (action == KeyboardView.Action.SETTINGS) {
            if (ic != null) commitTyped(ic);
            startActivity(new Intent(this, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        }
        if (ic == null || policy == null || !readyForInput(ic)) return;
        // A key which ends a romanization run resolves only terminal n. Other
        // unfinished consonants remain visible, at their original positions.
        boolean readingResolved = action != KeyboardView.Action.DELETE && resolveFinalN(ic);
        switch (action) {
            case LEFT, RIGHT -> {
                boolean right = action == KeyboardView.Action.RIGHT;
                if (adjustingRange && mode == Mode.KANA && policy.convert() && selectionOrigin < 0
                        && draft.target().present() && !draft.target().converted()) {
                    adjustSegment(right);
                } else move(ic, right);
            }
            case DELETE -> {
                adjustingRange = false;
                delete(ic);
            }
            case SYMBOLS -> {
                if (policy.numberOnly()) return;
                if (!policy.composing()) commitTyped(ic);
                else {
                    resolveFinalN(ic);
                    romajiInput = "";
                }
                symbols = !symbols;
                moreSymbols = false;
                updateKeys();
                // Suppress the old generation on entry; on return query the live
                // editor again even if an idle callback was consumed in symbols.
                invalidatePrediction();
                if (symbols) showMenu(requests.current(), false);
                else refresh();
            }
            case MORE_SYMBOLS -> {
                if (!symbols) return;
                moreSymbols = !moreSymbols;
                updateKeys();
            }
            case MODE -> {
                resolveFinalN(ic);
                romajiInput = "";
                mode = policy.nextMode(mode, false);
                symbols = moreSymbols = upper = capsLock = false;
                updateKeys();
                refresh();
            }
            case VARIANT -> variant(ic);
            case CAPS_LOCK -> {
                if (mode != Mode.LATIN || symbols || !latinQwertyLayout()) return;
                capsLock = !capsLock;
                upper = capsLock;
                updateKeys();
            }
            case SPACE -> {
                if (policy.numberOnly()) {
                    if (policy.allowsDirect(" ")) commitDirect(ic, " ");
                    return;
                }
                if (mode != Mode.KANA && !draft.text().isEmpty()) {
                    typeText(" ");
                    return;
                }
                if (mode == Mode.KANA && policy.convert() && engineChoice != Choice.DIRECT
                        && activeSpan().present() && !draft.target().converted()) adjustingRange = true;
                if (readingResolved && policy.convert() && activeSpan().present() && engineChoice != Choice.DIRECT) return;
                if (draft.text().isEmpty() && reconversion == null) {
                    if (keyboard == null || !keyboard.candidateListOpen() || !keyboard.nextCandidate()) {
                        clearComposition();
                        commitDirect(ic, " ");
                    }
                }
                else if (keyboard == null || !keyboard.nextCandidate()) {
                    if (policy.convert() && engineChoice != Choice.DIRECT && activeSpan().present()) refresh();
                    else commitTyped(ic);
                }
            }
            case ENTER -> {
                if (keyboard != null && keyboard.confirmHighlighted()) return;
                Request current = requests.current();
                if (draft.focused() && !draft.target().converted() && current != null
                        && selectionStart != selectionEnd) {
                    accept(current, new DailySuggestions.Choice(Kind.RAW, current.reading(), current.reading(), 0),
                            predictionRevision);
                    return;
                }
                if (!draft.text().isEmpty() || reconversion != null) {
                    if (reconversion != null) clearComposition();
                    else commitReading(ic);
                }
                else {
                    clearComposition();
                    if (actionId() == EditorInfo.IME_ACTION_NONE || !ic.performEditorAction(actionId())) {
                        sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
                    }
                }
            }
            case TOOLS -> {
                if (policy.sensitive() || keyboard == null) return;
                if (keyboard.panelOpen()) keyboard.showPanel(null);
                else showTools(toolsTab);
            }
            case SHORTEN -> adjustSegment(false);
            case WIDEN -> adjustSegment(true);
            case PREVIOUS_SEGMENT -> navigateSegment(false);
            case NEXT_SEGMENT -> navigateSegment(true);
            case WHOLE_RANGE -> focusDraft(draft.whole());
            case START_LEFT -> adjustStart(false);
            case START_RIGHT -> adjustStart(true);
            case RESTORE_READING -> restoreReading();
            case SETTINGS -> { }
        }
    }

    @Override public void picker() {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) commitTyped(ic);
        InputMethodManager manager = getSystemService(InputMethodManager.class);
        if (manager != null) manager.showInputMethodPicker();
    }

    @Override public void selectLayout(KeyboardView.LayoutMode layout) {
        InputConnection ic = getCurrentInputConnection();
        if (layout == null || ic == null || policy == null || !readyForInput(ic)) return;
        if (policy.numberOnly() && layout != KeyboardView.LayoutMode.NUMBER) return;
        if (!policy.composing() && (layout == KeyboardView.LayoutMode.KANA
                || layout == KeyboardView.LayoutMode.ROMAJI
                || layout == KeyboardView.LayoutMode.LATIN_TWELVE)) return;
        resolveFinalN(ic);
        multiTap.clear();
        symbols = moreSymbols = upper = capsLock = false;
        switch (layout) {
            case KANA -> { mode = Mode.KANA; preferences.setRomajiQwerty(false); }
            case ROMAJI -> { mode = Mode.KANA; preferences.setRomajiQwerty(true); }
            case LATIN_TWELVE -> { mode = Mode.LATIN; preferences.setLatinQwerty(false); }
            case LATIN_QWERTY -> { mode = Mode.LATIN; preferences.setLatinQwerty(true); }
            case NUMBER -> { mode = Mode.NUMBER; preferences.setNumberPad(true); }
        }
        updateKeys();
        refresh();
    }

    private int actionId() {
        EditorInfo info = getCurrentInputEditorInfo();
        if (info == null || (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) {
            return EditorInfo.IME_ACTION_NONE;
        }
        if (info.actionLabel != null) return info.actionId;
        int action = info.imeOptions & EditorInfo.IME_MASK_ACTION;
        return action == EditorInfo.IME_ACTION_UNSPECIFIED ? EditorInfo.IME_ACTION_NONE : action;
    }

    private void move(InputConnection ic, boolean right) {
        EditorRange.Frame live = snapshot(ic);
        if (live != null && !sameSelection(selectionStart, selectionEnd, live.selectionStart(), live.selectionEnd())) {
            // A newer external selection wins over an older tool-selection anchor.
            selectionOrigin = -1;
            conversionSelectionStart = conversionSelectionEnd = -1;
            selectionStart = live.selectionStart();
            selectionEnd = live.selectionEnd();
        }
        int cursor = right ? Math.max(selectionStart, selectionEnd) : Math.min(selectionStart, selectionEnd);
        if (selectionOrigin >= 0) cursor = selectionStart == selectionOrigin ? selectionEnd : selectionStart;
        if (!draft.text().isEmpty() && anchor >= 0 && cursor >= anchor && cursor <= anchor + draft.text().length()) {
            int local = cursor - anchor;
            int target = selectionStart != selectionEnd && selectionOrigin < 0 ? local : boundary(draft.text(), local, right);
            int absolute = anchor + target;
            if (target == local && (selectionStart == selectionEnd || selectionOrigin >= 0)
                    && (right ? local == draft.text().length() : local == 0)) {
                if (atDocumentEdge(ic, right)) return;
                // The composition edge is not the document edge. Finish the owned
                // draft in place while preserving the editing anchor and direction.
                boolean selecting = selectionOrigin >= 0;
                if (!finishCompositionForSelection(ic)) return;
                moveInDocument(ic, right, selecting);
                return;
            }
            if (selectEditor(ic, selectionOrigin >= 0 ? selectionOrigin : absolute, absolute)) {
                conversionSelectionStart = conversionSelectionEnd = -1;
                selectionStart = selectionOrigin >= 0 ? selectionOrigin : absolute;
                selectionEnd = absolute;
                rememberSelection();
                romajiInput = "";
                retargetFromSelection();
                refresh();
                return;
            }
            recoverEditor(ic, "カーソルを移動できませんでした。本文を確認してください");
            return;
        }
        boolean selecting = selectionOrigin >= 0;
        if (!finishCompositionForSelection(ic)) return;
        moveInDocument(ic, right, selecting);
    }

    private boolean atDocumentEdge(InputConnection ic, boolean right) {
        try {
            CharSequence neighbour = right ? ic.getTextAfterCursor(2, 0) : ic.getTextBeforeCursor(2, 0);
            return neighbour != null && neighbour.length() == 0;
        } catch (RuntimeException ignored) { return false; }
    }

    private void moveInDocument(InputConnection ic, boolean right, boolean selecting) {
        EditorRange.Frame live = snapshot(ic);
        if (live != null) {
            if (selecting && selectionOrigin != live.selectionStart() && selectionOrigin != live.selectionEnd()) {
                selectionOrigin = -1;
                selecting = false;
            }
            int cursor = selecting ? selectionOrigin == live.selectionStart() ? live.selectionEnd() : live.selectionStart()
                    : right ? Math.max(live.selectionStart(), live.selectionEnd())
                    : Math.min(live.selectionStart(), live.selectionEnd());
            int local = cursor - live.offset();
            if (local >= 0 && local <= live.text().length()) {
                boolean collapse = !selecting && live.selectionStart() != live.selectionEnd();
                int target = collapse ? local : boundary(live.text(), local, right);
                if (collapse || target != local) {
                    int at = live.offset() + target;
                    int start = selecting ? selectionOrigin : at;
                    if (selectEditor(ic, start, at)) {
                        selectionStart = start;
                        selectionEnd = at;
                    }
                    return;
                }
            }
        }
        // Restricted/partial editors retain their native navigation fallback.
        if (atDocumentEdge(ic, right)) return;
        if (selecting) {
            int code = right ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT;
            long tick = SystemClock.uptimeMillis();
            ic.sendKeyEvent(new KeyEvent(tick, tick, KeyEvent.ACTION_DOWN, code, 0, KeyEvent.META_SHIFT_ON));
            ic.sendKeyEvent(new KeyEvent(tick, tick, KeyEvent.ACTION_UP, code, 0, KeyEvent.META_SHIFT_ON));
        } else sendDownUpKeyEvents(right ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT);
        syncEditorSelection(ic);
    }

    private void variant(InputConnection ic) {
        if (mode == Mode.LATIN && !symbols) {
            upper = !upper;
            capsLock = false;
            updateKeys();
        } else if (mode == Mode.NUMBER && !symbols && !policy.pinOnly()) {
            if (policy.allowsDirect("*")) typeText("*");
        } else if (mode == Mode.KANA && !draft.text().isEmpty() && !usingRomaji()) {
            int pos = editStart();
            if (pos == 0) return;
            char last = draft.text().charAt(pos - 1);
            char changed = SumireKeys.nextVariant(last);
            if (changed != last) {
                writeDraft(ic, draft.edit(pos - 1, pos, String.valueOf(changed), pos), pos, pos, false);
            }
        }
    }

    private int previousBoundary(String text) {
        return boundary(text, text.length(), false);
    }

    private int boundary(String text, int offset, boolean right) {
        try {
            graphemes.setText(text);
            int result = right ? graphemes.following(offset) : graphemes.preceding(offset);
            return result == BreakIterator.DONE ? right ? text.length() : 0 : result;
        } finally {
            graphemes.setText("");
        }
    }

    private void delete(InputConnection ic) {
        if (!draft.text().isEmpty() && editStart() == 0 && editEnd() == 0 && atDocumentEdge(ic, false)) return;
        selectionOrigin = -1;
        invalidatePrediction();
        if (!draft.text().isEmpty() && snapshot(ic) == null) {
            // Without read-back, do not rewrite our cached draft. End composition
            // and let the editor delete its actual selection once.
            if (!finishCompositionForSelection(ic)) return;
            deleteInDocument(ic);
            syncEditorSelection(ic);
            return;
        }
        if (reconversion != null || draft.text().isEmpty()) clearComposition();
        // Backspace edits displayed kana by grapheme. Only an unfinished roman
        // suffix is undone by keystroke (ka -> か -> empty, kan -> かn -> か).
        boolean unfinishedRoman = !romajiInput.isEmpty() && romajiStart + romajiWidth == editEnd()
                && editStart() == editEnd() && romajiWidth > 0
                && Romaji.unfinished(draft.text().charAt(romajiStart + romajiWidth - 1));
        if (!unfinishedRoman) resetRomaji();
        if (unfinishedRoman) {
            romajiInput = romajiInput.substring(0, romajiInput.length() - 1);
            replaceRomaji(ic, Romaji.reading(romajiInput, false));
        } else if (!draft.text().isEmpty()) {
            int start = editStart(), end = editEnd();
            if (start == 0 && end == 0) {
                commitRaw();
                if (readyForInput(ic)) delete(ic);
                return;
            }
            if (start == end) start = boundary(draft.text(), start, false);
            writeDraft(ic, draft.edit(start, end, "", start), start, start, false);
        } else deleteInDocument(ic);
        if (draft.text().isEmpty()) {
            syncEditorSelection(ic);
        }
    }

    private void deleteInDocument(InputConnection ic) {
        EditorRange.Frame live = snapshot(ic);
        if (live != null) {
            selectionStart = live.selectionStart();
            selectionEnd = live.selectionEnd();
        }
        if (policy.sensitive() || !policy.composing()) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
            return;
        }
        if (selectionStart != selectionEnd) {
            if (!selectionContextAvailable(ic, live)) sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
            else commitEditor(ic, ""); // Composition is already finished; this deletes only the live selection.
            return;
        }
        CharSequence prefix;
        try { prefix = ic.getTextBeforeCursor(64, 0); } catch (RuntimeException e) { prefix = null; }
        if (prefix == null || prefix.length() == 0) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
            return;
        }
        String text = prefix.toString();
        int boundary = previousBoundary(text);
        if (boundary == 0 && text.length() == 64) {
            // The beginning of a very long grapheme was not returned. Let the
            // editor perform its own deletion instead of splitting that cluster.
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
        } else {
            // A false return can follow a write. Never issue a second destructive
            // fallback for the same key; the next read observes the actual result.
            try { ic.deleteSurroundingText(text.length() - boundary, 0); }
            catch (RuntimeException ignored) { /* Observe on the next read; never delete twice. */ }
        }
    }

    private void syncEditorSelection(InputConnection ic) {
        EditorRange.Frame live = snapshot(ic);
        if (live != null && !sameSelection(selectionStart, selectionEnd, live.selectionStart(), live.selectionEnd())) {
            selectionOrigin = -1;
            selectionStart = live.selectionStart();
            selectionEnd = live.selectionEnd();
        }
    }

    /** SurroundingText may report sorted bounds even when the editor selection is reversed. */
    private static boolean sameSelection(int a, int b, int c, int d) {
        return Math.min(a, b) == Math.min(c, d) && Math.max(a, b) == Math.max(c, d);
    }

    private static boolean frameContainsSelection(EditorRange.Frame frame) {
        return frame != null && frame.offset() >= 0
                && Math.min(frame.selectionStart(), frame.selectionEnd()) >= frame.offset()
                && (long) Math.max(frame.selectionStart(), frame.selectionEnd())
                <= (long) frame.offset() + frame.text().length();
    }

    private boolean selectionContextAvailable(InputConnection ic, EditorRange.Frame frame) {
        if (!frameContainsSelection(frame)) return false;
        int first = Math.min(frame.selectionStart(), frame.selectionEnd()) - frame.offset();
        int last = Math.max(frame.selectionStart(), frame.selectionEnd()) - frame.offset();
        // A cluster may start before or continue after a truncated window. Do not
        // guess an expanded range; let the editor handle its own native selection.
        return (first != 0 || frame.offset() == 0)
                && (last != frame.text().length() || atDocumentEdge(ic, true));
    }

    /** Expand external selections to whole graphemes, preserving their anchor and direction. */
    private EditorRange.Frame normalizeEditorSelection(InputConnection ic, EditorRange.Frame frame, int start, int end) {
        if (frame == null || start == end) return frame;
        if (!selectionContextAvailable(ic, frame)) return null;
        int a = Math.min(start, end) - frame.offset(), b = Math.max(start, end) - frame.offset();
        if (a < 0 || b > frame.text().length()) return null;
        graphemes.setText(frame.text());
        try {
            if (!graphemes.isBoundary(a)) a = graphemes.preceding(a);
            if (!graphemes.isBoundary(b)) b = graphemes.following(b);
        } finally { graphemes.setText(""); }
        int first = frame.offset() + (start <= end ? a : b);
        int last = frame.offset() + (start <= end ? b : a);
        if (first != start || last != end) {
            conversionSelectionStart = conversionSelectionEnd = -1;
            if (!selectEditor(ic, first, last)) return null;
            selectionStart = first;
            selectionEnd = last;
            rememberSelection();
        }
        return new EditorRange.Frame(frame.text(), frame.offset(), first, last);
    }

    private int localOffset(int selection, boolean forward) {
        if (anchor < 0 || selection < anchor) return draft.text().length();
        int position = Math.min(selection - anchor, draft.text().length());
        graphemes.setText(draft.text());
        try {
            if (graphemes.isBoundary(position)) return position;
            return forward ? graphemes.following(position) : graphemes.preceding(position);
        } finally { graphemes.setText(""); }
    }

    private int editStart() { return localOffset(Math.min(selectionStart, selectionEnd), selectionStart == selectionEnd); }
    private int editEnd() { return localOffset(Math.max(selectionStart, selectionEnd), true); }

    private void editComposition(InputConnection ic, String inserted) {
        int start = editStart(), caret = start + inserted.length();
        writeDraft(ic, draft.edit(start, editEnd(), inserted, caret), caret, caret, false);
    }

    private void rememberSelection() {
        if (anchor < 0) return;
        if (selectionEchoes.size() >= 32) selectionEchoes.removeFirst();
        selectionEchoes.addLast(new SelectionEcho(anchor, anchor + draft.text().length(),
                selectionStart, selectionEnd, SystemClock.uptimeMillis()));
    }

    private static boolean finishEditor(InputConnection ic) {
        try { return ic != null && ic.finishComposingText(); }
        catch (RuntimeException ignored) { return false; }
    }

    private static boolean selectEditor(InputConnection ic, int start, int end) {
        try { return ic != null && ic.setSelection(start, end); }
        catch (RuntimeException ignored) { return false; }
    }

    private static boolean bindEditor(InputConnection ic, int start, int end) {
        try { return ic != null && ic.setComposingRegion(start, end); }
        catch (RuntimeException ignored) { return false; }
    }

    private static boolean commitEditor(InputConnection ic, CharSequence text) {
        try { return ic != null && ic.commitText(text, 1); }
        catch (RuntimeException ignored) { return false; }
    }

    private static void batchEditor(InputConnection ic, boolean begin) {
        try { if (begin) ic.beginBatchEdit(); else ic.endBatchEdit(); }
        catch (RuntimeException ignored) { /* Batching is advisory, not a transaction. */ }
    }

    /** A failed update is not a transaction: preserve whatever the editor currently displays. */
    private void recoverEditor(InputConnection ic, String message) {
        if (conversionSelectionStart >= 0) {
            recoverySelectionStart = conversionSelectionStart;
            recoverySelectionEnd = conversionSelectionEnd;
        }
        boolean finished = finishEditor(ic);
        if (finished) finished = collapseRecoverySelection(ic);
        clearComposition();
        recoveryPending = !finished;
        EditorRange.Frame live = ic == null ? null : snapshot(ic);
        if (live != null) {
            selectionStart = live.selectionStart();
            selectionEnd = live.selectionEnd();
        }
        menuStatus = finished ? message : "入力欄との同期を待っています。もう一度入力してください";
        showMenu(null, true);
    }

    private boolean readyForInput(InputConnection ic) {
        if (!recoveryPending) return true;
        if (!finishEditor(ic) || !collapseRecoverySelection(ic)) return false;
        recoveryPending = false;
        EditorRange.Frame live = snapshot(ic);
        if (live != null) {
            selectionStart = live.selectionStart();
            selectionEnd = live.selectionEnd();
        }
        clearComposition();
        return true;
    }

    /** Only discard a selection made by our conversion UI, never a newer user selection. */
    private boolean collapseRecoverySelection(InputConnection ic) {
        if (recoverySelectionStart < 0) return true;
        EditorRange.Frame live = snapshot(ic);
        if (live == null) return false;
        if (live != null && (live.selectionStart() != recoverySelectionStart
                || live.selectionEnd() != recoverySelectionEnd)) {
            recoverySelectionStart = recoverySelectionEnd = -1;
            return true;
        }
        try {
            if (ic == null || !selectEditor(ic, recoverySelectionEnd, recoverySelectionEnd)) return false;
            selectionStart = selectionEnd = recoverySelectionEnd;
            recoverySelectionStart = recoverySelectionEnd = -1;
            return true;
        } catch (RuntimeException ignored) { return false; }
    }

    private CharSequence decorated(CompositionState state) {
        android.text.SpannableString text = new android.text.SpannableString(state.text());
        if (!state.text().isEmpty()) text.setSpan(new android.text.style.UnderlineSpan(), 0, text.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text;
    }

    /** Write one complete owned draft, then restore the independent editor selection. */
    private boolean writeDraft(InputConnection ic, CompositionState proposed, int start, int end, boolean strict) {
        return writeDraft(ic, proposed, start, end, strict, false);
    }

    private boolean writeDraft(InputConnection ic, CompositionState proposed, int start, int end,
                               boolean strict, boolean preserveOutsideSelection) {
        if (!readyForInput(ic)) return false;
        if (!draft.text().isEmpty()) {
            EditorRange previous = preserveOutsideSelection ? ownedDraftRange() : compositionRange();
            EditorRange.Frame live = snapshot(ic);
            if (previous == null || live == null || !previous.matches(live)) {
                recoverEditor(ic, "入力位置が変わったため変換を解除しました");
                return false;
            }
            // Text can still match after an app silently finishes composition. Rebind the
            // verified range so the next setComposingText cannot duplicate the whole draft.
            if (!bindEditor(ic, previous.start(), previous.end())) {
                recoverEditor(ic, "入力欄が未確定範囲の更新を受け付けませんでした");
                return false;
            }
        }
        selectionOrigin = -1;
        boolean sent = false;
        batchEditor(ic, true);
        try {
            if (!ic.setComposingText(decorated(proposed), 1)) {
                recoverEditor(ic, "入力欄が未確定文字の更新を受け付けませんでした");
                return false;
            }
            draft = proposed;
            conversionSelectionStart = conversionSelectionEnd = -1;
            if (anchor >= 0) {
                selectionStart = selectionEnd = anchor + proposed.text().length();
                rememberSelection();
                if ((start != proposed.text().length() || end != start)
                        && !selectEditor(ic, anchor + start, anchor + end)) {
                    recoverEditor(ic, "入力位置を復元できないため表示中の文を確定しました");
                    return false;
                }
                selectionStart = anchor + start;
                selectionEnd = anchor + end;
                rememberSelection();
            }
            sent = true;
        } catch (RuntimeException ignored) {
            recoverEditor(ic, "入力欄との同期をやり直しました");
        } finally {
            batchEditor(ic, false);
        }
        if (!sent) return false;
        // Some editors publish buffered composing writes only when the batch closes.
        EditorRange.Frame live = snapshot(ic);
        if (anchor >= 0 && (live != null && (!matchesWritten(live, anchor, leftContext, proposed.text())
                || !sameSelection(live.selectionStart(), live.selectionEnd(), selectionStart, selectionEnd))
                || strict && live == null)) {
            recoverEditor(ic, "入力欄による変更を検出したため変換を解除しました");
            return false;
        }
        if (proposed.text().isEmpty()) {
            recoveryPending = !finishEditor(ic);
            clearComposition();
        } else refresh();
        return true;
    }

    private void commitDirect(InputConnection ic, String text) {
        if (!policy.allowsDirect(text) || !readyForInput(ic)) return;
        selectionOrigin = -1;
        if (commitEditor(ic, text) && selectionStart >= 0 && selectionEnd >= 0) {
            selectionStart = selectionEnd = Math.min(selectionStart, selectionEnd) + text.length();
        }
        syncEditorSelection(ic);
    }

    private boolean resolveFinalN(InputConnection ic) {
        if (romajiInput.isEmpty()) return false;
        String typed = romajiInput;
        int at = romajiStart, width = romajiWidth;
        resetRomaji();
        if (ic == null || at < 0 || width < 0 || at + width > draft.text().length()) return false;
        String visible = draft.text().substring(at, at + width);
        // A selection/edit must never revive an obsolete romanization buffer.
        if (!Romaji.reading(typed, false).equals(visible)) return false;
        String reading = Romaji.reading(typed, true);
        if (reading.equals(visible)) return false;
        int start = selectionStart - anchor, end = selectionEnd - anchor;
        int delta = reading.length() - width;
        if (start > at + width) start += delta;
        if (end > at + width) end += delta;
        CompositionState proposed = draft.edit(at, at + width, reading, Math.max(0, end));
        return writeDraft(ic, proposed, start, end, true, true);
    }

    private void resetRomaji() { romajiInput = ""; romajiStart = romajiWidth = 0; }

    private void commitTyped(InputConnection ic) {
        resolveFinalN(ic);
        commitRaw();
    }

    private boolean toolsAllowed() {
        return policy != null && !policy.sensitive() && keyboard != null && getCurrentInputConnection() != null;
    }

    private void showTools(DailyTools.Tab tab) {
        if (!toolsAllowed()) return;
        toolsTab = tab;
        DailyTools panel = new DailyTools(this);
        String[] tabs = {"編集", "貼付", "絵文字", "顔文字", "記号", "最近"};
        DailyTools.Tab[] choices = DailyTools.Tab.values();
        for (int i = 0; i < choices.length; i++) {
            DailyTools.Tab target = choices[i];
            panel.tab(tabs[i], () -> showTools(target));
        }
        switch (tab) {
            case EDIT -> {
                var cursor = panel.row();
                panel.key(cursor, "←", () -> {
                    InputConnection ic = getCurrentInputConnection();
                    if (ic != null && readyForInput(ic)) {
                        adjustingRange = false;
                        multiTap.clear();
                        resolveFinalN(ic);
                        move(ic, false);
                    }
                    showTools(tab);
                });
                panel.key(cursor, selectionOrigin >= 0 ? "選択を終了" : "選択を開始", () -> {
                    syncEditorSelection(getCurrentInputConnection());
                    conversionSelectionStart = conversionSelectionEnd = -1;
                    selectionOrigin = selectionOrigin >= 0 ? -1 : selectionStart;
                    showTools(tab);
                });
                panel.key(cursor, "→", () -> {
                    InputConnection ic = getCurrentInputConnection();
                    if (ic != null && readyForInput(ic)) {
                        adjustingRange = false;
                        multiTap.clear();
                        resolveFinalN(ic);
                        move(ic, true);
                    }
                    showTools(tab);
                });
                var operations = panel.row();
                panel.key(operations, "コピー", () -> editorAction(android.R.id.copy));
                panel.key(operations, "切取", () -> editorAction(android.R.id.cut));
                panel.key(operations, "貼付", () -> editorAction(android.R.id.paste));
                panel.key(operations, "削除", () -> { action(KeyboardView.Action.DELETE); showTools(tab); });
                var conversion = panel.row();
                panel.key(conversion, "範囲 −", () -> adjustSegment(false));
                panel.key(conversion, "範囲 ＋", () -> adjustSegment(true));
                panel.key(conversion, "再変換", this::reconvertSelection);
                panel.key(conversion, "読み", this::restoreReading);
                panel.key(conversion, "全体", () -> focusDraft(draft.whole()));
                var startBoundary = panel.row();
                panel.key(startBoundary, "開始←", () -> adjustStart(false));
                panel.key(startBoundary, "開始→", () -> adjustStart(true));
                panel.key(startBoundary, "前の区切り", () -> navigateSegment(false));
                panel.key(startBoundary, "次の区切り", () -> navigateSegment(true));
            }
            case CLIPBOARD -> clipboardTools(panel);
            case EMOJI -> palette(panel, DailyTools.EMOJI[0].split(" "));
            case FACES -> palette(panel, DailyTools.FACES[0].split(" "));
            case SYMBOLS -> palette(panel, DailyTools.SYMBOLS[0].split(" "));
            case RECENT -> {
                panel.key(panel.row(), "最近使った文字を消去", () -> {
                    data.clearPalette();
                    showTools(tab);
                });
                if (personal()) palette(panel, data.recents().toArray(new String[0]));
            }
        }
        keyboard.showPanel(panel);
    }

    private void editorAction(int id) {
        if (!toolsAllowed()) return;
        InputConnection ic = getCurrentInputConnection();
        if (id != android.R.id.copy && !finishCompositionForSelection(ic)) return;
        try { ic.performContextMenuAction(id); }
        catch (RuntimeException ignored) { /* Preserve the live editor on a rejected operation. */ }
        finally {
            // The clipboard notification can arrive after the editor loses focus.
            if (id == android.R.id.copy || id == android.R.id.cut) protectPrivateClipboard();
        }
        if (id != android.R.id.copy) selectionOrigin = -1;
        syncEditorSelection(ic);
        if (id == android.R.id.paste) keyboard.showPanel(null);
    }

    private int[] wordBoundaries() {
        BreakIterator words = BreakIterator.getWordInstance(Locale.JAPANESE);
        words.setText(draft.text());
        ArrayList<Integer> cuts = new ArrayList<>();
        boolean aligned = boundaryText.equals(draft.text()) && dictionaryBoundaries.length > 1;
        for (int at = words.first(); at != BreakIterator.DONE; at = words.next())
            if (!aligned || at <= boundaryStart || at >= boundaryEnd) cuts.add(at);
        if (aligned) for (int at : dictionaryBoundaries) cuts.add(boundaryStart + at);
        return cuts.stream().mapToInt(Integer::intValue).distinct().sorted().toArray();
    }

    private void retargetFromSelection() {
        int a = editStart(), b = editEnd();
        draft = a != b ? draft.selectRange(a, b)
                : draft.focusAt(a == draft.text().length() ? Math.max(0, a - 1) : a, wordBoundaries(), false);
    }

    @Override public void selectSegment(int offset) {
        resolveFinalN(getCurrentInputConnection());
        if (draft.text().isEmpty()) return;
        int caret = Math.max(0, Math.min(offset, draft.text().length()));
        graphemes.setText(draft.text());
        // A tap inside an emoji belongs to that grapheme, not to the kana after it.
        if (!graphemes.isBoundary(caret)) caret = graphemes.preceding(caret);
        graphemes.setText("");
        CompositionState next = draft.focusAt(caret, wordBoundaries(), false);
        if (next.target().present()) {
            focusDraft(next);
            return;
        }
        InputConnection ic = getCurrentInputConnection();
        EditorRange range = compositionRange();
        if (ic == null || range == null || !range.matches(snapshot(ic))) return;
        if (!selectEditor(ic, anchor + caret, anchor + caret)) {
            recoverEditor(ic, "入力位置を選択できませんでした");
            return;
        }
        draft = next;
        selectionStart = selectionEnd = anchor + caret;
        conversionSelectionStart = conversionSelectionEnd = -1;
        romajiInput = "";
        multiTap.clear();
        rememberSelection();
        refresh();
    }

    @Override public void selectRange(int start, int end) {
        resolveFinalN(getCurrentInputConnection());
        if (draft.text().isEmpty()) return;
        start = Math.max(0, Math.min(start, draft.text().length()));
        end = Math.max(0, Math.min(end, draft.text().length()));
        int a = Math.min(start, end), b = Math.max(start, end);
        // Expand to whole graphemes before requesting a reading interval.
        graphemes.setText(draft.text());
        if (!graphemes.isBoundary(a)) a = graphemes.preceding(a);
        if (!graphemes.isBoundary(b)) b = graphemes.following(b);
        graphemes.setText("");
        CompositionState next = draft.selectRange(a, b);
        // Mixed ranges are valid editing selections even though no converter can consume them.
        selectDraftRange(next, start <= end ? a : b, start <= end ? b : a);
    }

    private void focusDraft(CompositionState next) {
        if (!next.target().present()) return;
        selectDraftRange(next, next.target().start(), next.target().end());
    }

    private void selectDraftRange(CompositionState next, int start, int end) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || draft.text().isEmpty() || !readyForInput(ic)) return;
        EditorRange range = compositionRange();
        if (range == null || !range.matches(snapshot(ic))) {
            recoverEditor(ic, "入力位置を確認できないため変換を解除しました");
            return;
        }
        multiTap.clear();
        romajiInput = "";
        selectionOrigin = -1;
        if (!selectEditor(ic, anchor + start, anchor + end)) {
            recoverEditor(ic, "変換範囲を選択できませんでした");
            return;
        }
        draft = next;
        selectionStart = anchor + start;
        selectionEnd = anchor + end;
        adjustingRange = next.target().present() && !next.target().converted();
        conversionSelectionStart = next.target().present() ? selectionStart : -1;
        conversionSelectionEnd = next.target().present() ? selectionEnd : -1;
        rememberSelection();
        if (keyboard != null) keyboard.showPanel(null);
        refresh();
    }

    private void navigateSegment(boolean right) {
        if (!draft.text().isEmpty()) focusDraft(draft.navigate(right, wordBoundaries()));
    }

    private void adjustSegment(boolean wider) {
        CompositionState.Target span = draft.target();
        if (!span.present() || span.converted()) return;
        int end = boundary(draft.text(), span.end(), wider);
        if (end == span.end() || end <= span.start() || end > span.limit()) return;
        focusDraft(draft.selectRange(span.start(), end));
    }

    private void adjustStart(boolean right) {
        CompositionState.Target span = draft.target();
        if (!span.present() || span.converted()) return;
        int start = boundary(draft.text(), span.start(), right);
        if (start < 0 || start >= span.end()) return;
        focusDraft(draft.selectRange(start, span.end()));
    }

    private void restoreReading() {
        CompositionState.Target span = draft.target();
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || !span.present() || !span.converted()) return;
        int end = span.start() + span.reading().length();
        CompositionState proposed = draft.edit(span.start(), span.end(), span.reading(), end)
                .selectRange(span.start(), end);
        romajiInput = "";
        multiTap.clear();
        writeDraft(ic, proposed, span.start(), end, true);
    }

    private void reconvertSelection() {
        if (!toolsAllowed() || !policy.convert()) return;
        InputConnection ic = getCurrentInputConnection();
        commitRaw();
        EditorRange.Frame frame = snapshot(ic);
        if (frame == null || frame.selectionStart() == frame.selectionEnd()) {
            showToolMessage("本文を選択してから再変換してください。");
            return;
        }
        int start = Math.min(frame.selectionStart(), frame.selectionEnd());
        int end = Math.max(frame.selectionStart(), frame.selectionEnd());
        String selected = frame.slice(start, end);
        if (selected == null || selected.length() > 64 || selected.isEmpty()) {
            showToolMessage("64文字以内の本文を選択してください。");
            return;
        }
        EditorRange range = new EditorRange(start, end, frame.selectionStart(), frame.selectionEnd(),
                contextTail(frame.before(start, 128)), selected);
        selectionStart = frame.selectionStart();
        selectionEnd = frame.selectionEnd();
        reconversion = range;
        long generation = predictionRevision;
        List<DailySuggestions.Entry> entries = dictionary();
        DailySuggestions.Entry recent = lastSelection;
        predictionTask(() -> {
            if (generation != predictionRevision) return;
            String reading = DailySuggestions.normalizeReading(selected);
            if (!isReading(reading)) {
                reading = "";
                if (recent != null && recent.surface().equals(selected)) reading = recent.reading();
                for (DailySuggestions.Entry item : entries) {
                    if (item.surface().equals(selected)) {
                        reading = item.reading();
                        break;
                    }
                }
                if (reading.isEmpty()) {
                    DailyIndex index = loadPredictions();
                    List<DailyIndex.Word> words = index == null ? Collections.emptyList() : index.lookup('r', selected);
                    if (!words.isEmpty()) reading = words.get(0).reading();
                }
            }
            String found = reading;
            main.post(() -> {
                if (generation != predictionRevision || range != reconversion) return;
                if (!isReading(found)) {
                    clearComposition();
                    showToolMessage("読みを特定できません。単語登録で読みを追加できます。");
                    return;
                }
                reconversionReading = found;
                keyboard.showPanel(null);
                refresh();
            });
        }, 0);
    }

    private void showToolMessage(String message) {
        if (!toolsAllowed()) return;
        DailyTools panel = new DailyTools(this);
        panel.tab("編集に戻る", () -> showTools(DailyTools.Tab.EDIT));
        panel.text(message);
        keyboard.showPanel(panel);
    }

    private ClipDescription clipboardDescription() {
        if (clipboard == null) return null;
        try { return clipboard.getPrimaryClipDescription(); }
        catch (RuntimeException ignored) { return null; }
    }

    private void excludeClipboard(ClipDescription description) {
        if (description == null) return;
        long timestamp = description.getTimestamp();
        excludedClipboardTimestamp = timestamp > 0 ? timestamp : Long.MIN_VALUE;
        // Unknown metadata cannot identify the delayed item. Suppress one genuine
        // event, then let a later eligible clipboard change establish new history.
        excludeNextClipboardEvent = timestamp <= 0;
    }

    private void protectPrivateClipboard() {
        if (policy != null && !policy.personalization()) excludeClipboard(clipboardDescription());
    }

    /** Called only for a real clipboard-change event, never to import an old current item. */
    private void captureClipboard() {
        ClipDescription description = clipboardDescription();
        if (policy != null && !policy.personalization()) {
            excludeClipboard(description);
            return;
        }
        if (excludeNextClipboardEvent) {
            excludeNextClipboardEvent = false;
            return;
        }
        if (!toolsAllowed() || !preferences.clipboard() || !isInputViewShown() || diagnosticField()) return;
        if (description == null || !description.hasMimeType("text/plain")
                || description.getTimestamp() > 0 && description.getTimestamp() == excludedClipboardTimestamp
                || (description.getExtras() != null
                    && description.getExtras().getBoolean("android.content.extra.IS_SENSITIVE"))) return;
        ClipData clip;
        try { clip = clipboard.getPrimaryClip(); }
        catch (RuntimeException ignored) { return; }
        if (clip == null || clip.getItemCount() < 1) return;
        ClipDescription actual = clip.getDescription();
        if (actual.getTimestamp() > 0 && actual.getTimestamp() == excludedClipboardTimestamp
                || actual.getExtras() != null && actual.getExtras().getBoolean("android.content.extra.IS_SENSITIVE")) return;
        CharSequence text = clip.getItemAt(0).getText();
        if (text != null) data.captureClip(text.toString(), actual.getTimestamp());
    }

    private void clipboardTools(DailyTools panel) {
        var top = panel.row();
        panel.key(top, "システムから貼付", () -> editorAction(android.R.id.paste));
        if (!policy.personalization() || !preferences.clipboard()) {
            panel.text(!policy.personalization() ? "この入力欄では履歴を保存・表示しません。システムからの貼付は使えます。"
                    : "履歴は設定の「クリップボード履歴」で有効にできます。");
            return;
        }
        List<DailyData.Clip> items = data.clips();
        if (items.isEmpty()) panel.text("クリップボード履歴は空です。");
        InputConnection displayedEditor = getCurrentInputConnection();
        for (DailyData.Clip item : items) {
            var row = panel.row();
            panel.addButton(row, item.text(), () -> {
                // A detached history button must not insert into a later editor or twice.
                if (panel.getParent() != null && displayedEditor == getCurrentInputConnection()) {
                    pasteHistory(item.text());
                }
            }, 3f, 14);
            panel.key(row, item.pinned() ? "解除" : "固定", () -> {
                data.editClip(item, false);
                showTools(DailyTools.Tab.CLIPBOARD);
            });
            panel.key(row, "削除", () -> {
                data.editClip(item, true);
                showTools(DailyTools.Tab.CLIPBOARD);
            });
        }
    }

    /** History paste has the same selection semantics as the editor's system paste. */
    private void pasteHistory(String text) {
        if (!toolsAllowed() || !policy.personalization() || !preferences.clipboard()
                || !policy.allowsDirect(text)) return;
        InputConnection ic = getCurrentInputConnection();
        // Finishing the composing span preserves the actual selection. Do not use
        // commitRaw: its conversion-selection collapse has a different purpose.
        if (!finishCompositionForSelection(ic)) return;
        commitDirect(ic, text);
        keyboard.showPanel(null);
    }

    private void palette(DailyTools panel, String[] items) {
        int columns = toolsTab == DailyTools.Tab.FACES ? 3 : 5;
        android.widget.LinearLayout row = null;
        for (int i = 0; i < items.length; i++) {
            if (i % columns == 0) row = panel.row();
            String text = items[i];
            panel.key(row, text, () -> insertLiteral(text, true));
        }
    }

    private void insertLiteral(String text, boolean palette) {
        if (!toolsAllowed() || !policy.allowsDirect(text)) return;
        InputConnection ic = getCurrentInputConnection();
        resolveFinalN(ic);
        if (reconversion != null) clearComposition();
        multiTap.clear();
        if (palette && toolsTab == DailyTools.Tab.SYMBOLS && mode == Mode.KANA && policy.convert()) {
            typeText(text);
        } else if (!draft.text().isEmpty() && mode == Mode.KANA
                && draft.text().length() - (editEnd() - editStart()) + text.length() <= DRAFT_LIMIT) {
            romajiInput = "";
            editComposition(ic, text);
        } else {
            if (!finishCompositionForSelection(ic)) return;
            commitDirect(ic, text);
        }
        if (palette && personal()) data.rememberPalette(text);
        keyboard.showPanel(null);
    }

    private void commitRaw() {
        InputConnection ic = getCurrentInputConnection();
        resolveFinalN(ic);
        if (!draft.text().isEmpty()) {
            EditorRange range = compositionRange();
            boolean matches = range != null && range.matches(snapshot(ic));
            if (conversionSelectionStart >= 0) {
                recoverySelectionStart = conversionSelectionStart;
                recoverySelectionEnd = conversionSelectionEnd;
            }
            boolean finished = finishEditor(ic);
            if (finished && matches) learnStaged(draft, draft.text().length(), leftContext);
            if (finished) finished = collapseRecoverySelection(ic);
            recoveryPending = !finished;
        }
        clearComposition();
    }

    /** Editing acts on the visible selection, not on a conversion-only selection collapse. */
    private boolean finishCompositionForSelection(InputConnection ic) {
        int origin = selectionOrigin;
        // This is now an explicit editing operation. A rejected candidate may
        // have left recovery pending; finishing that recovery must retain the
        // displayed selection instead of applying candidate-confirmation rules.
        conversionSelectionStart = conversionSelectionEnd = -1;
        recoverySelectionStart = recoverySelectionEnd = -1;
        if (!readyForInput(ic)) return false;
        resolveFinalN(ic);
        if (!readyForInput(ic)) return false;
        boolean finished = true;
        if (!draft.text().isEmpty()) {
            EditorRange range = ownedDraftRange();
            boolean matches = range != null && range.matches(snapshot(ic));
            finished = finishEditor(ic);
            if (finished && matches) learnStaged(draft, draft.text().length(), leftContext);
        }
        clearComposition();
        recoveryPending = !finished;
        syncEditorSelection(ic);
        selectionOrigin = origin >= 0 && (origin == selectionStart || origin == selectionEnd) ? origin : -1;
        return finished;
    }

    private boolean diagnosticField() { return false; }

    private boolean personal() {
        return policy != null && policy.personalization() && !diagnosticField();
    }

    private List<DailySuggestions.Entry> dictionary() {
        return personal() ? data.dictionary() : Collections.emptyList();
    }

    private List<DailySuggestions.Learned> history() {
        return personal() && preferences.learning() ? data.history() : Collections.emptyList();
    }

    private boolean predictionEnabled() { return policy != null && policy.suggestions() && preferences.prediction(); }

    private void invalidatePrediction() {
        ++predictionRevision;
        predictions = Collections.emptyList();
        if (predictionQueue != null) predictionQueue.removeCallbacksAndMessages(null);
    }

    private void clearComposition() {
        adjustingRange = false;
        multiTap.clear();
        romajiInput = "";
        romajiStart = romajiWidth = 0;
        draft = CompositionState.empty();
        requestTarget = null;
        boundaryText = "";
        dictionaryBoundaries = new int[0];
        conversionSelectionStart = conversionSelectionEnd = -1;
        leftContext = "";
        anchor = -1;
        selectionEchoes.clear();
        reconversion = null;
        reconversionReading = "";
        requests.invalidate();
        invalidatePrediction();
        worker.cancel();
        render(null, Collections.emptyList(), status(), true);
    }

    private void refresh() {
        worker.cancel();
        requests.invalidate();
        invalidatePrediction();
        requestTarget = draft.target();
        String reading = reconversion != null ? reconversionReading
                : selectionAllowsTarget(requestTarget) ? requestTarget.reading() : "";
        if (policy == null || !policy.convert() || !isReading(reading)) {
            String message = !draft.text().isEmpty() && selectionStart != selectionEnd && !requestTarget.present()
                    ? "編集範囲を選択中。変換はかなだけを選択してください" : status();
            render(null, Collections.emptyList(), message, true);
            return;
        }
        String left = !policy.context() ? "" : reconversion != null ? reconversion.left()
                : contextTail(leftContext + draft.text().substring(0, requestTarget.start()));
        Request request = requests.publish(reading, left, Mode.KANA);
        String waiting = engineChoice == Choice.RESEARCH && !researchReady ? status() : "";
        render(request, Collections.emptyList(), waiting, true);
        if (engineChoice != Choice.DIRECT) worker.submit(engine, request, this::converted);
        if (predictionEnabled() && reconversion == null && !requestTarget.converted()) {
            EditorRange range = compositionRange();
            if (range != null) schedulePredictions(request, range);
        }
    }

    private ReadingSpan activeSpan() {
        CompositionState.Target target = draft.target();
        return target.present() ? new ReadingSpan(target.start(), target.end(), target.limit())
                : new ReadingSpan(target.start(), target.start(), target.start());
    }

    /** A non-collapsed editor selection must exactly cover the requested display interval. */
    private boolean selectionAllowsTarget(CompositionState.Target target) {
        return target != null && target.present() && (selectionStart == selectionEnd
                || anchor >= 0 && Math.min(selectionStart, selectionEnd) == anchor + target.start()
                && Math.max(selectionStart, selectionEnd) == anchor + target.end());
    }

    private void converted(Request request, List<Candidate> candidates, EngineWorker.Error error) {
        if (!requests.isCurrent(request)) return;
        if (reconversion == null && !selectionAllowsTarget(requestTarget)) {
            refresh();
            return;
        }
        EditorRange expected = reconversion != null ? reconversion : compositionRange();
        InputConnection ic = getCurrentInputConnection();
        EditorRange.Frame live = ic == null ? null : snapshot(ic);
        if (expected != null && live != null && !expected.matches(live)) {
            recoverEditor(ic, "本文の変更を検出したため古い候補を取り消しました");
            return;
        }
        if (error != null) {
            String message = switch (error) {
                case INITIALIZATION -> "エンジンを起動できません";
                case CONVERSION -> "変換できません";
                case TIMED_OUT -> "変換がタイムアウトしました";
            };
            render(request, Collections.emptyList(), message, false);
            markReady(request, true);
            return;
        }
        if (engineChoice == Choice.RESEARCH) researchReady = true;
        render(request, candidates, status(), false);
        markReady(request, false);
    }

    private EditorRange compositionRange() {
        if (anchor < 0 || draft.text().isEmpty() || selectionStart < anchor || selectionEnd < anchor
                || selectionStart > anchor + draft.text().length() || selectionEnd > anchor + draft.text().length()) return null;
        return ownedDraftRange();
    }

    private EditorRange ownedDraftRange() {
        return anchor < 0 || draft.text().isEmpty() ? null : new EditorRange(anchor,
                anchor + draft.text().length(), selectionStart, selectionEnd, leftContext, draft.text());
    }

    private void predictionTask(Runnable job, long delay) {
        if (predictionQueue == null) {
            predictionThread = new HandlerThread("ime-prediction", android.os.Process.THREAD_PRIORITY_BACKGROUND);
            predictionThread.start();
            predictionQueue = new Handler(predictionThread.getLooper());
        }
        predictionQueue.postDelayed(job, delay);
    }

    private DailyIndex loadPredictions() {
        if (completionIndex == null && !completionUnavailable) {
            try (AssetFileDescriptor asset = getAssets().openFd("composition-lookup.bin");
                 FileInputStream stream = asset.createInputStream()) {
                completionIndex = new DailyIndex(stream.getChannel().map(FileChannel.MapMode.READ_ONLY,
                        asset.getStartOffset(), asset.getLength()));
            } catch (IOException ignored) {
                completionUnavailable = true;
            }
        }
        return completionIndex;
    }

    private void schedulePredictions(Request request, EditorRange range) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        long generation = predictionRevision;
        String prefix = request.reading();
        List<DailySuggestions.Entry> entries = dictionary();
        List<DailySuggestions.Learned> previous = history();
        predictionTask(() -> {
            if (generation != predictionRevision) return;
            String left = request.leftContext();
            List<DailySuggestions.Choice> result = DailySuggestions.predict(loadPredictions(), prefix,
                    DailySuggestions.left(left), previous.isEmpty() ? "" : DailyData.contextKey(left),
                    entries, previous);
            if (generation != predictionRevision) return;
            main.post(() -> {
                if (generation != predictionRevision || keyboard == null || policy == null || !policy.suggestions()
                        || ic != getCurrentInputConnection() || !range.matches(snapshot(ic))) return;
                if (!requests.isCurrent(request) || !range.equals(compositionRange())) return;
                predictions = result;
                showMenu(request, false);
            });
        }, 55);
    }

    private static EditorRange.Frame snapshot(InputConnection ic) {
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                SurroundingText text = ic.getSurroundingText(320, 220, 0);
                if (text != null && text.getText() != null && text.getOffset() >= 0) {
                    EditorRange.Frame frame = new EditorRange.Frame(text.getText().toString(), text.getOffset(),
                            text.getOffset() + text.getSelectionStart(), text.getOffset() + text.getSelectionEnd());
                    if (frameContainsSelection(frame)) return frame;
                }
            }
            ExtractedTextRequest query = new ExtractedTextRequest();
            query.hintMaxChars = 600;
            ExtractedText text = ic.getExtractedText(query, 0);
            if (text != null && text.text != null && text.startOffset >= 0 && text.partialStartOffset < 0) {
                EditorRange.Frame frame = new EditorRange.Frame(text.text.toString(), text.startOffset,
                        text.startOffset + text.selectionStart, text.startOffset + text.selectionEnd);
                if (frameContainsSelection(frame)) return frame;
            }
        } catch (RuntimeException ignored) {
            // Some editors restrict surrounding-text queries.
        }
        return null;
    }

    private static String contextTail(String text) {
        return text.substring(text.offsetByCodePoints(text.length(), -Math.min(64, text.codePointCount(0, text.length()))));
    }

    private void learn(DailySuggestions.Choice choice, String left) {
        if (!personal() || choice.kind() == Kind.RAW) return;
        lastSelection = new DailySuggestions.Entry(choice.reading(), choice.surface());
        if (preferences.learning()) data.learn(choice.reading(), choice.surface(), DailyData.contextKey(left));
    }

    private void learnStaged(CompositionState state, int through, String left) {
        if (!personal()) return;
        for (CompositionState.Converted part : state.converted()) {
            if (part.end() <= through) learn(new DailySuggestions.Choice(Kind.CONVERSION,
                    state.text().substring(part.start(), part.end()), part.reading(), 0),
                    contextTail(left + state.text().substring(0, part.start())));
        }
    }

    private void commitReading(InputConnection ic) {
        resolveFinalN(ic);
        commitRaw();
    }

    private boolean replaceRange(InputConnection ic, EditorRange range, String replacement) {
        // Both paths are followed by read-back. A true API result is not an atomicity guarantee.
        if (Build.VERSION.SDK_INT >= 34) return ic.replaceText(range.start(), range.end(), replacement, 1, null);
        batchEditor(ic, true);
        try {
            if (!bindEditor(ic, range.start(), range.end())) return false;
            return commitEditor(ic, replacement);
        } finally { batchEditor(ic, false); }
    }

    private boolean matchesWritten(EditorRange.Frame frame, int start, String left, String value) {
        return frame != null && (left + value).equals(frame.slice(start - left.length(), start + value.length()));
    }

    private void accept(Request request, DailySuggestions.Choice choice, long generation) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || !requests.isCurrent(request) || policy == null || !policy.convert()
                || !readyForInput(ic)) return;
        // The menu before terminal-n resolution describes an earlier reading.
        // Resolve it and let the new generation paint before accepting a choice.
        if (resolveFinalN(ic)) return;
        boolean supplemental = choice.kind() == Kind.COMPLETION || choice.kind() == Kind.DICTIONARY
                || choice.kind() == Kind.LEARNED;
        if (supplemental && generation != predictionRevision) return;
        String value = choice.surface();
        if (value == null || value.isEmpty()) return;
        if (reconversion != null) {
            EditorRange range = reconversion;
            if (!range.matches(snapshot(ic))) {
                recoverEditor(ic, "入力位置が変わったため候補を取り消しました");
                return;
            }
            boolean written;
            try { written = replaceRange(ic, range, value); } catch (RuntimeException ignored) { written = false; }
            if (!written || !matchesWritten(snapshot(ic), range.start(), range.left(), value)) {
                recoverEditor(ic, "再変換の結果を確認できませんでした。本文を確認してください");
                return;
            }
            selectionStart = selectionEnd = range.start() + value.length();
            learn(choice, range.left());
            clearComposition();
            return;
        }
        CompositionState.Target target = draft.target();
        if (!selectionAllowsTarget(target) || !target.equals(requestTarget) || !target.reading().equals(request.reading())) return;
        EditorRange range = compositionRange();
        if (range == null || !range.matches(snapshot(ic))) {
            recoverEditor(ic, "入力位置を確認できないため候補を取り消しました");
            return;
        }
        if (!bindEditor(ic, range.start(), range.end())) {
            recoverEditor(ic, "入力欄が変換範囲の更新を受け付けませんでした");
            return;
        }
        CompositionState selected = draft;
        if (choice.consumed() > 0) {
            if (target.converted() || choice.consumed() >= request.reading().length()
                    || !CompositionState.boundary(request.reading(), choice.consumed())
                    || !request.reading().substring(0, choice.consumed()).equals(choice.reading())) return;
            selected = draft.selectRange(target.start(), target.start() + choice.consumed());
            if (!selected.target().present()) return;
        }
        boolean commitPrefix = selected.canCommitThroughTarget();
        // Completion replaces only the selected display interval, retaining the completed reading.
        String savedReading = isReading(choice.reading()) ? choice.reading() : request.reading();
        CompositionState proposed = selected.applied(value, savedReading);
        int start = anchor;
        String left = leftContext;
        if (!commitPrefix) {
            int caret = proposed.target().end();
            writeDraft(ic, proposed, caret, caret, true);
            return;
        }
        int through = proposed.commitEnd();
        String prefix = proposed.text().substring(0, through);
        CompositionState tail = proposed.tail(through);
        boolean written;
        batchEditor(ic, true);
        try {
            written = tail.text().isEmpty() ? commitEditor(ic, prefix) : ic.setComposingText(decorated(proposed), 1);
        } catch (RuntimeException failure) {
            written = false;
        } finally { batchEditor(ic, false); }
        if (!written || !matchesWritten(snapshot(ic), start, left,
                tail.text().isEmpty() ? prefix : proposed.text())) {
            recoverEditor(ic, tail.text().isEmpty() ? "確定結果を確認できませんでした。本文を確認してください"
                    : "部分変換の結果を確認できませんでした。本文を確認してください");
            return;
        }
        // Rebind only after verifying the replacement; the editor may already display it.
        if (!tail.text().isEmpty() && !bindEditor(ic, start + through, start + proposed.text().length())) {
            recoverEditor(ic, "部分確定に未対応のため表示中の文を確定しました");
            return;
        }
        boolean continueAdjusting = adjustingRange && tail.target().present();
        learnStaged(proposed, through, left);
        clearComposition();
        adjustingRange = continueAdjusting;
        selectionStart = selectionEnd = start + proposed.text().length();
        if (!tail.text().isEmpty()) {
            anchor = start + through;
            leftContext = policy.context() ? contextTail(left + prefix) : "";
            draft = tail;
            selectionEchoes.addLast(new SelectionEcho(start, start + proposed.text().length(),
                    selectionStart, selectionEnd, SystemClock.uptimeMillis()));
            rememberSelection();
        }
        if (!tail.text().isEmpty()) refresh();
    }

    private void markReady(Request req,boolean error) {}

    private String status() {
        if (engineChoice == Choice.DEMO && policy != null && policy.convert()) return "テスト変換";
        if (engineChoice == Choice.RESEARCH && policy != null && policy.convert() && !researchReady) {
            return ModelPreparation.keyboardStatus(!draft.text().isEmpty());
        }
        return "";
    }

    private void render(Request request, List<Candidate> candidates, String status, boolean resetScroll) {
        paintedRequest = null;
        paintedError = false;
        callbackTime = 0;
        menuStatus = status;
        normal = new ArrayList<>();
        if (request != null) {
            List<Candidate> ordered = new ArrayList<>(candidates);
            ordered.removeIf(candidate -> candidate == null || candidate.label() == null || candidate.label().isEmpty());
            ordered.sort(Comparator.comparingInt(Candidate::rank));
            Set<String> seen = new HashSet<>();
            Set<String> prefixSeen = new HashSet<>();
            int fullCount = 0;
            boolean automatic = reconversion == null && !draft.focused() && !draft.target().converted();
            for (Candidate candidate : ordered) {
                String value = requests.apply(request, candidate, request.reading());
                if (value != null && seen.add(value)) {
                    if (reconversion == null && requestTarget != null && !requestTarget.converted()) {
                        int[] cuts = PartialCandidates.boundaries(request, candidate);
                        if (cuts.length > 1 && (!boundaryText.equals(draft.text())
                                || requestTarget.end() - requestTarget.start() > boundaryEnd - boundaryStart)) {
                            boundaryText = draft.text();
                            boundaryStart = requestTarget.start();
                            boundaryEnd = requestTarget.end();
                            dictionaryBoundaries = cuts;
                        }
                    }
                    PartialCandidates.Prefix prefix = automatic ? PartialCandidates.first(request, candidate) : null;
                    if (prefix != null && prefixSeen.size() < 4
                            && prefixSeen.add(prefix.consumed() + ":" + prefix.reading() + ":" + prefix.surface())) {
                        normal.add(new DailySuggestions.Choice(Kind.PARTIAL, prefix.surface(), prefix.reading(),
                                candidate.rank(), prefix.consumed()));
                    }
                    normal.add(new DailySuggestions.Choice(Kind.CONVERSION, value, request.reading(), 0));
                    fullCount++;
                }
                if (fullCount == 12) break;
            }
        }
        showMenu(request, resetScroll);
    }

    private void showMenu(Request request, boolean resetScroll) {
        if (keyboard == null) return;
        keyboard.setComposing(!draft.text().isEmpty() || reconversion != null);
        List<DailySuggestions.Choice> menu;
        long generation = predictionRevision;
        if (request == null) menu = Collections.emptyList();
        else {
            List<DailySuggestions.Learned> learned = history();
            menu = DailySuggestions.menu(request.reading(), normal, predictions, dictionary(), learned,
                    learned.isEmpty() ? "" : DailyData.contextKey(request.leftContext()));
        }
        List<KeyboardView.Suggestion> buttons = new ArrayList<>();
        boolean hasPartial = menu.stream().anyMatch(item -> item.kind() == Kind.PARTIAL);
        for (DailySuggestions.Choice item : menu) {
            String hint = switch (item.kind()) {
                case PARTIAL -> "ここまで: " + item.reading();
                case CONVERSION -> hasPartial ? "全体: " + item.reading() : "";
                case COMPLETION -> "補完 " + item.reading();
                case DICTIONARY -> "登録 " + item.reading();
                case LEARNED -> "履歴";
                default -> "";
            };
            String identity = item.kind().name() + ":" + item.consumed() + ":" + item.reading() + ":" + item.surface();
            buttons.add(new KeyboardView.Suggestion(item.surface(), hint, identity, item.kind(), item.reading(),
                    () -> accept(request, item, generation)));
        }
        keyboard.showCandidates(buttons, menuStatus, resetScroll);
    }

    @Override public void onUpdateSelection(int oldStart, int oldEnd, int start, int end,
                                            int composingStart, int composingEnd) {
        super.onUpdateSelection(oldStart, oldEnd, start, end, composingStart, composingEnd);
        InputConnection ic = getCurrentInputConnection();
        EditorRange.Frame live = ic == null ? null : snapshot(ic);
        // A callback can trail a newer key/selection command, including commands with equal text lengths.
        if (live != null && !sameSelection(live.selectionStart(), live.selectionEnd(), start, end)) return;
        long now = SystemClock.uptimeMillis();
        selectionEchoes.removeIf(echo -> now - echo.time() > 1500);
        final int reportedStart = start, reportedEnd = end;
        boolean echo = selectionEchoes.removeIf(item -> item.anchor() == composingStart && item.end() == composingEnd
                && item.start() == reportedStart && item.finish() == reportedEnd);
        if (echo && !draft.text().isEmpty() && start == selectionStart && end == selectionEnd
                && composingStart == anchor && composingEnd == anchor + draft.text().length()
                && (live == null || compositionRange().matches(live))) return;
        if (echo && !draft.text().isEmpty() && live != null && compositionRange() != null
                && compositionRange().matches(live)) return;
        int priorStart = selectionStart, priorEnd = selectionEnd;
        if (start != priorStart || end != priorEnd) selectionOrigin = -1;
        if (start != conversionSelectionStart || end != conversionSelectionEnd)
            conversionSelectionStart = conversionSelectionEnd = -1;
        selectionStart = start;
        selectionEnd = end;
        if (live == null && start != end && !draft.text().isEmpty()) {
            // Keep the editor's selection; an incomplete snapshot cannot prove a
            // replacement target or a safe grapheme expansion for this draft.
            finishCompositionForSelection(ic);
            return;
        }
        if (live != null && start != end) {
            live = normalizeEditorSelection(ic, live, start, end);
            if (live == null) {
                recoverEditor(ic, "選択範囲を確認できませんでした。本文を確認してください");
                return;
            }
            selectionStart = start = live.selectionStart();
            selectionEnd = end = live.selectionEnd();
        }
        if (draft.text().isEmpty()) {
            if (reconversion != null && !reconversion.matches(live)) clearComposition();
            if (reconversion == null) {
                invalidatePrediction();
                render(null, Collections.emptyList(), status(), true);
            }
            return;
        }
        int expectedEnd = anchor < 0 ? composingEnd : anchor + draft.text().length();
        if (composingStart >= 0 && (anchor < 0 || composingStart == anchor) && composingEnd == expectedEnd
                && start >= composingStart && end >= composingStart && start <= composingEnd && end <= composingEnd) {
            anchor = composingStart;
            EditorRange range = compositionRange();
            if (live != null && (range == null || !range.matches(live))) {
                recoverEditor(ic, "本文の変更を検出したため変換を解除しました");
                return;
            }
            if (priorStart != start || priorEnd != end) {
                multiTap.clear();
                resolveFinalN(ic);
                if (draft.text().isEmpty()) return;
                retargetFromSelection();
                refresh();
            }
            return;
        }
        resolveFinalN(ic);
        recoverEditor(ic, "変換を終了しました");
    }


}
