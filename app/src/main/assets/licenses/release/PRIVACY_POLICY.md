# プライバシーポリシー / Privacy Policy

ことのは入力は、入力中の文字・読み・左文脈と変換候補を端末内で処理する日本語IMEです。通常版の要求権限はINTERNETを含め0件です。本アプリは、入力内容や辞書データを外部へ自動送信する機能を実装していません。また、広告、アクセス解析、自動クラッシュ報告のためのSDKは使用していません。モデルはAPKに同梱しており、アプリでモデルを利用するための準備にインターネット接続は必要ありません。

## 端末内で扱う情報と保存先

アプリの主な保存先ディレクトリおよび保存条件は以下のとおりです。

- **推論中の一時メモリ**：入力中の文字・文脈・候補はメモリや推論キャッシュで扱います。入力終了時に全キャッシュが直ちに消去される設計ではありません。
- **設定・ユーザー辞書・履歴（アプリ専用 `shared_prefs/`）**：`keyboard_settings`（アプリ設定）および `daily_input_local`（ユーザー辞書・個人学習・クリップボード履歴・最近使った文字）を、Android のアプリ専用領域（`MODE_PRIVATE` の SharedPreferences）に保存します。設定はboolean・int・Stringなどの型付きの値、辞書・履歴は主にJSON形式の文字列として保存します。SharedPreferencesのファイル形式はAndroidが管理するXMLです。アプリ独自の追加暗号化は実装しておらず、保護は Android OS のアプリサンドボックスおよび端末ストレージ保護に依存します。
  - **ユーザー辞書（`dictionary`）**：手動追加のみ（上限500件、各64文字以内）。設定画面から閲覧・追加・編集・削除できます。
  - **個人学習履歴（`learning`）**：**既定でオフ**。設定の「選んだ候補を端末で学習する」がオン、かつパスワード欄や `IME_FLAG_NO_PERSONALIZED_LEARNING` 指定欄ではない通常入力欄で候補を確定した場合に、読み・表記・直前文脈のSHA-256ハッシュ（Base64）・選択回数を保存します（上限220件。このハッシュは匿名化を保証しません）。学習設定をオフにしても既存の履歴は自動削除されません。設定の「学習履歴を確認・削除」から個別削除または一括削除できます。
  - **最近使った記号・絵文字・顔文字（`palette`）**：キーボードの記号・絵文字・顔文字パネルから入力した項目を最大24件保存します。**個人学習のオン／オフ切替とは独立した保存経路**であり、通常入力欄では個人学習がオフでも保存されます（パスワード欄や学習抑止指定欄では保存しません）。キーボード内「最近」タブの「最近使った文字を消去」から削除できます。
  - **クリップボード履歴（`clipboard`）**：**既定でオフ**。設定の「クリップボード履歴を保存」がオン、キーボード表示中、通常入力欄（非機密欄）、`text/plain` かつ機密フラグ（`IS_SENSITIVE`）なし、2,048文字以下のコピーのみを取り込みます（上限20件、平文JSON）。**通常履歴（未固定）**は保存から1時間経過後の次回読込時に自動削除されます。**固定済み履歴（ピン留め）**は期限切れの対象外となり、固定解除または手動削除（個別「削除」または設定の「クリップボード履歴をすべて削除」）まで保持されます。設定をオフにしても既存履歴は自動削除されません。
- **展開済みモデル・ランタイム**：モデル展開先は `no_backup/pack-<MANIFEST_SHA>`（`getNoBackupFilesDir()`）、ChaquopyのPython展開物は `files/chaquopy/`（`getFilesDir()`）です。データベース（`databases/`）や外部ストレージ（`external`）への入力保存は行っていません。
- **試し入力欄（設定画面「入力を試す」・`TrialActivity`）**：普段の設定のまま変換や編集を試せる仕様です。試し入力画面自体は入力内容の測定や外部への自動送信を行いません（View状態保存とAutofillは無効化しています）が、個人学習の保存抑止フラグは付与していないため、個人学習がオンの通常欄（文章 A／B、かな入力欄等）では学習履歴へ、記号・絵文字パネル利用時は最近使った文字へ、クリップボード履歴がオンの場合はコピー内容が履歴へ保存されることがあります。パスワード欄ではIME自身の学習・最近使った文字・クリップボード履歴への保存を制限します。他社キーボード使用時はそのキーボードの設定が適用されます。
- **機密入力欄の扱い**：パスワード欄および `IME_FLAG_NO_PERSONALIZED_LEARNING` 指定欄では、個人化データ（学習履歴・ユーザー辞書・最近使った文字・クリップボード）の利用／保存を抑止します。非パスワードの学習抑止欄でも、非個人化された静的補完表は通常欄で `NO_SUGGESTIONS`／`AUTO_COMPLETE` が指定されていなければ動作します。パスワード欄、URI／メール等の構造化欄、`NO_SUGGESTIONS`／`AUTO_COMPLETE` 指定欄では候補補完を抑止します。入力先アプリが提供する欄属性に依存するため、あらゆる機密入力を識別する保証はありません。

