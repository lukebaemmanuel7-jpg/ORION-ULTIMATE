from __future__ import annotations

import json
import tempfile
import unittest
from pathlib import Path

from persistence.data_layout import DATA_DIRECTORIES, DataLayout, DataLayoutError, SCHEMA_VERSION


class DataLayoutTests(unittest.TestCase):
    def test_initializes_versioned_layout_idempotently(self):
        with tempfile.TemporaryDirectory() as temporary:
            layout = DataLayout(Path(temporary) / "orion-data")
            first = layout.initialize()
            second = layout.initialize()
            self.assertEqual(first, second)
            self.assertEqual(first["status"], "ready")
            self.assertEqual(first["schema_version"], SCHEMA_VERSION)
            self.assertEqual(first["areas"], list(DATA_DIRECTORIES))
            self.assertTrue(layout.manifest.is_file())

    def test_preserves_existing_files_and_unknown_user_content(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary) / "data"
            root.mkdir()
            sentinel = root / "keep-me.txt"
            sentinel.write_text("user data", encoding="utf-8")
            DataLayout(root).initialize()
            self.assertEqual(sentinel.read_text(encoding="utf-8"), "user data")

    def test_rejects_newer_schema_without_overwriting_manifest(self):
        with tempfile.TemporaryDirectory() as temporary:
            layout = DataLayout(Path(temporary) / "data")
            layout.initialize()
            original = json.loads(layout.manifest.read_text(encoding="utf-8"))
            original["schema_version"] = SCHEMA_VERSION + 1
            layout.manifest.write_text(json.dumps(original), encoding="utf-8")
            before = layout.manifest.read_bytes()
            with self.assertRaises(DataLayoutError):
                layout.initialize()
            self.assertEqual(layout.manifest.read_bytes(), before)

    def test_rejects_older_schema_until_migration_exists(self):
        with tempfile.TemporaryDirectory() as temporary:
            layout = DataLayout(Path(temporary) / "data")
            layout.initialize()
            original = json.loads(layout.manifest.read_text(encoding="utf-8"))
            original["schema_version"] = 0
            layout.manifest.write_text(json.dumps(original), encoding="utf-8")
            with self.assertRaisesRegex(DataLayoutError, "Migration DATA requise"):
                layout.initialize()

    def test_rejects_symlinked_data_area(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary) / "data"
            root.mkdir()
            target = Path(temporary) / "outside"
            target.mkdir()
            (root / "memory").symlink_to(target, target_is_directory=True)
            with self.assertRaises(DataLayoutError):
                DataLayout(root).initialize()

    def test_rejects_non_regular_manifest(self):
        with tempfile.TemporaryDirectory() as temporary:
            layout = DataLayout(Path(temporary) / "data")
            layout.initialize()
            layout.manifest.unlink()
            layout.manifest.mkdir()
            with self.assertRaises(DataLayoutError):
                layout.initialize()


if __name__ == "__main__":
    unittest.main()
