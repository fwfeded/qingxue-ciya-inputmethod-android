# 释义表

候选词右侧那一行「词性 + 译词」的数据，一张表一门学习语言。

格式：`词\t[词性. ]译词[|读音]\t…`，UTF-8 **无 BOM**、LF 换行、按码点排序。
解析在 `crates/qingjian-translate/src/glossary/mod.rs`，规则是严格的：任一行缺词或缺释义，
整张表加载失败（`.qj` 打包走同一套解析）。

本目录各表随代码以 **GPL-3.0-or-later** 发布，与仓库一致。各表来源不同，见下。

## 英语 / 日语 / 越南语（`glossary-en.tsv` / `glossary-ja.tsv` / `glossary-vi.tsv`）

由 `tools/gloss-gen` 用 LLM 离线批量生成（英语 / 日语用 DeepSeek，越南语用 gpt-5.5），不含任何第三方词典内容。`generate` 缺省只生成英语与日语，越南语要加 `--languages vi`。

- `data/generated/gloss-llm.jsonl`：模型原始输出，一行一个词（词性、英文译词、日文译词与假名、越南文译词），可续跑：
  `cargo run --release -p qingjian-gloss-gen -- generate --words assets/lexicon/dict.tsv --min-count 1 --max-chars 8`
- `glossary-en.tsv` / `glossary-ja.tsv` / `glossary-vi.tsv`：输入法加载的表，由 `... export --out-dir assets/glossary` 导出。

中译英另收录本项目按 GPL-3.0-or-later 原创的常用短语，来源为 `chinese-phrases-en.tsv`。这些短语已可由输入引擎组出，仅按完整中文候选补释义。每个制表符之后是一个可独立上屏的义项，例如“种草”的聊天义和种植义。基础表已有同一词头时，保留原条目。

已有词头需要补充第二义项时，将它单独列在 `chinese-extra-senses-en.tsv`。“下头”的第一义项是 `below`，第二义项是 `a turn-off`。“上头”的第一义项是 `intoxicating`，第二义项是 `addictive`。引擎最多显示两项，遇到基础表已有两项而仍需追加时，生成器会报出词头供审校。重新导出基础表后，以下命令同步两份补充表。重复运行会得到相同结果。

```bash
python tools/corpus/chinese_phrase_glosses.py assets/glossary/glossary-en.tsv
```

只补越南语时用 `--languages vi`，输出 JSONL 里只有 `vi` 字段，避免重新生成英语 / 日语：

```bash
cargo run --release -p qingjian-gloss-gen -- generate --languages vi --words assets/lexicon/dict.tsv --min-count 1 --max-chars 8 --out data/generated/gloss-vi-llm.jsonl
cargo run --release -p qingjian-gloss-gen -- export --input data/generated/gloss-vi-llm.jsonl --out-dir assets/glossary
```

2026-09-05 对 `assets/lexicon/dict.tsv` 全量生成：23.9 万词（含旧语料词表的 3.8 万），
词库多字词 91% 有英文释义、98% 有日文释义。越南语字段是后续加入的，旧 JSONL 没有 `vi` 字段时需重跑 `generate` 或另行补齐后再导出。

## 德语（`glossary-de.tsv`）

同样由 `tools/gloss-gen` 用 LLM（**DeepSeek**）离线批量生成，走与英语 / 日语 / 越南语相同的
多语言管线：`generate` 加 `--languages de`，JSONL 里只有 `de` 字段，不必重跑英语 / 日语：

```bash
cargo run --release -p qingjian-gloss-gen -- generate --languages de --words assets/lexicon/dict.tsv --min-count 1 --max-chars 8 --model deepseek-flash --out data/generated/gloss-de-llm.jsonl
cargo run --release -p qingjian-gloss-gen -- export --input data/generated/gloss-de-llm.jsonl --out-dir assets/glossary
```

