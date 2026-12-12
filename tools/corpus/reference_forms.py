"""用仓库已有的 ESDB 元数据生成只读的英文词形索引。没有新释义或用户数据。"""
import argparse
from collections import defaultdict
import re
from english_glosses import ROOT, ESDB, LEXICON, esdb_rows

TARGET = ROOT / "apps/android/app/src/main/assets/reference/inflections.tsv"
PARTS = {"ns": "n", "vs": "v", "vd": "v", "vn": "v", "vg": "v"}

def unambiguous(form, root, part, analyses):
    return form != root and analyses == {(root, part)}

def build_rows():
    words = {line.split("\t", 1)[0] for line in (LEXICON / "english.tsv").read_text(
        encoding="utf-8").splitlines() if line and not line.startswith("#")}
    proper = {r["key"] for r in esdb_rows(ESDB / "03_proper_nouns_abbreviations.tsv")}
    common = {r["word"]: (r["pos_code"], r["lemma"])
              for filename in ("01_common.tsv", "02_extended.tsv")
              for r in esdb_rows(ESDB / filename)}
    analyses = defaultdict(set)
    for row in esdb_rows(ESDB / "04_inflections.tsv"):
        analyses[row["form"]].add((row["lemma"], PARTS.get(row["pos_code"])))
    for form in sorted(words - proper):
        code, root = common.get(form, ("", ""))
        part = PARTS.get(code)
        if not part or root not in words or root in proper:
            continue
        if not re.fullmatch("[a-z]+", form) or not re.fullmatch("[a-z]+", root):
            continue
        if common.get(root) == (part + "0", root) and unambiguous(form, root, part, analyses[form]):
            yield form, root, part

if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    rows = list(build_rows())
    content = "".join("\t".join(row) + "\n" for row in rows)
    if args.check:
        if TARGET.read_text(encoding="ascii") != content:
            raise SystemExit("词形索引与 ESDB 源文件不一致")
    else:
        TARGET.write_text(content, encoding="ascii", newline="\n")
    print(f"ESDB 词形索引 {len(rows)} 条，{len(content)} 字节。")