## クリップボード・入力先・自動入力（Autofill）

貼付やクリップボード履歴が有効な場合、OSクリップボードの内容を読み取ります。コピー・切取では選択内容をOSクリップボードへ書き込みます。アプリの履歴削除とOSクリップボードの削除は別の操作です。確定文字列は利用者が選んだ入力先アプリへ渡し、その後の保存・送信は入力先が扱います。

自動入力候補（インラインAutofill）の設定は既定でオンです。候補の扱いはAndroid、利用者が選択した自動入力サービス、入力先アプリに依存し、パスワード欄にも候補が表示され得ます。なお、**Androidのインライン自動入力（Autofill）は、現行版では正常に動作しない可能性が高く、自動入力候補がキーボード上部に表示されない場合があります。原因は確定していません。**

## バックアップ・端末移行・削除

AndroidManifest で `android:allowBackup="false"` および `android:fullBackupContent="false"` を指定し、さらに Android 12（API 31）以降向けのデータ抽出ルール（`res/xml/no_backup.xml`）において、クラウドバックアップ（`<cloud-backup>`）および端末間移行（`<device-transfer>`）の双方から `root`・`file`・`database`・`sharedpref`・`external` の各領域を明示的に除外しています。モデル展開先は `noBackupFilesDir` です。ただし、すべてのOSバージョン・端末メーカー独自移行機能の実際の挙動を実機で検証したものではありません。

アプリデータの消去やアンインストールはアプリ専用領域の辞書・学習情報・履歴・設定を削除します。入力先アプリ、OSクリップボード、利用者が別途保存した控えや端末側のバックアップまで削除する操作ではありません。OEM横断の端末間移行は未検証です。

## 端末内の処理と任意に送信する情報

