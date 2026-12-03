"""中译英短语补充、同词追加义项与原有顺序的回归测试。"""
import unittest

from chinese_phrase_glosses import DATA, entries, merge


class ChinesePhraseGlossesTest(unittest.TestCase):
    def test_only_explicit_alternates_extend_existing_entries(self):
        base = {"下头": ["n. below"], "打卡点": ["n. clock-in location"]}
        phrases = {"打卡点": ["n. popular check-in spot"], "改天约": ["phr. let's meet up another day"]}
        additions = {"下头": ["n. a turn-off"]}
        rows = merge(base, phrases, additions)
        self.assertEqual(rows, {"下头": ["n. below", "n. a turn-off"], "打卡点": ["n. clock-in location"],
                                "改天约": ["phr. let's meet up another day"]})
        self.assertEqual(merge(rows, phrases, additions), rows)
        self.assertEqual(base["下头"], ["n. below"])

    def test_missing_or_full_base_entry_requires_review(self):
        with self.assertRaisesRegex(ValueError, "existing base"):
            merge({}, {}, {"下头": ["n. a turn-off"]})
        with self.assertRaisesRegex(ValueError, "two-sense"):
            merge({"上头": ["adv. above", "adj. intoxicating"]}, {}, {"上头": ["adj. addictive"]})

    def test_identical_committed_text_keeps_the_base_spelling_and_metadata(self):
        full = {"下头": ["n. below", "phr. a turn-off"]}
        self.assertEqual(merge(full, {}, {"下头": ["n. a turn-off"]}), full)

    def test_shipped_senses_match_sources(self):
        rows = entries(DATA / "glossary-en.tsv")
        self.assertEqual(rows["上头"], ["adj. intoxicating", "adj. addictive"])
        self.assertEqual(rows["下头"], ["n. below", "n. a turn-off"])
        self.assertEqual(rows["发个定位"], ["phr. send me your location"])
        self.assertEqual(list(rows), sorted(rows))
        self.assertEqual(rows, merge(rows, entries(DATA / "chinese-phrases-en.tsv"),
                                     entries(DATA / "chinese-extra-senses-en.tsv")))


if __name__ == "__main__":
    unittest.main()
