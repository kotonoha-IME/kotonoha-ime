# 利用上の制約 / Limitations

- Android 10以降・arm64-v8aを対象とします。すべての端末・OSや入力欄の組合せでの動作を検証していません。
- 変換精度は入力文脈、読み、辞書候補の網羅性に依存します。公開ベンチマークの正解条件・既知の重複と実機性能の条件は[変換精度と実行性能](https://github.com/Kotonoha-IME/kotonoha-ime/blob/v1.0.0-rc4/PERFORMANCE.md)を参照してください。
- モデルの最大系列長は128トークンです。左文脈にはNFC正規化した末尾40文字を用い、改行前の文章も含みます。符号化後は左文脈の末尾64トークンと候補の先頭62トークンまでを使うため、長い候補の末尾の違いをモデルが区別できないことがあります。固有名詞や専門用語では辞書に正解がない場合もあります。再変換時の候補順位が変化した報告は原因未確定です。
- AndroidのインラインAutofill候補が表示されない場合があります。原因は確定していません。
- 専用の動的プライバシー試験、端末メーカー独自の転送機能、長時間のメモリリーク、全入力に対する数値一致は未検証です。[プライバシーポリシー](PRIVACY_POLICY.md)を参照してください。
- 同梱依存は固定版です。OpenSSL 3.5.9の既知修正は上流の更新を追跡します。本アプリは外部自動送信の機能を実装していませんが、OS・入力先アプリの動作は別です。
- アプリのビルドはWindowsで確認しています。Linux/macOSと、署名済みAPKのバイト単位の再現は未検証です。公式署名鍵は配布しません。

## English

- Android 10+ and arm64-v8a are supported; not every device, OS or editor combination has been tested.
- Accuracy depends on context, readings and dictionary coverage. See [accuracy and runtime performance](https://github.com/Kotonoha-IME/kotonoha-ime/blob/v1.0.0-rc4/PERFORMANCE_EN.md) for definitions, known overlap and device conditions.
- The model limit is 128 tokens. Left context uses the NFC-normalized last 40 characters, including preceding lines. Scoring retains up to the last 64 context tokens and the first 62 candidate tokens. Long candidates can become indistinguishable to the model. Proper names and specialist terms may be missing from the dictionary. A reported rank change on reconversion has no established cause.
- Android inline Autofill suggestions may not appear; the cause is undetermined.
- Dedicated dynamic privacy testing, OEM transfer behavior, long-term memory leaks and numerical agreement for all inputs remain unverified. See the privacy policy.
- Dependencies are pinned. Known fixes for bundled OpenSSL 3.5.9 are tracked upstream. The application has no automatic external-transmission feature, while OS and input-app behavior are separate.
- Application builds were checked on Windows. Linux/macOS builds and byte-for-byte reproduction of the signed APK remain unverified. The official signing key is not distributed.
