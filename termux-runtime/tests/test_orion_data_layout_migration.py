import tempfile
import unittest
from pathlib import Path

from orion_data_layout_migration import migrate_legacy_nested_data


class DataLayoutMigrationTests(unittest.TestCase):
    def test_plan_is_non_destructive_and_copy_requires_confirmation(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            source = root / "data" / "data" / "memory" / "personal"
            source.mkdir(parents=True)
            legacy = source / "entry.ormem"
            legacy.write_bytes(b"ORION legacy record")
            plan = migrate_legacy_nested_data(root)
            self.assertEqual("planned", plan["status"])
            self.assertEqual(1, plan["files"])
            self.assertFalse((root / "data" / "memory" / "personal" / "entry.ormem").exists())
            self.assertTrue(legacy.exists())
            result = migrate_legacy_nested_data(root, confirmed=True)
            target = root / "data" / "memory" / "personal" / "entry.ormem"
            self.assertEqual(1, result["copied"])
            self.assertEqual(legacy.read_bytes(), target.read_bytes())
            self.assertTrue(legacy.exists())

    def test_conflicting_destination_aborts_before_any_copy(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            source_dir = root / "data" / "data" / "memory" / "personal"
            source_dir.mkdir(parents=True)
            (source_dir / "a.ormem").write_bytes(b"new-a")
            (source_dir / "b.ormem").write_bytes(b"new-b")
            target_dir = root / "data" / "memory" / "personal"
            target_dir.mkdir(parents=True)
            (target_dir / "b.ormem").write_bytes(b"different")
            with self.assertRaises(FileExistsError):
                migrate_legacy_nested_data(root, confirmed=True)
            self.assertFalse((target_dir / "a.ormem").exists())

    def test_identical_existing_files_are_idempotently_skipped(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            source = root / "data" / "data" / "knowledge" / "knowledge"
            source.mkdir(parents=True)
            (source / "one.ormem").write_bytes(b"same")
            target = root / "data" / "knowledge" / "knowledge"
            target.mkdir(parents=True)
            (target / "one.ormem").write_bytes(b"same")
            result = migrate_legacy_nested_data(root, confirmed=True)
            self.assertEqual(0, result["copied"])
            self.assertEqual(1, result["identical"])

    def test_dangling_symlink_destination_is_rejected_during_preflight(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            source = root / "data" / "data" / "memory" / "personal"
            source.mkdir(parents=True)
            (source / "a.ormem").write_bytes(b"record")
            target = root / "data" / "memory" / "personal"
            target.mkdir(parents=True)
            (target / "a.ormem").symlink_to(root / "missing-target")
            with self.assertRaises(ValueError):
                migrate_legacy_nested_data(root, confirmed=True)

    def test_symlinked_destination_parent_aborts_before_any_copy(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            memory_source = root / "data" / "data" / "memory" / "personal"
            knowledge_source = root / "data" / "data" / "knowledge" / "knowledge"
            memory_source.mkdir(parents=True)
            knowledge_source.mkdir(parents=True)
            (memory_source / "a.ormem").write_bytes(b"safe-memory")
            (knowledge_source / "b.ormem").write_bytes(b"unsafe-parent")
            outside = root / "outside"
            outside.mkdir()
            (root / "data" / "knowledge").symlink_to(outside, target_is_directory=True)
            with self.assertRaisesRegex(ValueError, "Parent de destination symbolique"):
                migrate_legacy_nested_data(root, confirmed=True)
            self.assertFalse((root / "data" / "memory" / "personal" / "a.ormem").exists())
    def test_symlink_in_legacy_tree_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            source = root / "data" / "data" / "documents"
            source.mkdir(parents=True)
            outside = root / "outside.txt"
            outside.write_text("do not import")
            (source / "linked.txt").symlink_to(outside)
            with self.assertRaises(ValueError):
                migrate_legacy_nested_data(root, confirmed=True)
            self.assertFalse((root / "data" / "documents" / "linked.txt").exists())


if __name__ == "__main__":
    unittest.main()
