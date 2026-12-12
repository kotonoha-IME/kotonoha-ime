package jp.imeworkshop.kotonoha;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.Collections;
import java.util.List;
import jp.imeworkshop.kotonoha.engine.ConversionEngine.Mode;

/** Sumire TenKey portrait grid with platform text and drawable controls. */
@SuppressLint("ViewConstructor") // Created by the IME with a key listener.
final class KeyboardView extends LinearLayout {
    enum Action { SETTINGS, LEFT, SYMBOLS, MORE_SYMBOLS, MODE, VARIANT, CAPS_LOCK, DELETE, RIGHT, SPACE, ENTER, TOOLS,
        SHORTEN, WIDEN, PREVIOUS_SEGMENT, NEXT_SEGMENT, WHOLE_RANGE, START_LEFT, START_RIGHT, RESTORE_READING }
    enum LayoutMode { KANA, ROMAJI, LATIN_TWELVE, LATIN_QWERTY, NUMBER }
    interface Keys {
        void type(String text);
        void tapGroup(String group, String direct);
        void action(Action action);
        void picker();
        default void selectLayout(LayoutMode layout) {}
        default void selectSegment(int offset) {}
        default void selectRange(int start, int end) {}
    }
    record Suggestion(String label, String hint, String id, DailySuggestions.Kind kind, String reading, Runnable select) {}

    private static final int INK = 0xff18342e;
    private static final int MUTED = 0xff4d6d64;
    private static final int ACCENT = 0xff155c4d;
    private static final int PAPER = 0xfff7faf7;
    private static final int PANEL = 0xffe4eee8;
    private static final int EDGE = 0xffbbd0c5;
    private static final String[] SYMBOLS = {
            "!¡‼?¿", "…・〜;:", "()[]<", "{}>=+", "@#&_$", "「」『』\"", "*%×÷=",
            "/\\|¥€", "_-~^`", "", "'\"‘’°", ",.;:_"
    };

    private final Keys keys;
    private final HorizontalScrollView strip;
    private final LinearLayout candidates;
    private final ScrollView candidateList;
    private final FrameLayout top, body, toolPanel;
    private final LinearLayout candidateListItems, keyGrid, latinGrid, candidateBar, autofillItems;
    private final HorizontalScrollView autofillStrip;
    private final Button expand;
    private final Button tools;
    private final LinearLayout layoutBar;
    private final Button[] layoutButtons = new Button[LayoutMode.values().length];
    private final java.util.ArrayList<FlickTouch> flickTouches = new java.util.ArrayList<>();
    private EditorPolicy editorPolicy;
    private boolean numberOnly;
    private int interactionGeneration, touchGeneration = -1;
    private boolean touchActive;
    private final Button[] center = new Button[12];
    private final Button switchMode;
    private final Button switchSymbols;
    private final Button variant;
    private final Button space;
    private final Button enter;
    private Button deleteKey, repeatingDelete, latinEnter, latinSpace;
    private int keyHeight;
    private int widthPercent = 100, side;
    private Mode mode = Mode.KANA;
    private boolean symbols;
    private boolean upper;
    private boolean capsLock, moreSymbols, qwerty, romaji, lockedMode, pinOnly;
    private boolean numberLine, toggleKana;
    private boolean guides = true;
    private boolean composing;
    private List<Suggestion> shown = Collections.emptyList();
    private boolean expanded;
    private final Runnable repeatDelete = new Runnable() {
        @Override public void run() {
            if (repeatingDelete == null || !repeatingDelete.isShown() || !repeatingDelete.isPressed()) return;
            keys.action(Action.DELETE);
            postDelayed(this, 75);
        }
    };
    private int activeSuggestion = -1;
    private float threshold;
    private String editorAction = "改行";

