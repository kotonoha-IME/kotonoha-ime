# Training overview

The model was pretrained on natural text from random initialization and adapted to kana-kanji conversion using readings and candidate lists. Candidate scores from an independent teacher were used for distillation, with quantization-aware training and final storage in a custom group-size-32 Q4 format. The teacher is llm-jp/llm-jp-4-8b-base at revision eb7a6efc0e28d180ad1efb26a399f340042f51eb.

See [training sources](TRAINING_REFERENCES.md) for source identities, versions, roles and terms, and [DATA_ATTRIBUTION.txt](DATA_ATTRIBUTION.txt) for attribution and modifications. Direct training, teacher scoring and duplicate-filter references are distinct uses. Database terms do not blanket-license original works; data terms and the model-weight license are separate. Raw corpora and per-example teacher outputs are not distributed. The application includes a MASSIVE-derived short-phrase lookup table with its original conditions and modification notices.

This distribution supports application use, model inference and building the application. It does not provide full training reproducibility.
