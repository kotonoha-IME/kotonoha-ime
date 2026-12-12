# インストールと更新 / Installation and updates

Android 10以降、arm64-v8aの端末に対応します。[Release](https://github.com/Kotonoha-IME/kotonoha-ime/releases/tag/v1.0.0-rc4)から`Kotonoha-1.0.0-rc4-E1-B-4T-arm64.apk`を取得し、配布物のSHA256SUMS.txtと照合してください。versionNameは1.0.0-rc4、versionCodeは90004です。APK容量とSHAはReleaseの実ファイル一覧で確認できます。

1. ブラウザ等から取得したAPKを開き、Androidの案内に従ってインストールします。必要に応じて、その取得元からのインストールを許可します。
2. Androidの「言語と入力」等の設定で「ことのは入力」を有効にします。機種によって画面名は異なります。
3. 入力方法を「ことのは入力」に切り替えます。初回のモデル展開・初期化には時間がかかる場合があります。ネット接続は不要です。
4. かなを入力し、変換候補を選択・確定します。設定やライセンスはアプリ画面から参照できます。

署名証明書SHA-256：`8e047d75c321009c32c0f79d843847fecabfbeab16ca7ae8a2f459e17109b804`

署名確認にはAndroid Build Toolsのapksignerを使用できます。これは署名証明書の指紋であり、APKファイルのSHAとは異なります。

更新時は同じパッケージID・署名証明書のAPKを使用します。別の鍵でビルドした版は公式版への上書きに使えません。必要な保存データは削除前に確認し、アンインストールやデータ初期化を安易に行わないでください。設定・辞書・履歴は端末内保存で、自動バックアップを前提としません。詳細は[プライバシー](PRIVACY_POLICY.md)を参照してください。

## English

Download `Kotonoha-1.0.0-rc4-E1-B-4T-arm64.apk` from the tagged Release, verify SHA256SUMS.txt, install it using Android's prompts, enable Kotonoha Input in input-method settings, then switch to it. Supported environment: Android 10+, arm64-v8a, version 1.0.0-rc4 / code 90004. Initial model extraction/loading may take time and does not need Internet access.

Signing certificate SHA-256: `8e047d75c321009c32c0f79d843847fecabfbeab16ca7ae8a2f459e17109b804`. This is not the APK file hash. Updates require the same package and certificate; a build signed with another key cannot replace the official application. Do not uninstall or clear data without checking stored settings/dictionaries/history. See the privacy policy and limitations.
