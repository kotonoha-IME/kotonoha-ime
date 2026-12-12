package jp.imeworkshop.kotonoha;

import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Compact tool surface inside the IME window so it keeps the current editor's focus. */
final class DailyTools extends LinearLayout {
    enum Tab { EDIT, CLIPBOARD, EMOJI, FACES, SYMBOLS, RECENT }
    static final String[] EMOJI = {
            "😀 😄 😂 🙂 🙃 😉 😊 😍 🤔 😢 😭 😅 😴 😮 🙏 👍 👏 🙌 💪 ❤️ 💕 ✨ 🎉 🎂 ✅ ❌ 💡 🔥 🌸 🌞 🌧️ ☕ 🍵 🍣 🍙 🍜 🎵 🐱 🐶 🚃 🏠 📍 📅 📚"
    };
    static final String[] FACES = {
            "(^-^) (^_^) (^^) (^o^) (^-^)/ (・∀・) (´∀｀) (｀・ω・´) (´・ω・｀) (T_T) (>_<) m(_ _)m (=_=) (ﾟдﾟ) (・_・;) (^_^;) (￣▽￣)"
    };
    static final String[] SYMBOLS = {
            "。 、 ！？ … ・ ー 〜 「 」 『 』 （ ） 【 】 〈 〉 《 》 ※ ☆ ★ ○ ● ◎ □ ■ △ ▲ → ← ↑ ↓ 〒 ￥ ¥ $ € £ ℃ ％ ＃ ＆ ＠ ＋ − × ÷ ≠ ≦ ≧ ∞ ♪ ♡"
    };

    private final LinearLayout items;
    private final LinearLayout tabs;

    DailyTools(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setPadding(dp(3), 0, dp(3), dp(2));
        tabs = new LinearLayout(context);
        addView(tabs, new LayoutParams(-1, dp(42)));
        ScrollView scroll = new ScrollView(context);
        items = new LinearLayout(context);
        items.setOrientation(VERTICAL);
        scroll.addView(items);
        addView(scroll, new LayoutParams(-1, 0, 1f));
    }

    void tab(String name, Runnable click) { addButton(tabs, name, click, 1f, 12); }

    void text(String value) {
        TextView label = new TextView(getContext());
        label.setText(value);
        label.setPadding(dp(7), dp(3), dp(7), dp(3));
        items.addView(label);
    }

    LinearLayout row() {
        LinearLayout row = new LinearLayout(getContext());
        items.addView(row, new LayoutParams(-1, -2));
        return row;
    }

    void key(LinearLayout row, String label, Runnable click) { addButton(row, label, click, 1f, 14); }

    Button addButton(LinearLayout line, String label, Runnable click, float weight, int size) {
        Button key = new Button(getContext());
        key.setAllCaps(false);
        key.setText(label);
        key.setTextSize(size);
        key.setMinWidth(0);
        key.setMinimumWidth(0);
        key.setPadding(dp(2), 0, dp(2), 0);
        key.setSingleLine(true);
        key.setEllipsize(android.text.TextUtils.TruncateAt.END);
        key.setOnClickListener(view -> click.run());
        line.addView(key, new LayoutParams(0, dp(42), weight));
        return key;
    }

    private int dp(int size) { return Math.round(size * getResources().getDisplayMetrics().density); }
}
