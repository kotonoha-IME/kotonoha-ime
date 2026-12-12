# ことのは入力

Android向けのオフライン日本語IMEです。かな入力、かな漢字変換、候補選択・部分確定、ユーザー辞書、端末内の個人学習、クリップボード等を備えます。モデルはAPKに同梱しています。

- Android 10以降、arm64-v8a。versionName 1.0.0-rc4 / versionCode 90004。
- Kotonoha-KKC-24M-Q4、24,200,192パラメータ、重み15,405,056 bytes。
- E1_opt-B、CPU4スレッド、spinning無効。
- 要求権限はINTERNETを含め0件。入力内容や辞書を外部へ自動送信する機能はありません。
- 設定からIMEを有効にし、入力方法を「ことのは入力」に切り替えて使用します。

[インストール方法](https://github.com/Kotonoha-IME/kotonoha-ime/blob/v1.0.0-rc4/INSTALL_UPDATE.md) · [プライバシー](PRIVACY_POLICY.md) · [利用上の制約](KNOWN_LIMITATIONS.md) · [ライセンス適用範囲](LICENSE_SCOPE.md)。モデルの説明と帰属・第三者通知はライセンス画面から参照できます。


## 変換精度と処理速度

公開6資料5,003行のAllowed Top-1はモデル単体66.14%、IME変換エンジン69.16%です。同構成の測定専用APKによる純モデル推論はp50 21.94ms / p95 29.33ms（Xiaomi 11T Pro、CPU4スレッド）でした。条件と制約は[変換精度と実行性能](PERFORMANCE.md)にまとめています。

## 配布と利用

[APKと対応ソース](https://github.com/Kotonoha-IME/kotonoha-ime/releases/tag/v1.0.0-rc4) · [モデル](https://huggingface.co/Kotonoha-IME/Kotonoha) · [推論仕様](TECHNICAL_REFERENCE.md) · [アプリのビルド](BUILD_FROM_SOURCE.md) · [学習方法の概要](DATA_PROVENANCE.md) · [学習データと出典](TRAINING_REFERENCES.md)

自作部分と重みは許諾可能な範囲でApache-2.0、第三者成分は各原条件です。原文通知と必要な対応ソースを同伴します。詳細な学習工程や研究記録の公開を目的とする配布ではありません。 [English](README_EN.md)
