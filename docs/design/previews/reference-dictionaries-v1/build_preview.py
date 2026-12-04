"""//! 从五个词典的官方数据构建可按需下载的本地预览目录。"""
import argparse
import gzip
import hashlib
import json
from pathlib import Path
import re
import shutil
import xml.etree.ElementTree as ET
from extra_books import chinese_wordnet, cmudict, wikdict


def cedict(path):
    entries = []
    metadata = {}
    notices = []
    with gzip.open(path, "rt", encoding="utf-8-sig") as stream:
        for line in stream:
            if line.startswith("#! "):
                key, value = line[3:].strip().split("=", 1)
                metadata[key] = value
            elif line.startswith("#"):
                notices.append(line.rstrip())
            elif line.strip():
                row = re.fullmatch(r"(\S+) (\S+) \[(.*?)\] /(.*)/", line.strip())
                if row is None:
                    raise ValueError("Unrecognized CEDICT entry")
                traditional, simplified, pinyin, senses = row.groups()
                entries.append([list(dict.fromkeys([simplified, traditional])), pinyin, senses.split("/")])
    if len(entries) != int(metadata["entries"]):
        raise ValueError("CC-CEDICT metadata count mismatch")
    return metadata["date"], entries, "\n".join(notices)


def wordnet(path):
    terms = []
    meanings = {}
    version = None
    with gzip.open(path, "rb") as stream:
        for event, element in ET.iterparse(stream, events=("start", "end")):
            if event == "start":
                if element.tag == "Lexicon":
                    version = element.attrib["version"]
            elif element.tag == "LexicalEntry":
                lemma = element.find("Lemma").attrib
                terms.append((lemma["writtenForm"], lemma["partOfSpeech"],
                              [s.attrib["synset"] for s in element.findall("Sense")]))
                element.clear()
            elif element.tag == "Synset":
                meanings[element.attrib["id"]] = [d.text for d in element.findall("Definition") if d.text]
                element.clear()
    entries = [[[word], pos, [d for key in keys for d in meanings[key]]] for word, pos, keys in terms]
    if not version or not all(senses for _, _, senses in entries):
        raise ValueError("Missing release metadata or definition")
    return version, entries


def build_book(directory, key, version, rows):
    name = key + ".json.gz"
    payload = json.dumps(rows, ensure_ascii=False, separators=(",", ":")).encode()
    packed = gzip.compress(payload, compresslevel=6, mtime=0)
    (directory / name).write_bytes(packed)
    return dict(id=key, version=version, entries=len(rows), bytes=len(packed),
                url="packs/" + name, sha256=hashlib.sha256(packed).hexdigest())


if __name__ == "__main__":
    args = argparse.ArgumentParser()
    for name in ("site", "cedict", "wordnet", "wordnet_license", "princeton_license"):
        args.add_argument(name, type=Path)
    args.add_argument("--sources", type=Path, help="WikDict、COW 与 CMUdict 原始数据目录")
    args.add_argument("--packs-only", action="store_true", help="只导出可分发词包、目录与上游声明")
    opts = args.parse_args()
    out = opts.site / "packs"
    out.mkdir(parents=True, exist_ok=True)
    for origin, dest in ((opts.wordnet_license, "LICENSE.md"), (opts.princeton_license, "WNDB_License.txt")):
        if not origin.is_file() or not origin.stat().st_size:
            raise ValueError("Missing " + dest)
        if origin.resolve() != (out / dest).resolve():
            shutil.copyfile(origin, out / dest)
    version, rows, notice = cedict(opts.cedict)
    (out / "cedict-notice.txt").write_text(notice + "\n青学预览仅转换存储格式，保留词义与 CC BY-SA 4.0 许可。\n", encoding="utf-8")
    books = [build_book(out, "cedict", version, rows)]
    del rows
    version, rows = wordnet(opts.wordnet)
    books.append(build_book(out, "wordnet", version, rows))
    del rows
    sources = opts.sources or opts.site.parent / "sources"
    books.append(build_book(out, "wikdict", *wikdict(sources, out)))
    books.append(build_book(out, "cow", *chinese_wordnet(sources, opts.wordnet, out)))
    books.append(build_book(out, "cmudict", *cmudict(sources, out)))
    if not opts.packs_only:
        for name in ("index.html", "style.css", "app.js", "example.tsv"):
            shutil.copyfile(Path(__file__).parent / name, opts.site / name)
    pending = opts.site / "catalog.pending"
    pending.write_text(json.dumps(books, indent=2), encoding="utf-8")
    pending.replace(opts.site / "catalog.json")
    print(json.dumps(books, indent=2))
