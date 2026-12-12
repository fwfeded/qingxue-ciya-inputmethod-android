# //! 发布材料的拒绝路径测试：私钥/实验材料、敏感文本与篡改缓存不得通过。
import hashlib
import tempfile
from pathlib import Path
import unittest
from unittest.mock import patch
import export
import prepare


class ReleaseBoundaryTests(unittest.TestCase):
    def test_public_line_endings_match_git_and_binary_stays_intact(self):
        with tempfile.TemporaryDirectory() as directory:
            source, target = Path(directory) / "source", Path(directory) / "target"
            source.write_bytes("青学\r\n正文\r\n".encode())
            export.copy_source(source, target)
            self.assertEqual(target.read_bytes(), "青学\n正文\n".encode())
            source.write_bytes(b"\0\r\n\xff")
            export.copy_source(source, target)
            self.assertEqual(target.read_bytes(), source.read_bytes())

    def test_only_public_update_metadata_is_selected(self):
        self.assertTrue(export.selected("updates/index.json", set()))
        self.assertFalse(export.selected("updates/private.pk8", set()))
        self.assertFalse(export.selected("apps/android/release/private.pk8", set()))
        for filename in ("index.json", "payload.json"):
            self.assertTrue(export.selected("updates/reference/" + filename, set()))
        self.assertFalse(export.selected("updates/reference/private.pk8", set()))

    def test_optional_dictionary_snapshot_keeps_original_metadata_and_notices(self):
        for name in export.REFERENCE_FILES:
            self.assertTrue(export.selected(export.REFERENCE_ASSETS + name, set()))
        self.assertFalse(export.selected(export.REFERENCE_ASSETS + "cedict.json.gz", set()))
        with tempfile.TemporaryDirectory() as directory:
            source = Path(directory) / export.REFERENCE_ASSETS / "cedict-notice.txt"
            source.parent.mkdir(parents=True)
            source.write_bytes(b"attribution\r\n")
            target = Path(directory) / "copy"
            export.copy_source(source, target)
            self.assertEqual(target.read_bytes(), source.read_bytes())

    def test_offline_inflections_ship_with_their_builder_only(self):
        self.assertTrue(export.selected("docs/user/android-personal-learning.md", set()))
        for name in (export.REFERENCE_ASSETS + "inflections.tsv",
                     "tools/corpus/reference_forms.py", "tools/corpus/test_reference_forms.py"):
            self.assertTrue(export.selected(name, set()), name)
        self.assertFalse(export.selected(export.REFERENCE_ASSETS + "inflections.db", set()))

    def test_build_entry_files_are_kept_without_git_tracking(self):
        for name in ("app/build.gradle.kts", "build.gradle.kts", "settings.gradle.kts", "gradlew", "gradle/wrapper/gradle-wrapper.jar", "native/Cargo.toml", "native/Cargo.lock"):
            with self.subTest(name=name):
                self.assertTrue(export.selected("apps/android/" + name, set()))

    def test_private_and_generated_material_never_selected(self):
        for path in (".tools/reference/base.apk", "output/screenshots/phone.jpg",
                     "apps/android/app/src/main/jniLibs/arm64-v8a/test.so",
                     "apps/android/release/key.jks", "apps/android/native/target/test.json",
                     "apps/android/app/src/main/.env", "../escape.kt"):
            with self.subTest(path=path):
                self.assertFalse(export.selected(path, {path}))

    def test_untracked_experiment_not_public(self):
        self.assertTrue(export.selected("assets/mobile/mobile-common.tsv", set()))
        self.assertTrue(export.selected("assets/mobile/README.md", set()))
        self.assertFalse(export.selected("assets/mobile/personal.tsv", set()))
        self.assertFalse(export.selected("tools/text-model-lab/customer.wav", set()))
        self.assertFalse(export.selected("apps/android/text-lab/src/Main.kt", set()))
        self.assertTrue(export.selected("apps/android/app/src/main/java/ime/Settings.kt", set()))
        self.assertTrue(export.selected("crates/qingjian-core/src/engine/habits/mod.rs", set()))

    def test_public_glossary_inputs_and_generators_are_included(self):
        for path in ("assets/glossary/chinese-phrases-en.tsv", "assets/glossary/english-terms.tsv",
                     "assets/glossary/chinese-extra-senses-en.tsv", "tools/corpus/test_chinese_phrase_glosses.py",
                     "tools/corpus/chinese_phrase_glosses.py", "tools/corpus/english_glosses.py"):
            with self.subTest(path=path):
                self.assertTrue(export.selected(path, set()))
        self.assertFalse(export.selected("assets/glossary/private-notes.tsv", set()))

    def test_existing_output_is_preserved(self):
        with tempfile.TemporaryDirectory() as directory:
            target = Path(directory)
            marker = target / "keep.txt"
            marker.write_text("keep")
            with self.assertRaisesRegex(RuntimeError, "目标已存在"):
                export.export(target)
            self.assertEqual(marker.read_text(), "keep")

    def test_secret_stops_export_before_any_copy(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            source = root / "apps/android/release/accident.txt"
            source.parent.mkdir(parents=True)
            source.write_text("-" * 5 + "BEGIN PRIVATE KEY" + "-" * 5 + "\ntest-only-not-a-key")
            filename = source.relative_to(root).as_posix().encode() + b"\0"
            target = root / "review"
            with patch.object(export, "ROOT", root), patch.object(export.subprocess, "check_output", return_value=filename):
                with self.assertRaisesRegex(RuntimeError, "未导出"):
                    export.export(target)
            self.assertFalse(target.exists())

    def test_corrupted_cache_is_rejected_without_network(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "sample.aar").write_bytes(b"tampered")
            entry = {"path": "sample.aar", "sha256": hashlib.sha256(b"expected").hexdigest()}
            with patch.object(prepare.urllib.request, "urlopen") as network:
                with self.assertRaisesRegex(RuntimeError, "缓存校验失败"):
                    prepare.fetch(entry, root, True)
                network.assert_not_called()

    def test_offline_missing_dependency_does_not_download(self):
        with tempfile.TemporaryDirectory() as directory:
            with patch.object(prepare.urllib.request, "urlopen") as network:
                with self.assertRaisesRegex(RuntimeError, "缺少缓存"):
                    prepare.fetch({"path": "missing.aar"}, Path(directory), True)
                network.assert_not_called()


if __name__ == "__main__":
    unittest.main()
