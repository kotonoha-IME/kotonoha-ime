# Accuracy and runtime performance

## Public benchmarks

Six fixed public benchmarks contain 5,003 evaluation rows and 4,912 unique input keys. An input may have multiple references; overall results are weighted by all 5,003 rows.

|Benchmark|Rows|Model Allowed|IME conversion engine Allowed|Model Strict|IME conversion engine Strict|
|---|---:|---:|---:|---:|---:|
|AJIMEE|200|68.50%|70.00%|56.00%|55.50%|
|HardBench|400|36.75%|39.75%|30.75%|32.50%|
|Anthy|1,745|62.18%|67.34%|62.18%|67.34%|
|FixedKKC|1,887|73.98%|74.19%|73.98%|74.19%|
|JConv|551|72.41%|76.23%|72.41%|76.23%|
|Mozc OSS|220|65.91%|75.45%|65.91%|75.45%|
|All|5,003|66.14%|69.16%|65.16%|68.00%|

Allowed Top-1 matches an item's allowed-form set. Strict Top-1 matches a single reference after NFC normalization, not NFKC or raw-byte equality. Top-k is correct-answer inclusion in the first k candidates; MRR is mean reciprocal correct rank; CER uses edit distance over total canonical reference characters; Acceptable CER accounts for allowed forms. Candidate coverage measures correct-answer availability.

|Metric|Standalone model|IME conversion engine|
|---|---:|---:|
|Top-3|0.848091|0.841895|
|Top-5|0.884669|0.878473|
|MRR|0.756981|0.771153|
|CER|0.090650|0.081338|
|Acceptable CER|0.086372|0.076467|
|Candidate coverage|0.899860|0.899860|

The standalone model ranks the fixed dictionary candidates by summed text log-likelihood without EOS. The IME conversion engine (E1_opt-B) selects from the fixed candidates. Its evaluation list promotes that choice and preserves dictionary order for the rest, which affects Top-k and MRR. The Android suggestion strip can also include completions, personalization and partial conversions. Both evaluation modes recorded zero inference failures and timeouts. FixedKKC includes five readings containing kanji, two identical to the reference. All remain in the scores.

### Overlap and exposure

The register marks 291 of 5,003 rows with `known_overlap_excluded=true` (nonempty `known_exposures`). This flag covers recorded exposure such as matching requests and complete sentences. Prior evaluation or audit history, an identical reading or a shared source alone does not qualify. All rows remain in the main table. This historical flag does not establish direct training on each item.

We checked unflagged rows using a different criterion from the one used for the 291 flagged rows. We looked for an exact match to the encoded left context followed by the reference (at least 14 characters combined) within a single 128-token block of natural training text. Among rows with nonempty left context, eight matched (five from FixedKKC and three from JapaneseConversion551, or JConv). Including rows with empty left context yielded five additional Anthy matches on the reference alone. A text match does not establish direct training on the same conversion problem. Full independence of the evaluation set is unverified.

Targets and answers were not revised in response to results. Checkpoints were selected using separate internal data. Public benchmarks were used to compare the fixed model and inform the final adoption decision. No further training, checkpoint reselection or model tuning followed the public evaluation. These scores are distinct from internal learning/development data and do not guarantee accuracy on arbitrary text or editors.

## Android timing

Xiaomi 11T Pro, Snapdragon 888, 8GB RAM, Android14/SDK34; four CPU threads, spinning disabled. A separate measurement APK with the same model/inference configuration was used. Two runs per condition were combined and Type7 quantiles were calculated. These are not new measurements of the normal distribution APK.

|Operation|Samples|p50 ms|p95 ms|
|---|---:|---:|---:|
|Model inference|28|21.94|29.33|
|Scoring incl. tokenizer|28|22.00|29.44|
|Conversion with context|28|28.30|39.95|
|Conversion without context|20|27.98|62.06|
|Long conversion|24|136.74|208.91|
|Continuous conversion|160|20.81|30.74|
|UI response incl. first draw|60|33.20|51.17|
|UI response excluding first draw/run|58|32.32|50.62|

The first two rows use 14 requests with left context per run. Model inference (`inference_ms`) excludes tokenization. Scoring with tokenization (`total_ms`) covers tokenization and inference. The wider `end_to_end_scoring_ms` interval had a median of 22.76 ms. Conversion also covers candidate generation and selection. UI time runs from the final key to drawing. The first response in each 30-request run took 808.119 and 777.816 ms respectively. The 58-request row excludes these two responses. Pooled p50 and p95 are the median and 95th percentile and do not describe first use alone. Temperature, load, input, context and cache affect results.

## Memory

Worker-process PSS is 106.25MiB for the model and 214.35MiB for IME conversion: the mean of one snapshot/run before the first long input, not peak memory. Separate UI-process start/end snapshots are 75,573/206,708KiB (run1) and 73,120/206,455KiB (run2); they are not added to worker PSS or interpreted as simultaneous totals/peaks.

## Size

Packed weights: 15,405,056 bytes. Five model files: 15,464,409 bytes. Normal APK: **86,473,796 bytes**, measured from the actual signed distribution file. Use the Release SHA256SUMS.txt for identification. Timing/PSS refer to the measurement APK, not a new normal-APK benchmark.