提示词要求名词译词带定冠词（`der` / `die` / `das`）且首字母大写、动词用不定式——冠词本身
就是德语名词要学的一部分（性别）。全量生成后用 `tools/corpus/verify_german_gender.py`
对照 Wiktionary 德语词典快照（[kaikki.org](https://kaikki.org) 导出，CC BY-SA 4.0；快照只用于
自动校验，译文不取自它，放在不进 git 的 `data/` 下）核对名词冠词：可自动判定的名词一致率
达到 98% 闸门才发布。以后换模型重跑若过不了闸门，可用 `export --strip-german-articles`
导出剥掉冠词的兜底形态（名词仍保留大写与词性，从已有 JSONL 重新导出即可，不花 API 费用）。

2026-10-10 对 `assets/lexicon/dict.tsv` 全量生成（`--min-count 1 --max-chars 8`，
模型 deepseek-flash）：选出 92,119 个词，复用 2,000 词 pilot 的 1,998 条结果，新生成 89,749 条，
372 个生僻词模型未返回而放弃，导出 91,747 条（占选中词 99.6%，规模与越南语表相当）。
全量闸门结果：名词共 52,896 个，其中 11,338 个按语法本就无冠词（国名 / 地名 / 人名、
带物主代词或指示限定词的短语），17,498 个 Wiktionary 快照未收录；可自动判定的 24,060 个
名词里 23,670 个冠词一致，一致率 **98.4%**（390 个不一致多为 der/das 两可的摇摆词，
如 der/das Blog、der/das Barock；报告在不进 git 的 `data/generated/german-full-report.md`）。

首版不附 `levels-de` 词汇等级表（与越南语首版一致）。

## 西班牙语（`glossary-es.tsv`）

由 `tools/corpus/glossary_es.py` 用 **Azure Translator** 机器翻译生成，**不是 LLM**，
也不经过 `gloss-gen` 的 `export`（那只写 en / ja 两张表），是这个脚本的直接产物。

- 词表、词性、英文释义都取自 `glossary-en.tsv`；译文来自 Azure Translator F0 免费层
  （每月 200 万字符，跑完全量用掉约 127 万）。
- 可复现，有 Azure 免费 key 就能重跑：
  `AZURE_TRANSLATOR_KEY=… AZURE_TRANSLATOR_REGION=… uv run tools/corpus/glossary_es.py`
- 覆盖：`glossary-en.tsv` 的 232,213 个词里 193,292 个有西语释义（83.2%）。
- 翻译策略（按词性分源语言）与三组对照实验记在脚本的模块 docstring 里。

**已知问题**（2026-09-14 生成，机器翻译，未经人工校对）：

- 名词约 13% 还是复数（`朋友 -> amigos`，不是 `amigo`）
- 个别错译：`椅子 -> presidente`、`工作 -> obra`、`必须 -> debe`
- 生僻字与专名的准确率低
- 动词走英文源（`to {英文释义} (verb)`）后约 86% 是原形，其余是别的动词形式
- 有一部分条目的译词还是英文，没有翻成西语：
  - 整条是英文的：「会 + 动词」这一类几乎全是（`会买 -> will buy`、`会去 -> will go`、
    `会飞 -> can fly`），另有 `你需要 -> you need`、`下了 -> got off`、`不得 -> must not`、
    `中耳炎 -> otitis media`。这类全小写的英文短语共 177 条
  - 单个词没翻的：`三明治 -> sandwich`、`五金 -> hardware`
  - 英西混排的：`也会 -> will también`、`会令 -> will hacer`、`不送 -> no Ver Off`
  - 与 `glossary-en.tsv` 的英文释义逐字相同的条目里，绝大多数是同形词或专名
    （`abdomen`、`vector`、`Ding Wei`），属正常
- 7 条没有词性（源表 `glossary-en.tsv` 里就没有），如 `刷拉 -> swish`、`嗡嗡 -> buzz`、
  `御 -> carruaje imperial`；其中 `第 -> No` 是错译（源表的英文释义是 `-th`）
- 短语中间的词首字母有时会被无端大写：`开发区 -> zona de Desarrollo`、`一等奖 -> primer Premio`

欢迎报错译：有反馈之后可以再用 LLM 在现有表上精修一轮。

## 英→中（`glossary-zh.tsv`）

英文候选（中英混输、英文模式）右侧显示的中文释义。基础表取 wordfreq 词频 ≥ 2500 的词和技术词表，
离线补充步骤读取项目自己的 [术语表](english-terms.tsv)、中译英释义和 [ESDB 词形数据](../lexicon/05_english/README.md)。从仓库根目录构建：

```
cargo run --release -p qingjian-gloss-gen -- english --out data/generated/gloss-en-llm.jsonl --include assets/lexicon/05_english/05_tech/*.tsv
cargo run --release -p qingjian-gloss-gen -- export-english --input data/generated/gloss-en-llm.jsonl --out-dir data/generated/english-base
python tools/corpus/english_glosses.py --base data/generated/english-base/glossary-zh.tsv
```

`data/generated/gloss-en-llm.jsonl` 是基础表的原始输出。构建器只给英文候选库已有、基础表缺释义的词加行，保留原有词性和义项顺序。输出写回 `assets/glossary/glossary-zh.tsv`，Android 沿用同一份表。键为小写，Engine 查表时把候选转小写。

术语表的第一义项可直接作为候选下滑时上屏的中文，例如 `peristalsis → 蠕动`、`peristaltic → 蠕动的`、`checksum → 校验和`。补充译词由项目编写，词形来自随库保留版权声明的 [English Speller Database](../lexicon/05_english/sources/ESDB_Copyright.txt)。项目同时考察了按概念关联英汉词的 [Chinese Open Wordnet](https://bond-lab.github.io/cow/)，本表仅使用项目内的译词。

自动补充限于 ESDB 明示的名词复数和动词第三人称单数。词形、原形都须有唯一匹配的词性，无同形专名。原形须有单一中文义项，且项目中译英表能从这个中文词头唯一查回同词性的英文原形，或原形已列入审校术语表。缺原形时也能用同样的双向证据从现有词形恢复，例如 `cilia → cilium → 纤毛`。比较级、过去式、分词、多个原形和单独成词的复数（如 `glasses`）都不走这个规则。

本次基础表共 44,924 词，新增术语表 112 词、双向印证原形 22 词、屈折词形 449 词，合计 45,507 词。可在原始基础表上遮盖已知词形，核对该规则对未见样本的表现：

```bash
python tools/corpus/english_glosses.py --base data/generated/english-base/glossary-zh.tsv --holdout 150
python -m unittest discover -s tools/corpus -p test_english_glosses.py
```

留出样本按词头的 SHA-256 排序抽取。150 个样本中，142 个预测的词性和译词与原表至少一个义项逐字相同。差异既有“狂怒 / 愤怒”等近义表述，也有 `projections` 的“投影 / 预测”等义项差异。命令逐条列出差异，正式构建始终保留这些词的原有释义。

## 中间产物

模型原始输出的三个 JSONL（`gloss-llm.jsonl`、`gloss-en-llm.jsonl`、`pinyin-llm.jsonl`）都在
`data/generated/`，不进 git：它们只是续跑用的中间产物，每重跑一轮就变一份，仓库只保留导出的最终表。
发布时随 `.qj` 一起作为 Release 附件保存，重跑前先从那里下载。

生成时的提示词在 `tools/gloss-gen/src/prompt.rs`（中→英 / 日 / 越 / 德）与 `tools/gloss-gen/src/english.rs`（英→中）。
