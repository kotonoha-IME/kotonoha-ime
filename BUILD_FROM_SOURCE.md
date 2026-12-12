# アプリをソースからビルドする / Build the application

JDK17、Android SDK Platform35、Build Tools35.0.0、Gradle8.11.1、CPython3.13を使用します。AGP8.9.2、Chaquopy17.2.0、ONNX Runtime1.23.2、APK内Python3.13.16、NumPy1.26.2等の依存は固定されています。NDKは通常の組立てでは不要です。各配布元の条件に従って環境を用意します。

[固定タグv1.0.0-rc4](https://github.com/Kotonoha-IME/kotonoha-ime/tree/v1.0.0-rc4)のソースと、[Kotonoha-rc4-fixed-build-assets.zip](https://github.com/Kotonoha-IME/kotonoha-ime/releases/download/v1.0.0-rc4/Kotonoha-rc4-fixed-build-assets.zip)を使用します。ZIPにはモデル/辞書/推論コードの22資材pack、補完表、4wheel、必要な通知と文書が含まれます。ORTの固定AARはBUILD_REQUIREMENTS.lock.jsonのURLから取得します。モデル、辞書、依存物の取得と展開後は同lockで容量・SHAを照合します。Gradleの推移依存はapp/gradle.lockfileとgradle/verification-metadata.xmlで固定します。

短い空の専用作業先を用意し、使用環境のSDK、Gradle、Python3.13を指定します。Windows PowerShellの例：

```powershell
python tools/build.py --work-dir D:/kotonoha-build --sdk <SDK> --gradle <Gradle8.11.1> --python-build <Python3.13> --asset-archive ../Kotonoha-rc4-fixed-build-assets.zip --release
```

固定ZIPを別途渡さない場合は`--release-base https://github.com/Kotonoha-IME/kotonoha-ime/releases/download/v1.0.0-rc4/`で取得できます。ビルド・依存取得にはネット接続が必要です。利用時のオフライン動作とは別です。lockの不一致を回避するために期待hashを書き換えず、正しい固定版を取得してください。

`--release`は未署名release APKを`<work-dir>/app/outputs/apk/release/`へ生成します。省略時はdebug版です。releaseはAndroid Build Toolsの`zipalign -P 16 -f 4`の後、自分の鍵でapksigner署名・検証を行います。公式の鍵は付属せず、別鍵のdebug/独自ビルドは公式版への上書きに使用できません。

```text
zipalign -P 16 -f 4 app-release-unsigned.apk app-aligned.apk
apksigner sign --ks my-release.jks --out my-kotonoha.apk app-aligned.apk
apksigner verify --verbose --print-certs my-kotonoha.apk
```

第三者通知・対応ソースの提供条件を維持してください。SOURCE-FORM.txtにMPL成分の版とソース入手先があります。ソース組立てはWindowsで確認しており、Linux/macOSや署名済みAPK全体のバイト単位一致は未検証です。学習工程全体の再現性を提供する手順ではありません。

## English

Use the fixed tag and matching fixed-build-assets ZIP with JDK17, SDK35/Build Tools35.0.0, Gradle8.11.1 and CPython3.13. The lock pins the AAR, four Android wheels and all fixed bundle members. Run tools/build.py with the paths shown above. `--release` produces an unsigned release APK; zipalign with `-P 16 -f 4`, sign with your own key, then verify with apksigner. Debug or other-key builds cannot update the official package. Preserve notices/corresponding sources. Windows builds were checked; Linux/macOS, byte-identical signed APK reproduction and full training reproduction are not provided guarantees.


releaseの組立て後、署名の前にtools/normalize_code_paths.pyが自作Pythonのco_filenameをモジュール相対名へ統一します。命令・定数・行情報は変更せず、Chaquopyのapp.imy照合値を同期します。必ずその後にzipalignと署名を行います。

After an unsigned release build, normalize_code_paths.py uses relative source labels for project Python modules, preserving instructions/constants/line metadata and updating the app.imy identity in Chaquopy metadata. Alignment and signing follow this step.
