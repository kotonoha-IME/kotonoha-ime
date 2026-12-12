# Inference specification — Kotonoha-KKC-24M-Q4

[日本語](TECHNICAL_REFERENCE.md)

|Item|Specification|
|---|---|
|Model|Kotonoha-KKC-24M-Q4|
|Architecture|Decoder-only Transformer|
|Parameters|24,200,192|
|Layers / Hidden size / Attention heads|8 / 512 / 8|
|FFN / Maximum sequence length|1,536 / 128|
|Vocabulary rows / Active IDs / Characters|6,144 / 5,061 / 4,802|
|Quantization|Custom Q4, group size 32|
|Weight sharing|Shared input/output vocabulary weights and scales|
|Packed weights|15,405,056 bytes (14.69140625 MiB)|
|Five model files|15,464,409 bytes|
|IME inference|E1_opt-B, 4 CPU threads, spinning disabled|

|File|bytes|Role|
|---|---|---|
|incremental.onnx|23883|Execution graph|
|model.json|1823|Layout and offsets|
|vocab.json|33361|Characters and token IDs|
|vocab_codec.py|286|Encoding only|
|weights.bin|15405056|Q4 weights|

## Model loading

Keep the five files together under their original names. [MODEL_FILES.json](MODEL_FILES.json) lists all five. The `files` field in `model.json` lists the other four. Use the custom Direct Q4 implementation in the [fixed build assets](BUILD_FROM_SOURCE.md). Standard Transformers loading is unsupported. The Android runtime pack contains 22 files, including the dictionary and runtime code.

In the default E1_opt-B path, `tied_entry.py` checks the weight and configuration hashes, vocabulary alias and absence of a separate input table. `base_entry.py` passes the path to `runtime/model/q4/incremental.onnx` to the Java bridge via `openModelConfigured`. Java creates the ONNX Runtime session with four CPU threads and spinning disabled. `graph_bridge.py` also delegates opening to a bridge. Keep the external `weights.bin` beside the graph.

`model.json` records files, offsets and shapes. The loader and ONNX graph specify the types. Input lookup and output projection share `word.q` (byte offset 13,438,976, uint8, 6,144 × 16 × 16) and `word.s` (15,011,840, 98,304 little-endian float32 scales viewed as 6,144 × 16). Each group of 32 reads low then high nibbles, subtracts 8 and applies the group scale.

## Token and sequence limits

`vocab_codec.py` provides an encoder. The 5,061 assigned IDs cover 0 (reserved), 1 (BOS), 2 (EOS), 3–258 (UTF-8 byte fallback) and 259–5060 (4,802 characters). The encoder never selects IDs 5061–6143. All 1,083 unassigned rows still contribute to the LogSoftmax denominator over 6,144 logits. Dropping them can change scores.

The Java layer requests up to 128 UTF-16 code units before the cursor and keeps at most the last 64 Unicode code points of the returned text. The Python layer normalizes that text to NFC and keeps at most the last 40 Unicode code points, including text across line breaks. A path contains BOS, at most the final 64 encoded context tokens, at most the first 62 candidate tokens and EOS (1 + 64 + 62 + 1 = 128). Token limits can split a byte fallback. For the same context, candidates that differ beyond the retained prefix can yield identical model inputs. Other engine features can still distinguish them.

## Interpreting results

The standalone benchmark ranks fixed dictionary candidates by summed text log-likelihood without EOS. The IME conversion engine promotes its choice and preserves the remaining dictionary order for evaluation. A missing answer cannot be selected. Actual Android suggestions can include completions and personal results. See [accuracy, scoring intervals and UI latency](PERFORMANCE_EN.md) and [limitations](KNOWN_LIMITATIONS.md).
