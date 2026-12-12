package jp.imeworkshop.kotonoha;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class TrialActivity extends Activity {
    static final String HELP_TEXT =
            "普段の設定のまま、文章を入力して変換や編集を試せます。\n"
            + "・測定と外部送信：この画面自体は入力内容の測定や外部への自動送信を行いません（通常版APKの要求権限は0件です）。\n"
            + "・端末内保存（個人学習）：設定の「選んだ候補を端末で学習する」（既定はオフ）がオンの場合、「文章 A」「文章 B」等の通常入力欄で確定した候補が端末内の学習履歴に保存されることがあります（設定の「学習履歴を確認・削除」から削除可能）。\n"
            + "・端末内保存（別の保存経路）：キーボードの記号・絵文字・顔文字パネルから入力した項目は、個人学習のオン／オフとは別に端末内の「最近使った文字」履歴へ保存されます（キーボード内「最近」タブの「最近使った文字を消去」から削除可能）。設定の「クリップボード履歴を保存」（既定はオフ）がオンの場合、キーボード表示中にコピーした平文も条件に応じて端末内へ保存されることがあります（通常履歴は1時間経過後の読込時に削除、固定済み履歴は手動削除まで保持）。\n"
            + "・パスワード欄・他社キーボード：「パスワード（テスト文字のみ）」欄では「ことのは入力」自身の個人学習・最近使った文字・クリップボード履歴の保存を制限します。他のキーボードを使う場合はそのキーボードの設定が適用されます。推論中の一時メモリキャッシュは入力終了時に直ちに消去されない場合があります。\n\n"
            + "You can try conversion and editing here using your current settings.\n"
            + "- Measurement & external transmission: This screen does not measure input or automatically transmit it externally (the standard APK requests 0 permissions).\n"
            + "- On-device storage (personal learning): Personal learning is OFF by default, but if enabled in Settings, candidates committed in normal fields (文章 A / 文章 B) may be saved on-device (deletable in Settings).\n"
            + "- Other on-device storage paths: Items entered from the symbol/emoji/kaomoji palette are saved to the on-device recent-symbols list independently of the personal learning switch (clearable in the keyboard's Recent tab). If Clipboard History (OFF by default) is enabled in Settings, copied plain text may also be saved on-device while the keyboard is shown (unpinned items expire after 1 hour upon read; pinned items remain until manually deleted).\n"
            + "- Password field & other IMEs: The password field restricts Kotonoha's own personal learning, recent-symbol history, and clipboard history. Other keyboards follow their own settings. In-memory inference caches may not be cleared immediately after input ends.";

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        setTitle("ことのは入力を試す");
        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (12 * getResources().getDisplayMetrics().density);
        body.setPadding(p, p, p, p);
        scroll.addView(body);
        setContentView(scroll);
        TextView help = new TextView(this);
        help.setText(HELP_TEXT);
        body.addView(help);
        field(body, "文章 A", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        field(body, "文章 B", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        field(body, "数字", InputType.TYPE_CLASS_NUMBER);
        field(body, "パスワード（テスト文字のみ）", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
    }

    private void field(LinearLayout body, String hint, int type) {
        EditText f = new EditText(this);
        f.setHint(hint);
        f.setContentDescription(hint);
        f.setInputType(type);
        f.setSaveEnabled(false);
        f.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        body.addView(f, new LinearLayout.LayoutParams(-1, -2));
    }
}
