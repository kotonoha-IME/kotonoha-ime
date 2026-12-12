# Kotonoha Input

An offline Japanese IME for Android, with kana input, kana-kanji conversion, candidate selection and partial commit, an on-device user dictionary, optional personal learning and clipboard tools. The model is bundled in the APK.

- Android 10+, arm64-v8a; version 1.0.0-rc4 / code 90004.
- Kotonoha-KKC-24M-Q4: 24,200,192 parameters; 15,405,056 packed-weight bytes.
- E1_opt-B, four CPU threads, spinning disabled.
- Zero requested permissions, including no INTERNET permission. No feature automatically sends input or dictionary data externally.

## Accuracy and speed

Allowed Top-1 on six public benchmarks (5,003 rows) is 66.14% for the standalone model and 69.16% for the IME conversion engine on fixed dictionary candidates. Pure model inference measured with a separate APK using the same model/inference configuration was 21.94ms p50 / 29.33ms p95 on Xiaomi 11T Pro, four CPU threads. See [performance and conditions](PERFORMANCE_EN.md).

[Install](https://github.com/Kotonoha-IME/kotonoha-ime/blob/v1.0.0-rc4/INSTALL_UPDATE.md) · [APK and corresponding sources](https://github.com/Kotonoha-IME/kotonoha-ime/releases/tag/v1.0.0-rc4) · [Model](https://huggingface.co/Kotonoha-IME/Kotonoha) · [Privacy](PRIVACY_POLICY.md) · [Limitations](KNOWN_LIMITATIONS.md) · [Inference specification](TECHNICAL_REFERENCE_EN.md) · [Build](BUILD_FROM_SOURCE.md) · [Training overview](DATA_PROVENANCE_EN.md) · [Sources](TRAINING_REFERENCES.md).

Enable Kotonoha Input in Android's input-method settings and switch to it. Project-owned parts and weights use Apache-2.0 within the provider's rights; third-party terms remain. Original notices and required corresponding sources accompany distribution. This is an application/model distribution, not a complete training-reproduction package. [日本語](README.md)
