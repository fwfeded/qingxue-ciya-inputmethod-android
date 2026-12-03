"""将原创中英短语释义补入 gloss-gen 导出的基础表，保留已有词条和义项顺序。"""
import argparse
import re
from pathlib import Path


DATA = Path(__file__).resolve().parents[2] / "assets/glossary"
HEADER = "# 青简中英释义：gloss-gen 离线导出及项目原创短语。词\t[词性. ]译词\t[词性. ]译词"
POS = re.compile(r"^(?:n|v|adj|adv|pron|prep|conj|num|m|part|int|phr)\.\s+")


def entries(path):
    rows = {}
    for n, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        if not line or line.startswith("#"):
            continue
        word, *senses = line.split("\t")
        if not word or not senses or any(not s.strip() for s in senses) or word in rows:
            raise ValueError(f"{path}:{n}: invalid or duplicate glossary entry")
        rows[word] = senses
    return rows


def commit_text(sense):
    # 两项即使词性或读音不同，下滑输入的文字也可能相同。
    return POS.sub("", sense.partition("|")[0])


def merge(base, phrases, extra_senses):
    rows = {**phrases, **base}
    for word, additions in extra_senses.items():
        if word not in base:
            raise ValueError(f"{word}: extra sense needs an existing base entry")
        senses = list(rows[word])
        for sense in additions:
            if all(commit_text(sense) != commit_text(old) for old in senses):
                # 引擎至多展示两个义项。基础表变更后要重新审校有冲突的词。
                if len(senses) >= 2:
                    raise ValueError(f"{word}: extra sense exceeds the two-sense limit")
                senses.append(sense)
        rows[word] = senses
    return rows


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base", type=Path, help="gloss-gen export 导出的 glossary-en.tsv")
    parser.add_argument("--output", type=Path, default=DATA / "glossary-en.tsv")
    args = parser.parse_args()
    rows = merge(entries(args.base), entries(DATA / "chinese-phrases-en.tsv"),
                 entries(DATA / "chinese-extra-senses-en.tsv"))
    result = "\n".join([HEADER, *("\t".join([word, *rows[word]]) for word in sorted(rows))]) + "\n"
    args.output.write_text(result, encoding="utf-8", newline="\n")


if __name__ == "__main__":
    main()