    @SuppressLint("ClickableViewAccessibility") // Taps call Button.performClick, including accessibility clicks.
    KeyboardView(Context context, Keys keys) {
        super(context);
        this.keys = keys;
        setOrientation(VERTICAL);
        setBackgroundColor(PANEL);
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        setPadding(dp(4), dp(3), dp(4), dp(4));
        setMotionEventSplittingEnabled(true);

        strip = new HorizontalScrollView(context);
        strip.setFillViewport(false);
        strip.setHorizontalScrollBarEnabled(false);
        candidates = new LinearLayout(context);
        candidates.setGravity(Gravity.CENTER_VERTICAL);
        strip.addView(candidates, new HorizontalScrollView.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
        candidateBar = new LinearLayout(context);
        candidateBar.setGravity(Gravity.CENTER_VERTICAL);
        candidateBar.addView(strip, new LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));
        expand = button(false, false);
        expand.setVisibility(GONE);
        expand.setOnClickListener(v -> setExpanded(!expanded));
        candidateBar.addView(expand, new LayoutParams(dp(44), dp(40)));
        tools = button(false, false);
        tools.setText("道具");
        tools.setContentDescription("編集、クリップボード、絵文字");
        tools.setOnClickListener(v -> keys.action(Action.TOOLS));
        candidateBar.addView(tools, new LayoutParams(dp(46), dp(40)));
        top = new FrameLayout(context);
        top.addView(candidateBar, new FrameLayout.LayoutParams(-1, -1));
        autofillStrip = new HorizontalScrollView(context);
        autofillStrip.setHorizontalScrollBarEnabled(false);
        autofillItems = new LinearLayout(context);
        autofillItems.setGravity(Gravity.CENTER_VERTICAL);
        autofillStrip.addView(autofillItems, new HorizontalScrollView.LayoutParams(-2, -1));
        autofillStrip.setVisibility(GONE);
        top.addView(autofillStrip, new FrameLayout.LayoutParams(-1, -1));
        addView(top, new LayoutParams(LayoutParams.MATCH_PARENT, dp(40)));
        // Each layout can be reached directly while a sentence remains in progress.
        // No setting page, mode cycling or long press is required to discover it.
        layoutBar = new LinearLayout(context);
        layoutBar.setGravity(Gravity.CENTER_VERTICAL);
        layoutBar.setBaselineAligned(false);
        String[] layoutLabels = {"かな", "ローマ字", "ABC連打", "QWERTY", "123"};
        String[] layoutNames = {"日本語12キーへ切り替え", "日本語のローマ字QWERTYへ切り替え",
                "英字の携帯配列へ切り替え", "英字QWERTYへ切り替え", "数字テンキーへ切り替え"};
        for (LayoutMode layout : LayoutMode.values()) {
            Button select = button(false, false);
            select.setText(layoutLabels[layout.ordinal()]);
            select.setContentDescription(layoutNames[layout.ordinal()]);
            select.setSingleLine();
            select.setAutoSizeTextTypeUniformWithConfiguration(10, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
            select.setOnClickListener(v -> {
                resetInteraction();
                keys.selectLayout(layout);
            });
            layoutButtons[layout.ordinal()] = select;
            addKey(layoutBar, select, 1f, 2);
        }
        addView(layoutBar, new LayoutParams(LayoutParams.MATCH_PARENT, dp(38)));

        keyHeight = getResources().getConfiguration().orientation == 2 ? 43 : 57;
        body = new FrameLayout(context);
        addView(body, new LayoutParams(LayoutParams.MATCH_PARENT, dp(4 * keyHeight)));
        keyGrid = new LinearLayout(context);
        keyGrid.setOrientation(VERTICAL);
        keyGrid.setMotionEventSplittingEnabled(true);
        body.addView(keyGrid, new FrameLayout.LayoutParams(-1, -1));
        latinGrid = new LinearLayout(context);
        latinGrid.setOrientation(VERTICAL);
        latinGrid.setMotionEventSplittingEnabled(true);
        latinGrid.setVisibility(GONE);
        body.addView(latinGrid, new FrameLayout.LayoutParams(-1, -1));
        candidateList = new ScrollView(context);
        candidateListItems = new LinearLayout(context);
        candidateListItems.setOrientation(VERTICAL);
        candidateList.addView(candidateListItems);
        candidateList.setVisibility(GONE);
        body.addView(candidateList, new FrameLayout.LayoutParams(-1, -1));
        toolPanel = new FrameLayout(context);
        toolPanel.setVisibility(GONE);
        body.addView(toolPanel, new FrameLayout.LayoutParams(-1, -1));

        Action[] left = {Action.SETTINGS, Action.LEFT, Action.SYMBOLS, Action.MODE};
        String[] leftLabels = {"設定", "←", "記号", "かな"};
        String[] leftNames = {"設定", "カーソル左", "記号", "入力モード"};
        Action[] right = {Action.DELETE, Action.RIGHT, Action.SPACE, Action.ENTER};
        String[] rightLabels = {"⌫", "→", "空白", "改行"};
        String[] rightNames = {"削除", "カーソル右", "空白", "改行"};
        Button lastMode = null, lastSymbols = null, lastVariant = null, lastSpace = null, lastEnter = null;
        for (int row = 0; row < 4; row++) {
            LinearLayout line = new LinearLayout(context);
            line.setMotionEventSplittingEnabled(true);
            keyGrid.addView(line, new LayoutParams(LayoutParams.MATCH_PARENT, dp(keyHeight)));
            Button side = action(line, leftLabels[row], leftNames[row], left[row], false);
            if (row == 2) lastSymbols = side;
            if (row == 3) {
                lastMode = side;
                side.setOnLongClickListener(v -> { keys.picker(); return true; });
            }
            for (int col = 0; col < 3; col++) {
                int index = row * 3 + col;
                if (index == 9) {
                    lastVariant = action(line, "゛小", "濁点・半濁点・小文字",
                            Action.VARIANT, false);
                } else {
                    Button b = button(false, true);
                    center[index] = b;
                    addKey(line, b);
                    b.setOnClickListener(v -> emit(index, SumireKeys.TAP));
                    FlickTouch touch = new FlickTouch(index, b);
                    flickTouches.add(touch);
                    b.setOnTouchListener(touch);
                }
            }
            Button control = action(line, rightLabels[row], rightNames[row], right[row], row == 3);
            if (row == 0) {
                deleteKey = control;
                enableDeleteRepeat(control);
            }
            if (row == 2) {
                lastSpace = control;
                control.setOnLongClickListener(v -> { keys.picker(); return true; });
            }
            if (row == 3) lastEnter = control;
        }
        switchMode = lastMode;
        switchSymbols = lastSymbols;
        variant = lastVariant;
        space = lastSpace;
        enter = lastEnter;
        refreshKeys();
    }

    void configure(Mode mode, boolean symbols, boolean moreSymbols, boolean upper, boolean capsLock, boolean romaji,
                   EditorPolicy policy, KeyboardPreferences preferences) {
        boolean newNumberLine = mode == Mode.NUMBER && !preferences.numberPad() && (policy == null || !policy.numberOnly());
        boolean newQwerty = romaji || newNumberLine
                || (mode == Mode.LATIN && (preferences.latinQwerty() || policy != null && !policy.composing()));
        boolean newLockedMode = policy != null && policy.numberOnly();
        boolean layoutChanged = newQwerty && (!qwerty || this.upper != upper || this.capsLock != capsLock
                || this.symbols != symbols || this.moreSymbols != moreSymbols || lockedMode != newLockedMode
                || this.romaji != romaji || this.mode != mode || numberLine != newNumberLine);
        this.mode = mode;
        this.symbols = symbols;
        this.upper = upper;
        this.capsLock = capsLock;
        this.moreSymbols = moreSymbols;
        qwerty = newQwerty;
        this.romaji = romaji;
        numberLine = newNumberLine;
        lockedMode = newLockedMode;
        pinOnly = policy != null && policy.pinOnly();
        numberOnly = policy != null && policy.numberOnly();
        editorPolicy = policy;
        tools.setVisibility(policy != null && !policy.sensitive() ? VISIBLE : GONE);
        int defaultHeight = getResources().getConfiguration().orientation == 2 ? 43 : 57;
        keyHeight = defaultHeight * preferences.height() / 100;
        side = preferences.side();
        widthPercent = preferences.effectiveWidth();
        toggleKana = preferences.toggleKana();
        guides = preferences.guides();
        threshold = SumireKeys.threshold(preferences.sensitivity(),
                ViewConfiguration.get(getContext()).getScaledTouchSlop());
        refreshKeys();
        refreshLayoutBar();
        if (layoutChanged) rebuildLatinGrid();
        updateGeometry();
        updateGridVisibility();
    }

    private void refreshLayoutBar() {
        LayoutMode active = switch (mode) {
            case KANA -> romaji ? LayoutMode.ROMAJI : LayoutMode.KANA;
            case LATIN -> qwerty ? LayoutMode.LATIN_QWERTY : LayoutMode.LATIN_TWELVE;
            case NUMBER -> LayoutMode.NUMBER;
        };
        for (LayoutMode layout : LayoutMode.values()) {
            Button button = layoutButtons[layout.ordinal()];
            boolean allowed = !numberOnly || layout == LayoutMode.NUMBER;
            if (editorPolicy != null && !editorPolicy.composing() && !numberOnly) {
                allowed = layout == LayoutMode.LATIN_QWERTY || layout == LayoutMode.NUMBER;
            }
            boolean selected = !symbols && layout == active;
            button.setEnabled(allowed);
            button.setAlpha(allowed ? 1f : 0.38f);
            button.setSelected(selected);
            button.setTextColor(selected ? Color.WHITE : INK);
            button.setBackground(keyBackground(selected, false));
        }
    }

    void editorAction(String label) {
        editorAction = label;
        refreshActionLabels();
    }

    void setComposing(boolean composing) {
        this.composing = composing;
        updateAutofillVisibility();
        refreshActionLabels();
    }

    private void refreshActionLabels() {
        String spaceLabel = composing && mode == Mode.KANA ? "変換" : "空白";
        String enterLabel = composing ? "確定" : editorAction;
        space.setText(spaceLabel);
        space.setContentDescription(spaceLabel);
        enter.setText(enterLabel);
        enter.setContentDescription(enterLabel);
        if (latinEnter != null) {
            latinEnter.setText(enterLabel);
            latinEnter.setContentDescription(enterLabel);
        }
        if (latinSpace != null) {
            latinSpace.setText(spaceLabel);
            latinSpace.setContentDescription(spaceLabel);
        }
    }

    void showInlineAutofill(List<View> items) {
        autofillItems.removeAllViews();
        autofillStrip.scrollTo(0, 0);
        for (View view : items) {
            LayoutParams slot = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            slot.setMargins(dp(3), 0, dp(3), 0);
            autofillItems.addView(view, slot);
        }
        updateAutofillVisibility();
    }

    private void updateAutofillVisibility() {
        boolean visible = !composing && !panelOpen() && autofillItems.getChildCount() > 0;
        autofillStrip.setVisibility(visible ? VISIBLE : GONE);
        candidateBar.setVisibility(visible ? INVISIBLE : VISIBLE);
    }

    /** Horizontal candidate strip with the current reading available as a selectable fallback. */
    void showCandidates(List<Suggestion> suggestions, String status, boolean resetScroll) {
        String highlighted = !resetScroll && activeSuggestion >= 0 ? shown.get(activeSuggestion).id() : null;
        shown = suggestions;
        activeSuggestion = -1;
        candidates.removeAllViews();
        for (Suggestion item : suggestions) {
            Button b = suggestion(item);
            if (item.id().equals(highlighted)) {
                activeSuggestion = candidates.getChildCount();
                highlight(b, true);
            }
            b.setMinWidth(dp(55));
            b.setMaxWidth(dp(340));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, dp(36));
            p.setMargins(dp(2), 0, dp(2), 0);
            candidates.addView(b, p);
        }
        if (status != null && !status.isEmpty()) {
            TextView notice = new TextView(getContext());
            notice.setTextColor(MUTED);
            notice.setTextSize(13);
            notice.setText(status);
            notice.setPadding(dp(9), 0, dp(9), 0);
            candidates.addView(notice);
        }
        expand.setVisibility(suggestions.size() > 1 ? VISIBLE : GONE);
        if (resetScroll || suggestions.size() < 2) setExpanded(false);
        else if (expanded) populateList();
        if (resetScroll) strip.scrollTo(0, 0);
    }

