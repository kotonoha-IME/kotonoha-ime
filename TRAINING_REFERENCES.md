# 学習データと出典 / Training sources

学習本文と教師による採点を区別し、重複除外に使う主な参照資料も紹介します。参照資料は代表例です。各配布元の原文と条件はリンク先で確認できます。

## 学習本文の出典

- [LLM-jp Corpus v4](https://gitlab.llm-jp.nii.ac.jp/datasets/llm-jp-corpus-v4/-/tree/9057147090263ca4dc52b64daa7e931629064b1c)：CC level0/FineWeb2各filter：ODC-By-1.0（上流の[Common Crawl利用規約](https://commoncrawl.org/terms-of-use)参照）。e-Gov/KAKEN：CC BY 4.0。Wikipediaのデータ区分（20230720 dump由来）：CC BY-SA 3.0表記。ja_cc/level0およびfineweb-2の抽出区分、e-Gov、KAKEN、ja_wikiを使用しています。
- [RealPersonaChat](https://github.com/nu-dialogue/real-persona-chat/tree/28d0b6b3865b29cabc26c230a2db37cdf315e937)：CC BY-SA 4.0。個人の特定・特定話者へのなりすましを行わない等、元の条件を保持。
- [JMultiWOZ](https://github.com/nu-dialogue/jmultiwoz/tree/a78dd334b907e12318b76bb23d0a9ed1498b8d15)：CC BY-SA 4.0。学習済みモデルの取扱いに関する原説明を保持（他CC BY-SAコーパスへ一般化しません）。
- [JMRD](https://github.com/ku-nlp/JMRD/tree/a20b0a89b4cf6ce1db320039f6e27df10604bf4c)：CC BY-SA 4.0。
- Multi-relational Multi-party Chat Corpus（MRMP、CC BY-SA 4.0）の提供元は、データから個人を特定しようとすることや特定の話者へのなりすましに使うことを禁じる注意を掲げています。話者の属性や性格などを推定する場合は、推定を望まない本人の権利にも配慮するよう求めています。 [提供元の注意](https://github.com/nu-dialogue/multi-relational-multi-party-chat-corpus/blob/e6e39cb896df88781c7a2e0451226a527c5f1e2e/README.md#L264-L268)は[データのライセンス](https://github.com/nu-dialogue/multi-relational-multi-party-chat-corpus/blob/e6e39cb896df88781c7a2e0451226a527c5f1e2e/LICENSE)と区別しています。
- [RecomMind](https://github.com/ku-nlp/RecomMind/tree/62c05b2f1b1ddf66f9ae0ea735109c4299ff20f2)：CC BY-SA 4.0。作者・論文の帰属はDATA_ATTRIBUTION.txt。
- [MASSIVE 1.1 Japanese](https://huggingface.co/datasets/AmazonScience/massive)：CC BY 4.0。公式アーカイブ由来のLICENSE・NOTICE（SLURP CC BY 4.0帰属含む）および加工表示（構築時のみ `unidic-lite 1.0.8` [MIT] / `UniDic 2.1.2` [BSD-3-Clause選択、辞書バイナリ非同梱] を使用）をDATA_ATTRIBUTION.txt、[licenses/MASSIVE-1.1-LICENSE.txt](licenses/MASSIVE-1.1-LICENSE.txt)、[licenses/MASSIVE-1.1-NOTICE.md](licenses/MASSIVE-1.1-NOTICE.md)、[licenses/prediction-provenance.txt](licenses/prediction-provenance.txt)に保持。コーパス原文は配布しませんが、派生した短語句補完表（`composition-lookup.bin`）はCC BY 4.0のもとで配布します。
- [ASDC](https://github.com/megagonlabs/asdc/tree/f37d6575c73602adcb8ae3687520726793baa672)：GitHub固定commit（`f37d6575...`）から取得。コーパス・注釈・文書はCC BY 4.0、上流プログラムはApache-2.0。かな漢字変換への適応と学習時の校正に使用。
- [Hugging Face の固定カード](https://huggingface.co/datasets/wikimedia/wikipedia/blob/b04c8d1ceb2f5cd4588862100d08de323dccfbaa/README.md)と[Wikimedia 利用規約](https://foundation.wikimedia.org/wiki/Policy:Terms_of_Use)。LLM-jp Corpus v4 の ja_wiki（2023年7月20日版）は配布元で CC BY-SA 3.0 と表示されています。変換への適応には別途、wikimedia/wikipedia の 20231101.ja/train-00012-of-00015.parquet（配布元表示は CC BY-SA 3.0・GFDL）も使用しました。Wikimedia の2023年6月7日発効の利用規約は、新規の本文寄稿に原則 CC BY-SA 4.0 と GFDL を定めています。外部から取り込んだ本文など、GFDL が適用されない場合があります。再利用時は該当ページの履歴と表示をご確認ください。

## 教師モデル

- [LLM-jp-4-8b-base（教師）](https://huggingface.co/llm-jp/llm-jp-4-8b-base/tree/eb7a6efc0e28d180ad1efb26a399f340042f51eb)：Apache-2.0。固定リビジョンで候補の採点に使用。

### 用途と条件

LLM-jp Corpus v4、RealPersonaChat、JMultiWOZは自然文の学習に使用し、上記の対話・文書データを変換向け学習にも使用しています。LLM-jpのja_cc/level0・fineweb-2には異なる抽出条件の部分を含みます。JMRDでは、発話者がseeker、またはchecked_knowledgeの全項目のtypeが[知識なし]である発話を抽出します。checked_knowledgeが空または欠落する場合も後者を満たします。

### 重複除外用の主な参照資料

代表例として、[Newschat with impression](https://github.com/fukanarita/newschat-with-impression/tree/fd09d8a7cad99449c5353447b785985fe8ac9a32)（MIT、Fuka Narita。元記事の権利は別）と公式Stack Exchange Data Dumpを使用しています。これらの参照は直接学習本文と別の用途です。公式dumpの取得版を一意に特定する公開情報はありません。[公式ダンプの配布先](https://archive.org/details/stackexchange)も参照してください。ほかに内部評価用資料なども重複検出に使います。間接的な引用や重複の完全な不存在を保証しません。

CC/FineWeb2のODC-By-1.0はデータベースの条件であり、各Web原著作物を包括的に許諾するものではありません。RealPersonaChatの個人特定・特定話者へのなりすまし等の禁止、JMultiWOZの学習済みモデルに関する提供元の説明、各出典の原条件を保持します。詳細な帰属・加工はDATA_ATTRIBUTION.txt、アプリ同梱の辞書・短語句表の原条件はlicenses/の通知を参照してください。

### English

The sources above cover natural-text pretraining, conversion adaptation and training-time calibration. The teacher is used for candidate scoring. JMRD extraction accepts seeker utterances or utterances whose checked_knowledge entries all have type [知識なし]; an empty or missing list also satisfies the latter rule.

LLM-jp Corpus v4 lists CC BY-SA 3.0 for ja_wiki (20 July 2023 dump). For conversion adaptation we also used a separate source, wikimedia/wikipedia, 20231101.ja/train-00012-of-00015.parquet. Its dataset card lists CC BY-SA 3.0 and GFDL. The Wikimedia Terms of Use effective 7 June 2023 generally apply CC BY-SA 4.0 and GFDL to new text contributions. Some imported text may be unavailable under GFDL. Check the relevant page history and notices before reuse.

Multi-relational Multi-party Chat Corpus (MRMP, CC BY-SA 4.0). The providers ask users to refrain from attempting to identify individuals or impersonating a particular speaker. When inferring traits or attributes, respect the rights of speakers who do not want such inferences made. See the provider guidance and separate license linked above.

The following examples cover some duplicate-filter references. Other materials include internal evaluation sets. Newschat with impression (fixed revision linked above; MIT, Fuka Narita, with separate rights in underlying articles) and the official Stack Exchange Data Dump are duplicate-filter references, not direct model-training text. Its exact acquired version is not uniquely identified by the public information. ODC-By terms do not blanket-license individual Web works. Preserve the original source-specific conditions, including RealPersonaChat restrictions and the provider's trained-model clarification for JMultiWOZ. See DATA_ATTRIBUTION.txt for authors, changes and notices. Indirect quotations and overlaps remain possible.