- **端末内で処理される情報**：文字入力、読み、文脈、変換候補、ユーザー辞書、個人学習履歴、最近使った記号、クリップボード履歴、設定は端末内のみで処理・保存され、これらを外部へ自動送信する機能はありません。
- **任意の問い合わせ・不具合報告**：利用者が GitHub Issues 等へ自ら投稿したテキスト・不具合報告は、公開先の運営者・閲覧者・開発者が閲覧でき、投稿先の管理対象になります。入力文、辞書の個人情報、パスワード等を投稿しないでください。
- **配布サービス**：GitHub や Hugging Face 等の配布サービスは、それぞれのプライバシー方針に従ってアクセスやアカウント情報を処理します。モデルの学習データの来歴・利用条件は[学習方法](https://github.com/Kotonoha-IME/kotonoha-ime/blob/v1.0.0-rc4/DATA_PROVENANCE.md)と[出典](https://github.com/Kotonoha-IME/kotonoha-ime/blob/v1.0.0-rc4/TRAINING_REFERENCES.md)を参照してください（学習データの権利確認と、アプリ利用者の情報処理は別問題です）。

## 検証範囲

上記は実装と依存関係に基づく仕様です。通信、ログ、履歴、機密入力欄、クリップボード、バックアップ、データ消去について、専用の動的試験は実施していません。Android OS、入力先アプリ、配布サービスの処理は本アプリとは別です。すべての端末・状況における非通信、完全な消去、機密入力保護を保証するものではありません。

## English Summary & Parity Policy

ことのは入力 (Kotonoha IME) processes typed text, readings, left context, and conversion candidates on-device. The standard APK requests **zero permissions** (no `INTERNET` permission). The app does not implement automatic transmission of input or dictionary data to external services, and uses no advertising, analytics or automatic crash-reporting SDK. The model is bundled in the APK; preparing it for use in the app does not require an internet connection.

### On-device processing, storage paths, and retention
- **In-memory inference caches**: Active input, context, and candidates are held in memory/inference caches and are not guaranteed to be immediately wiped when input ends.
- **App-private `shared_prefs/` (`MODE_PRIVATE`, Android-managed XML with typed settings and JSON-string dictionary/history values; no additional app-level encryption)**:
  - `keyboard_settings`: keyboard and engine preferences stored as typed boolean/int/String values. `daily_input_local` stores structured dictionary/history entries principally as JSON-string values within SharedPreferences.
  - `daily_input_local` — **User dictionary (`dictionary`)**: manual add/edit/delete only (up to 500 entries, <=64 chars each).
  - `daily_input_local` — **Personal learning (`learning`)**: **OFF by default**. When enabled in Settings, committed candidates in normal (non-sensitive, non-`IME_FLAG_NO_PERSONALIZED_LEARNING`) fields are stored as `[reading, surface, SHA-256(leftContext) Base64, count]` (up to 220 entries; the hash is not a guarantee of anonymization). Turning learning OFF stops new writes without deleting existing entries; delete individually or clear all in Settings.
  - `daily_input_local` — **Recent symbols/emoji/kaomoji (`palette`)**: stored **independently of the personal learning switch** (up to 24 items) in normal non-sensitive fields; clearable via the keyboard's Recent (`最近`) tab.
  - `daily_input_local` — **Clipboard history (`clipboard`)**: **OFF by default**. When enabled in Settings, while the keyboard is shown in a non-sensitive field, `text/plain` clips <=2,048 chars (without `IS_SENSITIVE`) are saved as plaintext JSON (up to 20 items). **Unpinned items** expire 1 hour after capture and are removed on subsequent read; **pinned (`固定`) items** have no expiry and remain until unpinned or manually deleted (individually or via Settings). Turning the switch OFF does not delete existing entries, and clearing app history does not clear the OS clipboard.
- **App-private files**: Unpacked models live under `getNoBackupFilesDir()` (`no_backup/pack-<MANIFEST_SHA>`), and Chaquopy runtime files live under `getFilesDir()` (`files/chaquopy/`). No user input is stored in `databases/` or external storage.
- **Trial input fields (`TrialActivity` / Settings `入力を試す`)**: Maintain your normal settings so you can test conversion as configured. The trial screen performs no measurement and no external transmission (and disables View state saving and Autofill), but does NOT add `IME_FLAG_NO_PERSONALIZED_LEARNING`: therefore, in normal trial fields, personal learning (when ON), recent symbols (when using the palette), and clipboard history (when ON) may be saved on-device. The password field restricts Kotonoha's own learning, recent-symbol, and clipboard history. Other IMEs follow their own settings.
- **Sensitive fields**: Password fields and `IME_FLAG_NO_PERSONALIZED_LEARNING` fields suppress personalized lookups/storage (learning history, user dictionary, recent symbols and clipboard). In a non-password no-learning field, non-personalized static suggestions remain enabled unless the field is structured (URI/email), `NO_SUGGESTIONS`, or `AUTO_COMPLETE`. Password and those suggestion-disabled fields suppress candidate completion; this depends on attributes supplied by the target app.

### Autofill, backup/device transfer, and developer data
- **Inline Autofill**: Enabled by default in Settings; current behavior and default are retained. **Android inline Autofill is likely not to work correctly in this version, and autofill suggestions may not appear above the keyboard. The cause has not been established.**
- **Backup & device transfer**: `android:allowBackup="false"`, `android:fullBackupContent="false"`, and `res/xml/no_backup.xml` explicitly exclude `root`, `file`, `database`, `sharedpref`, and `external` (`path="."`) from both `<cloud-backup>` and `<device-transfer>` on Android 12+ (API 31+). Unpacked models reside in `noBackupFilesDir`. Actual OEM migration tools and cloud/D2D transfers have not been dynamically tested on physical devices.
- **On-device vs. developer-received information**: The app has no automatic input/dictionary upload feature. Only information users voluntarily submit (e.g., GitHub Issues) is visible to the developer/host/public; do not post personal text, dictionary entries, or passwords. Distribution hosts (GitHub, Hugging Face) process access under their own policies.
- **Verification scope**: These specifications are based on the implementation, bundled dependencies and permissions. Dedicated dynamic tests of network, logs, history, sensitive fields, clipboard, backup and erasure have not been performed. Android OS, input-app and distribution-host behavior are separate. Network silence, complete erasure and sensitive-field protection are not guaranteed on every device or in every situation.