    private Button suggestion(Suggestion item) {
        Button button = button(false, true);
        button.setTextSize(16);
        button.setPadding(dp(13), 0, dp(13), 0);
        button.setText(item.label());
        if (!item.hint().isEmpty()) button.setTextColor(ACCENT);
        button.setSingleLine();
        button.setEllipsize(android.text.TextUtils.TruncateAt.END);
        button.setOnClickListener(v -> item.select().run());
        return button;
    }

    boolean panelOpen() { return toolPanel.getVisibility() == VISIBLE; }
    boolean candidateListOpen() { return expanded; }

    void showPanel(View view) {
        toolPanel.removeAllViews();
        if (view != null) {
            setExpanded(false);
            toolPanel.addView(view, new FrameLayout.LayoutParams(-1, -1));
        }
        toolPanel.setVisibility(view == null ? GONE : VISIBLE);
        tools.setText(view == null ? "道具" : "閉じる");
        updateGridVisibility();
        updateAutofillVisibility();
    }

    void resetInteraction() {
        ++interactionGeneration;
        if (touchActive) {
            touchActive = false;
            long now = android.os.SystemClock.uptimeMillis();
            MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0, 0, 0);
            try { super.dispatchTouchEvent(cancel); } finally { cancel.recycle(); }
        }
        for (FlickTouch touch : flickTouches) touch.cancel(false);
        removeCallbacks(repeatDelete);
        repeatingDelete = null;
        refreshKeys();
        setExpanded(false);
        showPanel(null);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            touchGeneration = interactionGeneration;
            touchActive = true;
        } else if (touchGeneration != interactionGeneration) {
            return true;
        }
        // A click may switch fields or layouts synchronously. Its completed UP
        // must not trigger a nested CANCEL on the dispatch that is already ending.
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) touchActive = false;
        return super.dispatchTouchEvent(event);
    }

    @Override protected void onDetachedFromWindow() {
        resetInteraction();
        super.onDetachedFromWindow();
    }

    private void setExpanded(boolean value) {
        if (value && panelOpen()) showPanel(null);
        expanded = value;
        expand.setText(value ? "▴" : "▾");
        expand.setContentDescription(value ? "候補一覧を閉じる" : "候補一覧を開く");
        candidateList.setVisibility(value ? VISIBLE : GONE);
        updateGridVisibility();
        if (value) {
            populateList();
            candidateList.scrollTo(0, 0);
        } else {
            candidateListItems.removeAllViews();
        }
    }

    private void updateGridVisibility() {
        keyGrid.setVisibility(!expanded && !panelOpen() && !qwerty ? VISIBLE : GONE);
        latinGrid.setVisibility(!expanded && !panelOpen() && qwerty ? VISIBLE : GONE);
    }

    private void updateGeometry() {
        int available = Math.max(1, getWidth() - getPaddingLeft() - getPaddingRight());
        int width = getWidth() == 0 || widthPercent == 100 ? LayoutParams.MATCH_PARENT : available * widthPercent / 100;
        int gravity = side == 1 ? Gravity.LEFT : side == 2 ? Gravity.RIGHT : Gravity.CENTER_HORIZONTAL;
        sizePanel(top, width, dp(40), gravity);
        sizePanel(layoutBar, width, dp(38), gravity);
        sizePanel(body, width, dp(4 * keyHeight), gravity);
        for (LinearLayout grid : new LinearLayout[]{keyGrid, latinGrid}) {
            for (int i = 0; i < grid.getChildCount(); i++) {
                View row = grid.getChildAt(i);
                if (row.getLayoutParams().height != dp(keyHeight)) {
                    row.setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, dp(keyHeight)));
                }
            }
        }
    }

    private void sizePanel(View view, int width, int height, int gravity) {
        LayoutParams params = (LayoutParams) view.getLayoutParams();
        if (params.width == width && params.height == height && params.gravity == gravity) return;
        params.width = width;
        params.height = height;
        params.gravity = gravity;
        view.setLayoutParams(params);
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        if (w != oldW) post(this::updateGeometry);
    }

    private void rebuildLatinGrid() {
        latinGrid.removeAllViews();
        boolean letters = !symbols && !numberLine;
        List<String> rows = numberLine && !symbols ? List.of("1234567890", "+-.,*/()", "#%")
                : LatinKeys.rows(symbols, moreSymbols, upper);
        for (int index = 0; index < rows.size(); index++) {
            LinearLayout line = latinLine();
            if (index == 2 && letters) {
                if (romaji) addKey(line, invisibleKey(), 1.35f, 1);
                else {
                    Button shift = latinAction(line, capsLock ? "⇪" : "⇧",
                            capsLock ? "大文字固定を解除" : upper ? "小文字に戻す" : "次を大文字", Action.VARIANT, 1.35f);
                    shift.setSelected(upper);
                    shift.setOnLongClickListener(v -> { keys.action(Action.CAPS_LOCK); return true; });
                }
            }
            if (index == 1 && !symbols) latinAction(line, "←", "カーソル左", Action.LEFT, 0.7f);
            String row = rows.get(index);
            for (int i = 0; i < row.length(); i++) latinCharacter(line, String.valueOf(row.charAt(i)));
            if (index == 1 && !symbols) latinAction(line, "→", "次の文字・カーソル右", Action.RIGHT, 0.7f);
            if (index == 2) {
                enableDeleteRepeat(latinAction(line, "⌫", "削除", Action.DELETE, 1.35f));
            }
        }
        LinearLayout bottom = latinLine();
        String modeLabel = lockedMode ? "設定" : mode == Mode.KANA ? "ABC" : mode == Mode.LATIN ? "123" : "かな";
        Button modeKey = latinAction(bottom, modeLabel, lockedMode ? "設定" : mode == Mode.KANA ? "英字入力"
                        : mode == Mode.LATIN ? "数字入力" : "日本語入力",
                lockedMode ? Action.SETTINGS : Action.MODE, 1.25f);
        modeKey.setOnLongClickListener(v -> { keys.picker(); return true; });
        latinAction(bottom, symbols ? "ABC" : "?123", symbols ? "英字に戻る" : "数字と記号", Action.SYMBOLS, 1.30f);
        if (symbols) latinAction(bottom, moreSymbols ? "?!" : "[]", "記号ページ切替", Action.MORE_SYMBOLS, 1f);
        else if (romaji) {
            Button comma = latinCharacter(bottom, "、");
            comma.setOnLongClickListener(v -> { keys.type("'"); return true; });
        } else latinCharacter(bottom, "@");
        latinSpace = latinAction(bottom, "空白", "空白", Action.SPACE, 3.3f);
        latinSpace.setOnLongClickListener(v -> { keys.picker(); return true; });
        if (romaji && !symbols) {
            latinCharacter(bottom, "ー");
            latinCharacter(bottom, "。");
        } else latinCharacter(bottom, ".");
        latinEnter = latinAction(bottom, editorAction, editorAction, Action.ENTER, 1.45f);
        refreshActionLabels();
    }

    private LinearLayout latinLine() {
        LinearLayout line = new LinearLayout(getContext());
        line.setBaselineAligned(false);
        line.setGravity(Gravity.CENTER);
        line.setMotionEventSplittingEnabled(true);
        latinGrid.addView(line, new LayoutParams(LayoutParams.MATCH_PARENT, dp(keyHeight)));
        return line;
    }

    private Button invisibleKey() {
        Button space = button(false, false);
        space.setVisibility(INVISIBLE);
        space.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        return space;
    }

    private Button latinCharacter(LinearLayout line, String text) {
        Button b = button(false, true);
        b.setTextSize(18);
        b.setText(text);
        b.setOnClickListener(v -> keys.type(text));
        addKey(line, b, 1f, 1);
        return b;
    }

    private Button latinAction(LinearLayout line, String label, String description, Action action, float weight) {
        Button b = button(action == Action.ENTER, false);
        b.setTextSize(13);
        b.setSingleLine();
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setText(label);
        b.setContentDescription(description);
        b.setOnClickListener(v -> keys.action(action));
        addKey(line, b, weight, 1);
        return b;
    }

    @SuppressLint("ClickableViewAccessibility")
    private void enableDeleteRepeat(Button button) {
        button.setOnLongClickListener(v -> {
            keys.action(Action.DELETE);
            removeCallbacks(repeatDelete);
            repeatingDelete = button;
            postDelayed(repeatDelete, 75);
            return true;
        });
        button.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (repeatingDelete == button && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
                removeCallbacks(repeatDelete);
                repeatingDelete = null;
            }
            return false;
        });
    }

    private void populateList() {
        candidateListItems.removeAllViews();
        for (int index = 0; index < shown.size(); index++) {
            Suggestion item = shown.get(index);
            Button row = suggestion(item);
            row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            if (index == activeSuggestion) highlight(row, true);
            candidateListItems.addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, dp(44)));
        }
    }

    @Override protected void dispatchDraw(android.graphics.Canvas canvas) {
        super.dispatchDraw(canvas);

    }

    // The on-device normal-route check reads the actual buttons and tests prefix operations separately.










    // Sends app-local touch events to the very same key Button / flick listener as a finger.


    boolean nextCandidate() {
        if (shown.isEmpty()) return false;
        if (activeSuggestion >= 0) {
            highlight((Button) candidates.getChildAt(activeSuggestion), false);
        }
        activeSuggestion = (activeSuggestion + 1) % shown.size();
        Button current = (Button) candidates.getChildAt(activeSuggestion);
        highlight(current, true);
        strip.scrollTo(current.getLeft(), 0);
        if (expanded) {
            populateList();
            candidateList.scrollTo(0, dp(44 * activeSuggestion));
        }
        return true;
    }

    private void highlight(Button button, boolean active) {
        button.setTextColor(active ? Color.WHITE : INK);
        button.setBackground(keyBackground(active, true));
    }

    boolean confirmHighlighted() {
        if (activeSuggestion < 0) return false;
        shown.get(activeSuggestion).select().run();
        return true;
    }

    private String row(int key) {
        if (pinOnly) {
            if (key < 9) return String.valueOf(key + 1);
            return key == 10 ? "0" : "";
        }
        if (symbols) return SYMBOLS[key];
        String group = switch (mode) {
            case KANA -> SumireKeys.KANA[key];
            case LATIN -> SumireKeys.LATIN[key];
            case NUMBER -> SumireKeys.NUMBER[key];
        };
        if (numberOnly && editorPolicy != null) {
            if (editorPolicy.inputClass() == android.text.InputType.TYPE_CLASS_PHONE && key == 11) group = "#,;()";
            if (editorPolicy.inputClass() == android.text.InputType.TYPE_CLASS_DATETIME && key == 11) group = "/-:. ";
            StringBuilder allowed = new StringBuilder();
            for (int i = 0; i < group.length(); i++) {
                char c = group.charAt(i);
                allowed.append(editorPolicy.allowsDirect(String.valueOf(c)) ? c : '\0');
            }
            group = allowed.toString();
            if (group.replace("\0", "").isEmpty()) return "";
        }
        return group;
    }

    private void refreshKeys() {
        for (int i = 0; i < center.length; i++) {
            if (center[i] == null) continue;
            String text = row(i);
            String primary = SumireKeys.value(text, SumireKeys.TAP, upper);
            String sub = text.isEmpty() ? "" : text.substring(1).replace("\u0000", "");
            center[i].setEnabled(!text.isEmpty());
            center[i].setGravity(Gravity.CENTER);
            center[i].setText(guides && !sub.isEmpty() ? primary + "\n" + sub : primary);
            if (guides && !sub.isEmpty()) {
                android.text.SpannableString s = new android.text.SpannableString(center[i].getText());
                s.setSpan(new android.text.style.RelativeSizeSpan(0.55f), primary.length() + 1,
                        s.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                center[i].setText(s);
            }
            String input = mode == Mode.LATIN && !symbols ? "、連打またはフリック "
                    : mode == Mode.KANA && toggleKana && !symbols ? "、フリック／連打 " : "、フリック ";
            center[i].setContentDescription(sub.isEmpty() ? primary : primary + input + sub);
        }
        switchMode.setText(switch (mode) {
            case KANA -> "ABC";
            case LATIN -> "123";
            case NUMBER -> numberOnly ? "123" : "かな";
        });
        switchMode.setEnabled(!numberOnly);
        switchSymbols.setEnabled(!numberOnly);
        space.setEnabled(!numberOnly || editorPolicy != null && editorPolicy.allowsDirect(" "));
        variant.setText(pinOnly || symbols ? "" : switch (mode) {
            case KANA -> "゛小";
            case LATIN -> upper ? "⇧" : "↑";
            case NUMBER -> "*";
        });
        variant.setEnabled(!pinOnly && !symbols && (!numberOnly || editorPolicy.allowsDirect("*")));
        variant.setContentDescription(switch (mode) {
            case KANA -> "濁点・半濁点・小文字";
            case LATIN -> "大文字と小文字";
            case NUMBER -> "アスタリスク";
        });
    }

    private void emit(int index, int direction) {
        String group = row(index);
        String value = SumireKeys.value(group, direction, upper && !symbols);
        if (value.isEmpty()) return;
        if (direction == SumireKeys.TAP && !symbols && (mode == Mode.LATIN || mode == Mode.KANA && toggleKana)) {
            keys.tapGroup(SumireKeys.tapGroup(group, mode == Mode.KANA, upper), value);
        } else keys.type(value);
    }

    private final class FlickTouch implements android.view.View.OnTouchListener {
        private final int index;
        private final Button button;
        private CharSequence guide;
        private float downX, downY;
        private int pointer = -1, generation = -1;

        FlickTouch(int index, Button button) { this.index = index; this.button = button; }

        private void cancel(boolean restoreGuide) {
            if (restoreGuide && generation == interactionGeneration && guide != null) button.setText(guide);
            pointer = generation = -1;
            guide = null;
            button.setPressed(false);
        }

        @Override public boolean onTouch(android.view.View view, MotionEvent event) {
            int action = event.getActionMasked();
            int eventIndex = event.getActionIndex();
            if (action == MotionEvent.ACTION_DOWN) {
                cancel(false);
                generation = interactionGeneration;
                pointer = event.getPointerId(0);
                downX = event.getX();
                downY = event.getY();
                guide = button.getText();
                button.setPressed(true);
                return true;
            }
            if (generation != interactionGeneration || pointer < 0) {
                cancel(false);
                return true;
            }
            if (action == MotionEvent.ACTION_CANCEL) {
                cancel(true);
            } else if (action == MotionEvent.ACTION_MOVE && event.findPointerIndex(pointer) >= 0) {
                int p = event.findPointerIndex(pointer);
                int direction = SumireKeys.direction(event.getX(p) - downX, event.getY(p) - downY, threshold);
                String output = SumireKeys.value(row(index), direction, upper && !symbols);
                button.setText(direction == SumireKeys.TAP || output.isEmpty() ? guide : output);
            } else if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP)
                    && event.getPointerId(eventIndex) == pointer) {
                int direction = SumireKeys.direction(event.getX(eventIndex) - downX,
                        event.getY(eventIndex) - downY, threshold);
                cancel(true);
                if (direction == SumireKeys.TAP) button.performClick();
                else emit(index, direction);
            }
            return true;
        }
    }

    private Button action(LinearLayout line, String label, String description, Action action, boolean main) {
        Button b = button(main, false);
        b.setText(label);
        b.setContentDescription(description);
        b.setOnClickListener(v -> keys.action(action));
        addKey(line, b);
        return b;
    }

    private void addKey(LinearLayout line, Button b) {
        addKey(line, b, 1f, 2);
    }

    private void addKey(LinearLayout line, Button b, float weight, int margin) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, weight);
        p.setMargins(dp(margin), dp(2), dp(margin), dp(2));
        line.addView(b, p);
    }

    private Button button(boolean main, boolean character) {
        Button b = new Button(getContext(), null, android.R.attr.borderlessButtonStyle);
        b.setAllCaps(false);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(0, 0, 0, 0);
        b.setTypeface(Typeface.DEFAULT, character ? Typeface.NORMAL : Typeface.BOLD);
        b.setTextSize(character ? 21 : 15);
        b.setTextColor(main ? Color.WHITE : INK);
        b.setBackground(keyBackground(main, character));
        return b;
    }

    private RippleDrawable keyBackground(boolean main, boolean character) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(main ? ACCENT : character ? PAPER : 0xffd2e1d9);
        shape.setCornerRadius(dp(8));
        shape.setStroke(dp(1), main ? ACCENT : EDGE);
        return new RippleDrawable(ColorStateList.valueOf(0x33155c4d), shape, null);
    }

    private int dp(int size) { return Math.round(size * getResources().getDisplayMetrics().density); }
}
