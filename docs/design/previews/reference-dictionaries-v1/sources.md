# 首批可选释义词典的数据来源

下表中的许可对应词典数据。五个包独立安装，目录中的 SHA-256 对应转换后的 gzip 文件。每条记录按词头列表、词性或读音提示、义项列表的顺序保存。

| 词包 | 上游输入 | 编目方式 |
| --- | --- | --- |
| CC-CEDICT | [MDBG 导出](https://www.mdbg.net/chinese/dictionary?page=cc-cedict) | 按原始词条计数，简体和繁体均可检索，保留 CC BY-SA 4.0 声明。 |
| Open English WordNet | [2025 XML 与下载目录](https://en-word.net/downloads) | 按原始词项计数，同时保留 OEWN 和 Princeton 的条款。 |
| WikDict 英汉词典 | [生成项目](https://github.com/karlb/wikdict-gen) · [英汉 TEI](https://download.wikdict.com/dictionaries/tei/recommended/eng-zho.tei) | 2026.11.26 版，按原始义项分别保存中文译词。WikDict / DBnary / Wiktionary，沿用 CC BY-SA 4.0。 |
| Chinese Open Wordnet 词义对照 | [COW 1.1 发布包](https://github.com/bond-lab/cow/releases/tag/v1.1) · [OEWN](https://en-word.net/downloads) | 从 COW 取中文词、从 OEWN 2025 取英文词与释义。仅匹配两个词网共有的有效 ILI 概念编号，按概念计数。随包提供三份上游条款。 |
| CMUdict | [固定修订](https://github.com/cmusphinx/cmudict/tree/74790861f652b15e4ac49015a90074ad62a27690) | 按英文词头归并多个 ARPAbet 读音，保留版权声明和 BSD 条款。 |

## 重建相同的目录

在 Python 3.14.5（此次打包使用 Windows 版及其 zlib-ng）运行以下命令。将 `cedict.txt.gz`、`oewn.xml.gz`、两份 WordNet 授权文件和下表四个文件放入 `sources`。输出为 `dist/catalog.json` 及 `dist/packs` 中的五个 gzip 与六份声明。不同压缩器可能生成不同的压缩字节，因此用发布目录中的 SHA-256 核对下载的具体文件。

```sh
python docs/design/previews/reference-dictionaries-v1/build_preview.py dist sources/cedict.txt.gz sources/oewn.xml.gz sources/LICENSE.md sources/WNDB_License.txt --sources sources --packs-only
```

CC-CEDICT 的 MDBG 快照日期为 2026-12-02T23:34:53Z，原始 gzip 的 SHA-256 为 `d5bc231915ea252da19863de34c12267ef55188820e094bfe0507d8c68b19c3e`。OEWN 2025 的 XML 压缩文件 SHA-256 为 `9ca6d1dcb75f822fdd66617f7d9da48142ace38dd544d6ad5e2feca1674ad3fe`。[MDBG 原始导出](https://www.mdbg.net/chinese/export/cedict/cedict_1_0_ts_utf-8_mdbg.txt.gz) · [OEWN 2025 XML](https://en-word.net/downloads/english-wordnet-2025.xml.gz)

WordNet 的 `LICENSE.md`、`WNDB_License.txt` 可取自同一版 APK 的 `assets/reference/` 或发布附件 `reference-notices.zip`。原始文件 SHA-256 分别为 `672cc8b5663e8dc74c4b07a9dcf477193853575b119908fd3dc0aeeb60a9dbbb` 与 `df30ec18fbabcdaf031b79ea026d3e6b959010cffe6dd7be9ac137822175b904`。

| 本地文件名 | 下载内容 |
| --- | --- |
| `eng-zho.tei` | 上表的 WikDict 英汉 TEI 文件，所用快照的 SHA-256 为 `7007dad0939da0e4761b6b479546dbe648c1fb26d277a5472cfea88d4ad7a3e1`。推荐下载地址会随上游更新。 |
| `cow.tar.xz` | [COW 1.1 原包](https://github.com/bond-lab/cow/releases/download/v1.1/cow-1.1.tar.xz)，包含原始许可。SHA-256 为 `93e9357dda50a38ce626904c2229479afa177df74d9c504aebfeba06ff2f241e`。 |
| `cmudict.dict` | [CMUdict 词表](https://raw.githubusercontent.com/cmusphinx/cmudict/74790861f652b15e4ac49015a90074ad62a27690/cmudict.dict)。构建时核对固定修订的 SHA-256。 |
| `cmudict.LICENSE` | [同一修订的 LICENSE](https://raw.githubusercontent.com/cmusphinx/cmudict/74790861f652b15e4ac49015a90074ad62a27690/LICENSE)，SHA-256 为 `bd4ce8e44170a5f9f481310ca85c51de3c4f851a65e679b40e603b143bd3542a`。 |

断开网络后可用 irrigation 检查 WikDict 的「灌溉」，用 peristalsis 检查 COW 的「蠕动」，用 read 检查 CMUdict 的两种发音。单独只启用 WikDict 时，这一版查不到 peristalsis。
