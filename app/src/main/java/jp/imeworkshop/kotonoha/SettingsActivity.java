package jp.imeworkshop.kotonoha;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import jp.imeworkshop.kotonoha.engine.ModelPreparation;
import jp.imeworkshop.kotonoha.engine.EngineRegistry;
import jp.imeworkshop.kotonoha.engine.EngineRegistry.Choice;

public final class SettingsActivity extends Activity {
    private LinearLayout content;
    private KeyboardPreferences preferences;
    private DailyData data;
    private TextView modelStatus;
    private Button retryModel;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable updateModel = new Runnable() {
        @Override public void run() {
            boolean research = preferences.engine() == Choice.RESEARCH;
            modelStatus.setText(research ? ModelPreparation.settingsStatus() : "かな直接入力");
            retryModel.setVisibility(research && ModelPreparation.failed() ? View.VISIBLE : View.GONE);
            main.postDelayed(this, 500);
        }
    };

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        preferences = new KeyboardPreferences(this);
        data = new DailyData(this);
        ScrollView page = new ScrollView(this);
        page.setFillViewport(true);
        page.setBackgroundColor(0xfff7faf7);
        page.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets edges = insets.getInsets(WindowInsets.Type.systemBars());
                v.setPadding(edges.left, edges.top, edges.right, edges.bottom);
            }
            return insets;
        });
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(16), dp(20), dp(20));
        page.addView(content);
        setContentView(page);

        if (preferences.engine() == Choice.RESEARCH) ModelPreparation.onModelSelected(this);
        heading(getString(R.string.app_name), 26);
        button("Android のキーボード設定を開く", () ->
                startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        button("使用するキーボードを選ぶ", () -> {
            InputMethodManager manager = getSystemService(InputMethodManager.class);
            if (manager != null) manager.showInputMethodPicker();
        });

        heading("変換エンジン", 19);
        List<Choice> choices = EngineRegistry.choices();
        List<String> labels = new ArrayList<>();
        for (Choice choice : choices) labels.add(choice.label());
        Spinner engines = new Spinner(this, Spinner.MODE_DROPDOWN);
        engines.setContentDescription("変換エンジン");
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        engines.setAdapter(adapter);
        engines.setSelection(Math.max(0, choices.indexOf(preferences.engine())));
        engines.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> source, View view, int pos, long id) {
                Choice choice = choices.get(pos);
                preferences.values().edit().putString(KeyboardPreferences.ENGINE, choice.name()).apply();
                if (choice == Choice.RESEARCH) ModelPreparation.onModelSelected(SettingsActivity.this);
            }

            @Override public void onNothingSelected(android.widget.AdapterView<?> source) { }
        });
        if (choices.size() > 1) content.addView(engines, new LinearLayout.LayoutParams(-1, dp(44)));
        else text(labels.get(0));
        if (BuildConfig.DEBUG) text("テスト変換は「かな」「かく」「はし」「にほん」で候補を返します。");
        modelStatus = text("");
        retryModel = button("モデル準備をやり直す", () -> ModelPreparation.onModelSelected(this));

        Switch prediction = new Switch(this);
        prediction.setText("辞書で入力途中の読みを補完");
        prediction.setChecked(preferences.prediction());
        prediction.setOnCheckedChangeListener((v, enabled) ->
                preferences.values().edit().putBoolean(KeyboardPreferences.PREDICTION, enabled).apply());
        content.addView(prediction, new LinearLayout.LayoutParams(-1, dp(48)));
        toggle("選んだ候補を端末で学習する", KeyboardPreferences.LEARNING, preferences.learning());
        button("学習履歴を確認・削除", this::manageLearning);
        button("ユーザー辞書を編集", this::manageDictionary);
        toggle("クリップボード履歴を保存", KeyboardPreferences.CLIPBOARD, preferences.clipboard());
        button("クリップボード履歴をすべて削除", () ->
                confirm("クリップボード履歴をすべて削除しますか", data::clearClips));

        heading("キーボードの配置", 19);
        sizeSetting("高さ", KeyboardPreferences.HEIGHT, preferences.height(), 75, 125);
        sizeSetting("片手配置での幅", KeyboardPreferences.WIDTH, preferences.width(), 66, 100);
        text("通常配置では、かな・QWERTYとも画面の全幅を使います。幅の設定は左手・右手配置を選んだときだけ反映されます。");
        button("通常／片手配置を選ぶ", () -> new AlertDialog.Builder(this).setTitle("キーボードの配置")
                .setSingleChoiceItems(new String[]{"通常（全幅）", "左手", "右手"}, preferences.side(), (dialog, item) -> {
                    preferences.setSide(item);
                    dialog.dismiss();
                }).setNegativeButton("閉じる", null).show());

        heading("キー配列", 19);
        text("入力中はキーの上にある「かな」「ローマ字」「ABC連打」「QWERTY」「123」で直接切り替えられます。選んだ日本語・英字配列は次の入力欄でも使います。");
        Switch romaji = new Switch(this);
        romaji.setText("日本語の初期配列をローマ字QWERTYにする");
        romaji.setChecked(preferences.romajiQwerty());
        romaji.setOnCheckedChangeListener((v, enabled) ->
                preferences.setRomajiQwerty(enabled));
        content.addView(romaji, new LinearLayout.LayoutParams(-1, dp(54)));
        Switch qwerty = new Switch(this);
        qwerty.setText("英字の初期配列をQWERTYにする");
        qwerty.setChecked(preferences.latinQwerty());
        qwerty.setOnCheckedChangeListener((v, enabled) ->
                preferences.setLatinQwerty(enabled));
        content.addView(qwerty, new LinearLayout.LayoutParams(-1, dp(48)));
        text("オフにすると英字は「ABC連打」の携帯配列になります。日本語の設定とは独立しています。");
        toggle("数字を携帯式の9ボタン＋0で入力", KeyboardPreferences.NUMBER_PAD, preferences.numberPad());
        if (Build.VERSION.SDK_INT >= 30) {
            Switch autofill = new Switch(this);
            autofill.setText("自動入力候補をキーボード上部に表示");
            autofill.setChecked(preferences.inlineAutofill());
            autofill.setOnCheckedChangeListener((v, enabled) ->
                    preferences.values().edit().putBoolean(KeyboardPreferences.INLINE_AUTOFILL, enabled).apply());
            content.addView(autofill, new LinearLayout.LayoutParams(-1, dp(54)));
        }

        heading("フリックと連打", 19);
        toggle("かな12キーで連打入力も使う", KeyboardPreferences.KANA_TOGGLE, preferences.toggleKana());
        text("新規設定では連打を利用できます。「あ」を続けて押すと「あ→い→う」と変わります。同じ文字を続けるときは約1秒待ちます。カーソル移動など別の操作でも連打の切替は終了します。オフにした設定は更新後も維持します。");
        TextView sensitivity = text(getString(R.string.flick_threshold, preferences.sensitivity()));
        SeekBar seek = new SeekBar(this);
        seek.setContentDescription("フリックしきい値");
        seek.setMin(1);
        seek.setMax(200);
        seek.setProgress(preferences.sensitivity());
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                sensitivity.setText(getString(R.string.flick_threshold, value));
                if (fromUser) preferences.values().edit().putInt(KeyboardPreferences.SENSITIVITY, value).apply();
            }

            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        content.addView(seek);
        Switch guides = new Switch(this);
        guides.setText("フリックキーの補助文字を表示");
        guides.setChecked(preferences.guides());
        guides.setOnCheckedChangeListener((v, enabled) ->
                preferences.values().edit().putBoolean(KeyboardPreferences.GUIDES, enabled).apply());
        content.addView(guides, new LinearLayout.LayoutParams(-1, dp(48)));

        heading("入力を試す", 19);
        text("普段の設定のまま変換を試せます。測定や外部送信は行いませんが、通常欄では個人学習（オン時）・最近使った記号・クリップボード履歴（オン時）が端末内に保存される場合があります。");
        field("かな入力欄", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        field("別の入力欄", InputType.TYPE_CLASS_TEXT);
        field("パスワード入力欄", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        heading("試し入力・出典", 19);
        button("ことのは入力を試す（通常候補・入力中の補完を確認）", () -> startActivity(new Intent(this, TrialActivity.class)));
        button("ライセンスと出典", () -> LicenseScreen.show(this));
        content.setFocusableInTouchMode(true);
        content.requestFocus();
    }

    private void field(String hint, int type) {
        EditText field = new EditText(this);
        field.setHint(hint);
        field.setInputType(type);
        field.setSaveEnabled(false);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        content.addView(field);
    }

    private void toggle(String label, String key, boolean enabled) {
        Switch option = new Switch(this);
        option.setText(label);
        option.setChecked(enabled);
        option.setOnCheckedChangeListener((v, checked) -> preferences.values().edit().putBoolean(key, checked).apply());
        content.addView(option, new LinearLayout.LayoutParams(-1, dp(48)));
    }

    private void sizeSetting(String label, String key, int value, int min, int max) {
        TextView current = text(label + " " + value + "%");
        SeekBar slider = new SeekBar(this);
        slider.setContentDescription(label);
        slider.setMin(min);
        slider.setMax(max);
        slider.setProgress(value);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar seek) {}
            @Override public void onStopTrackingTouch(SeekBar seek) {}
            @Override public void onProgressChanged(SeekBar seek, int step, boolean fromUser) {
                current.setText(label + " " + step + "%");
                if (fromUser) preferences.values().edit().putInt(key, step).apply();
            }
        });
        content.addView(slider);
    }

    private void manageDictionary() {
        List<DailySuggestions.Entry> entries = data.dictionary();
        String[] labels = new String[entries.size()];
        for (int i = 0; i < entries.size(); i++) {
            DailySuggestions.Entry item = entries.get(i);
            labels[i] = item.surface() + "  ／  " + item.reading();
        }
        new AlertDialog.Builder(this).setTitle("ユーザー辞書")
                .setItems(labels, (dialog, index) -> editEntry(entries.get(index)))
                .setPositiveButton("単語を追加", (dialog, index) -> editEntry(null))
                .setNegativeButton("閉じる", null).show();
    }

    private void editEntry(DailySuggestions.Entry entry) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), 0, dp(20), 0);
        EditText surface = new EditText(this), reading = new EditText(this);
        for (EditText field : new EditText[]{surface, reading}) {
            field.setSingleLine();
            field.setSaveEnabled(false);
            field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
            form.addView(field);
        }
        surface.setHint("単語");
        reading.setHint("読み");
        if (entry != null) {
            surface.setText(entry.surface());
            reading.setText(entry.reading());
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle("辞書の単語").setView(form)
                .setPositiveButton("保存", null).setNegativeButton("取り消し", null);
        if (entry != null) builder.setNeutralButton("削除", (dialog, index) -> {
            data.deleteEntry(entry);
            manageDictionary();
        });
        AlertDialog dialog = builder.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            if (data.saveEntry(entry, reading.getText().toString(), surface.getText().toString())) {
                dialog.dismiss();
                manageDictionary();
            } else reading.setError("読みと単語を64文字以内で入力してください。辞書の上限は500件です。");
        });
    }

    private void manageLearning() {
        List<DailySuggestions.Learned> history = data.history();
        String[] labels = new String[history.size()];
        for (int i = 0; i < history.size(); i++) {
            DailySuggestions.Learned item = history.get(i);
            labels[i] = item.surface() + "  ／  " + item.reading() + "   " + item.count() + "回";
        }
        new AlertDialog.Builder(this).setTitle("学習履歴")
                .setItems(labels, (dialog, index) -> confirm("この履歴を削除しますか", () -> {
                    data.deleteHistory(history.get(index));
                    manageLearning();
                }))
                .setNeutralButton("すべて削除", (dialog, index) -> confirm("学習履歴をすべて削除しますか", data::clearHistory))
                .setNegativeButton("閉じる", null).show();
    }

    private void confirm(String title, Runnable action) {
        new AlertDialog.Builder(this).setTitle(title).setPositiveButton("削除", (dialog, button) -> action.run())
                .setNegativeButton("取り消し", null).show();
    }

    @Override protected void onResume() {
        super.onResume();
        updateModel.run();
    }

    @Override protected void onPause() {
        main.removeCallbacks(updateModel);
        super.onPause();
    }

    private Button button(String label, Runnable perform) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(label);
        button.setOnClickListener(v -> perform.run());
        content.addView(button);
        return button;
    }

    private TextView text(String value) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextColor(0xff18342e);
        content.addView(text);
        return text;
    }

    private void heading(String title, int size) {
        TextView text = text(title);
        text.setTextSize(size);
        text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        text.setPadding(0, dp(12), 0, dp(4));
    }

    private int dp(int size) { return Math.round(size * getResources().getDisplayMetrics().density); }
}
