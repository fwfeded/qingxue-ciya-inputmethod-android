"""构建可下滑上屏的英汉补充释义，输入是 export-english 的原始导出。"""

import argparse
import csv
import hashlib
import os
import re
from collections import defaultdict
from pathlib import Path
from tempfile import NamedTemporaryFile


ROOT = Path(__file__).resolve().parents[2]
GLOSSARIES = ROOT / "assets/glossary"
LEXICON = ROOT / "assets/lexicon"
ESDB = LEXICON / "05_english"
PARTS = {"ns": ("n0", "n."), "vs": ("v0", "v.")}
HEADER = "# 英文词的中文释义。来源与构建见 assets/glossary/README.md。词（小写）\t[词性. ]释义\t…"


def read_entries(path):
    entries = {}
    for index, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        if not line or line.startswith("#"):
            continue
        word, *values = line.split("\t")
        if not word or not values or not all(values) or word in entries:
            raise ValueError(f"{path}:{index}: invalid or duplicate entry")
        entries[word] = tuple(values)
    return entries


def esdb_rows(path):
    with path.open(encoding="utf-8", newline="") as source:
        yield from csv.DictReader(source, delimiter="\t")


def simple_inflections(words):
    excluded = {r["key"] for r in esdb_rows(ESDB / "03_proper_nouns_abbreviations.tsv")}
    words = words - excluded
    common = {
        r["word"]: (r["pos_code"], r["lemma"])
        for name in ("01_common.tsv", "02_extended.tsv")
        for r in esdb_rows(ESDB / name)
    }
    for form, (code, lemma) in common.items():
        if code not in PARTS or form not in words or lemma not in words:
            continue
        root_code, part = PARTS[code]
        # 合并标签、异词根、自成词头的复数、名动兼类和同形专名都不能继承。
        if common.get(lemma) == (root_code, lemma) and re.fullmatch("[a-z]+", form):
            yield form, lemma, part


def unique_backtranslations(reverse):
    # 中文词头分立时无法判断是近义词还是多个词义。保留唯一的词头供反向核对。
    known = {}
    for chinese, senses in reverse.items():
        for sense in senses:
            if sense in known and known[sense] != chinese:
                known[sense] = None
            else:
                known[sense] = chinese
    return known


def corroborated(senses, part, lemma, backtranslations):
    if len(senses) != 1:
        return False
    code, _, chinese = senses[0].partition(" ")
    return (code == part and re.fullmatch(r"[\u3400-\u9fff]{1,8}", chinese) is not None
            and backtranslations.get(f"{part} {lemma}") == chinese)


def supplement(base, reviewed, relations, backtranslations):
    additions = {word: senses for word, senses in reviewed.items() if word not in base}
    known = base | additions
    observed = defaultdict(set)
    for form, lemma, part in relations:
        senses = known.get(form, ())
        if lemma not in known and corroborated(senses, part, lemma, backtranslations):
            observed[lemma].add(senses)
    # 有多个屈折词指向同一个原形时，其译词必须一致。
    roots = {word: choices.pop() for word, choices in observed.items() if len(choices) == 1}
    known.update(roots)
    forms = {}
    for form, lemma, part in relations:
        if form in known:
            continue
        senses = known.get(lemma, ())
        reviewed_lemma = (senses == reviewed.get(lemma) and len(senses) == 1
                          and senses[0].startswith(part + " "))
        if reviewed_lemma or corroborated(senses, part, lemma, backtranslations):
            forms[form] = senses
    return additions | roots | forms, (len(additions), len(roots), len(forms))


def holdout(base, relations, backtranslations, sample_size):
    eligible = [
        form for form, lemma, part in relations if form in base
        and corroborated(base.get(lemma, ()), part, lemma, backtranslations)
    ]
    sample = sorted(eligible, key=lambda word: hashlib.sha256(word.encode()).digest())[:sample_size]
    hidden = set(sample)
    known = {word: senses for word, senses in base.items() if word not in hidden}
    predicted, _ = supplement(known, {}, relations, backtranslations)
    matches = 0
    for word in sample:
        guess = predicted.get(word, ())
        if guess and guess[0] in base[word]:
            matches += 1
        else:
            print(word, " / ".join(base[word]), " / ".join(guess), sep="\t")
    print(f"可遮盖的已收词形 {len(eligible)}，取样 {len(sample)}，"
          f"预测词性与译词逐字命中原义项 {matches}。")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", type=Path, required=True, help="export-english 导出的原表")
    parser.add_argument("--output", type=Path, default=GLOSSARIES / "glossary-zh.tsv")
    parser.add_argument("--holdout", type=int, help="遮盖指定数量已有词形，打印逐字匹配结果，不写表")
    args = parser.parse_args()
    base = read_entries(args.base)
    reviewed = read_entries(GLOSSARIES / "english-terms.tsv")
    words = {word.lower() for word in read_entries(LEXICON / "english.tsv")}
    if missing := reviewed.keys() - words:
        raise ValueError(f"Missing from English completions: {sorted(missing)}")
    relations = list(simple_inflections(words))
    backtranslations = unique_backtranslations(read_entries(GLOSSARIES / "glossary-en.tsv"))
    if args.holdout is not None:
        if args.holdout < 1:
            parser.error("--holdout must be positive")
        holdout(base, relations, backtranslations, args.holdout)
        return
    extra, counts = supplement(base, reviewed, relations, backtranslations)
    merged = base | extra
    output = NamedTemporaryFile("w", dir=args.output.parent, encoding="utf-8", newline="\n",
                                delete=False)
    temp = Path(output.name)
    try:
        with output:
            print(HEADER, file=output)
            for word, senses in sorted(merged.items()):
                print(word, *senses, sep="\t", file=output)
        os.replace(temp, args.output)
    finally:
        temp.unlink(missing_ok=True)
    print(f"基础 {len(base)}，审校补充 {counts[0]}，双向印证原形 {counts[1]}，屈折变化 {counts[2]}。")


if __name__ == "__main__":
    main()
