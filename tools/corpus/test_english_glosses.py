"""英汉离线释义的词形约束、原义优先级和随包数据回归。"""

import unittest

from english_glosses import (
    GLOSSARIES, LEXICON, read_entries, simple_inflections, supplement, unique_backtranslations,
)


class EnglishGlossesTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.words = read_entries(LEXICON / "english.tsv")
        cls.reviewed = read_entries(GLOSSARIES / "english-terms.tsv")
        cls.shipped = read_entries(GLOSSARIES / "glossary-zh.tsv")
        cls.relations = list(simple_inflections({k.lower() for k in cls.words}))

    def test_shipped_prefix_order_and_committable_first_senses(self):
        matches = sorted((k for k in self.words if k.startswith("peristal")),
                         key=lambda k: -int(self.words[k][1]))
        self.assertEqual([(k, self.shipped[k][0]) for k in matches],
                         [("peristalsis", "n. 蠕动"), ("peristaltic", "adj. 蠕动的")])
        self.assertNotIn("peristal", self.shipped)
        self.assertEqual(self.shipped["villi"], ("n. 绒毛",))
        self.assertEqual(self.shipped["eigenvector"], ("n. 特征向量",))
        self.assertEqual(self.shipped["checksums"], ("n. 校验和",))
        self.assertEqual(list(self.shipped), sorted(self.shipped))

    def test_esdb_rejects_ambiguous_and_semantically_distinct_forms(self):
        forms = {form for form, _, _ in self.relations}
        self.assertTrue({"decrypts", "aortas", "villi"} <= forms)
        # 同形异词、已词汇化的复数、可能的专名、比较级和有时态/体差异的形式。
        self.assertFalse(forms.intersection({
            "axes", "leaves", "does", "glasses", "customs", "manners", "may",
            "smarter", "abandoned", "encrypted", "encrypting", "gone", "alice",
        }))

    def test_restore_root_and_retain_existing_first_sense(self):
        relations = [("cilia", "cilium", "n."), ("checksums", "checksum", "n."),
                     ("hexagons", "hexagon", "n."), ("projections", "projection", "n.")]
        base = {"cilia": ("n. 纤毛",), "hexagon": ("n. 六边形",), "projection": ("n. 投影",),
                "projections": ("n. 预测", "n. 估计")}
        reviewed = {"checksum": ("n. 校验和",), "projections": ("n. 投影",)}
        back = unique_backtranslations({"纤毛": ("n. cilium",), "投影": ("n. projection",)})
        extra, counts = supplement(base, reviewed, relations, back)
        self.assertEqual(extra, {"cilium": ("n. 纤毛",), "checksum": ("n. 校验和",),
                                 "checksums": ("n. 校验和",)})
        self.assertEqual(counts, (1, 1, 1))
        self.assertEqual((base | extra)["projections"], ("n. 预测", "n. 估计"))

    def test_reverse_evidence_requires_unique_head_pos_and_lemma(self):
        base = {"aperture": ("n. 光圈",), "helper": ("n. 帮手",), "encode": ("v. 编码",),
                "painter": ("n. 油漆工", "n. 画家"), "cocci": ("n. 球菌",)}
        relations = [("apertures", "aperture", "n."), ("helpers", "helper", "n."),
                     ("encodes", "encode", "v."), ("painters", "painter", "n."),
                     ("cocci", "coccus", "n.")]
        back = unique_backtranslations({"光圈": ("n. aperture",), "孔径": ("n. aperture",),
                                        "帮手": ("n. assistant",), "编码": ("n. encode",),
                                        "画家": ("n. painter",), "球菌": ("n. cocci",)})
        self.assertEqual(supplement(base, {}, relations, back), ({}, (0, 0, 0)))


if __name__ == "__main__":
    unittest.main()
