"""释义词典的词形回查只使用已核实的单一原形。"""
import unittest
from reference_forms import build_rows, unambiguous

class ReferenceFormsTest(unittest.TestCase):
    def test_real_forms_and_homographs(self):
        forms = {form: (root, part) for form, root, part in build_rows()}
        for form, root, part in (
                ("microscopes", "microscope", "n"), ("children", "child", "n"),
                ("abbreviates", "abbreviate", "v"), ("irrigating", "irrigate", "v"),
                ("things", "thing", "n")):
            self.assertEqual(forms[form], (root, part))
        for word in ("saw", "axes", "lives", "series", "news", "us", "better", "read"):
            self.assertFalse(word in forms, word)
        self.assertGreater(len(forms), 12000)

    def test_ambiguous_or_standalone_forms_cannot_be_guessed(self):
        self.assertFalse(unambiguous("axes", "axis", "n", {("axis", "n"), ("axe", "n")}))
        self.assertFalse(unambiguous("saw", "see", "v", {("saw", "n"), ("see", "v")}))
        self.assertFalse(unambiguous("news", "news", "n", {("news", "n")}))
        self.assertFalse(unambiguous("friends", "friend", "n", set()))
        self.assertTrue(unambiguous("cats", "cat", "n", {("cat", "n")}))

if __name__ == "__main__":
    unittest.main()
