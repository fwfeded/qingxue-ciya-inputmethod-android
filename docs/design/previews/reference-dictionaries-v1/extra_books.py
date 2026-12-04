"""//! 将三个 GitHub 词典项目的公开数据转为离线查询记录，保留来源和义项边界。"""
from collections import defaultdict
import gzip
import hashlib
import re
import tarfile
import xml.etree.ElementTree as ET


def unique(values):
    return list(dict.fromkeys(value for value in values if value))


def text_of(element):
    return "".join(element.itertext()).strip()


def wikdict(source, out):
    root = ET.parse(source / "eng-zho.tei")
    header = root.find("{*}teiHeader")
    edition = header.findtext(".//{*}edition")
    license_url = header.find(".//{*}availability//{*}ref").get("target")
    if license_url != "https://creativecommons.org/licenses/by-sa/4.0/legalcode":
        raise ValueError("Review WikDict data license")
    rows = []
    entries = root.findall(".//{*}body/{*}entry")
    if len(entries) != int(header.findtext(".//{*}extent").split()[0]):
        raise ValueError("WikDict entry count mismatch")
    for entry in entries:
        words = unique(text_of(e) for e in entry.findall("{*}form/{*}orth"))
        pos = entry.findtext("{*}gramGrp/{*}pos", "")
        for sense in entry.findall("{*}sense"):
            translations = unique(text_of(q) for q in sense.findall(
                "{*}cit[@type='trans'][@{http://www.w3.org/XML/1998/namespace}lang='zh']/{*}quote"))
            if words and translations:
                notes = unique(text_of(e) for e in sense.findall(".//{*}def"))
                rows.append([words, " · ".join(filter(None, [pos, "; ".join(notes)])), translations])
    (out / "wikdict-notice.txt").write_text(
        f"English–Chinese FreeDict+WikDict {edition}. Karl Bartel / WikDict.\n"
        "Base data: Wiktionary contributors (https://www.wiktionary.org/) via DBnary "
        "(https://kaiko.getalp.org/about-dbnary/).\nhttps://github.com/karlb/wikdict-gen\n"
        "https://download.wikdict.com/dictionaries/tei/recommended/eng-zho.tei\n"
        f"CC BY-SA 4.0: {license_url}\n青学按义项提取英汉对译并转换格式，词包沿用同一许可。\n",
        encoding="utf-8")
    return edition, rows


def wordnet_terms(stream):
    terms = defaultdict(list)
    synsets = {}
    version = None
    for event, el in ET.iterparse(stream, events=("start", "end")):
        if event == "start":
            if el.tag == "Lexicon":
                version = el.attrib["version"]
        elif el.tag == "LexicalEntry":
            lemma = el.find("Lemma").attrib["writtenForm"]
            for sense in el.findall("Sense"):
                terms[sense.attrib["synset"]].append(lemma)
            el.clear()
        elif el.tag == "Synset":
            ili = el.get("ili", "")
            if re.fullmatch(r"i[0-9]+", ili):
                synsets[el.attrib["id"]] = (ili, el.attrib["partOfSpeech"], el.findtext("Definition", ""))
            el.clear()
    return version, terms, synsets


def chinese_wordnet(source, english_xml, out):
    with tarfile.open(source / "cow.tar.xz", "r:xz") as archive:
        version, zh_terms, zh_synsets = wordnet_terms(archive.extractfile("cow/cow-1.1.xml"))
        license_text = archive.extractfile("cow/LICENSE").read().decode("utf-8")
    zh_by_ili = defaultdict(list)
    for key, (ili, _, _) in zh_synsets.items():
        zh_by_ili[ili].extend(zh_terms[key])
    with gzip.open(english_xml, "rb") as stream:
        en_version, en_terms, en_synsets = wordnet_terms(stream)
    rows = []
    for key, (ili, pos, definition) in en_synsets.items():
        words, translations = unique(en_terms[key]), unique(zh_by_ili.get(ili, []))
        if words and translations:
            rows.append([words, " · ".join(filter(None, [pos, definition])), translations])
    (out / "cow-notice.txt").write_text(
        f"Chinese Open Wordnet {version} (https://github.com/bond-lab/cow) and Open English Wordnet "
        f"{en_version} (https://en-word.net/), based on Princeton WordNet.\n"
        "青学仅按相同的跨语言词义编号（ILI）关联英文词头与简体中文词汇，未匹配的词义未纳入此包。\n"
        "Open English WordNet attribution and terms: LICENSE.md and WNDB_License.txt supplied alongside this notice.\n\n"
        + license_text, encoding="utf-8")
    return f"COW {version} / OEWN {en_version}", rows


def cmudict(source, out):
    path = source / "cmudict.dict"
    if hashlib.sha256(path.read_bytes()).hexdigest() != "81917843c7f44ce2b094ac63873c2c7a4cf802040792c455ba3ca406891c3d22":
        raise ValueError("Review CMUdict revision and license before updating")
    words = defaultdict(list)
    for line in path.read_text(encoding="utf-8").splitlines():
        record = line.partition(" #")[0].strip()
        if record:
            lemma, phones = record.split(maxsplit=1)
            words[re.sub(r"\(\d+\)$", "", lemma)].append(phones)
    (out / "cmudict-notice.txt").write_text(
        "CMU Pronouncing Dictionary. https://github.com/cmusphinx/cmudict/tree/74790861f652b15e4ac49015a90074ad62a27690\n"
        "青学按词头合并同一单词的多种读音，保留原始 ARPAbet 音素及重音标记。\n\n"
        + (source / "cmudict.LICENSE").read_text(encoding="utf-8"), encoding="utf-8")
    return "7479086", [[[word], "美式发音 · ARPAbet", unique(phones)] for word, phones in words.items()]
