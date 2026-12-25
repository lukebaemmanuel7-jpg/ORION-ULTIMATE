from __future__ import annotations

import json
import tempfile
import unittest
from pathlib import Path

from persistence.data_layout import DATA_DIRECTORIES, LEGACY_V1_DATA_DIRECTORIES, DataLayout, DataLayoutError, SCHEMA_VERSION
from server.app import build
from server.config import ServerConfig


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


    def test_status_detects_a_missing_or_symlinked_area_after_initialization(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary) / "data"
            layout = DataLayout(root)
            layout.initialize()
            memory = root / "memory"
            memory.rmdir()
            outside = Path(temporary) / "outside"
            outside.mkdir()
            memory.symlink_to(outside, target_is_directory=True)
            self.assertEqual(layout.status()["status"], "degraded")

    def test_status_detects_a_corrupt_or_incompatible_manifest(self):
        with tempfile.TemporaryDirectory() as temporary:
            layout = DataLayout(Path(temporary) / "data")
            layout.initialize()
            layout.manifest.write_text("{broken", encoding="utf-8")
            self.assertEqual(layout.status()["status"], "degraded")


    def test_status_rejects_boolean_schema_version(self):
        with tempfile.TemporaryDirectory() as temporary:
            layout = DataLayout(Path(temporary) / "data")
            layout.initialize()
            manifest = json.loads(layout.manifest.read_text(encoding="utf-8"))
            manifest["schema_version"] = True
            layout.manifest.write_text(json.dumps(manifest), encoding="utf-8")
            self.assertEqual(layout.status()["status"], "degraded")

    def test_rejected_migration_does_not_create_new_data_areas(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary) / "data"
            metadata = root / "metadata"
            metadata.mkdir(parents=True)
            (metadata / "data_schema.json").write_text(json.dumps({
                "format": "ORION-SERVER-DATA",
                "schema_version": 0,
                "created_at_ms": 1,
                "directories": [],
            }), encoding="utf-8")
            with self.assertRaisesRegex(DataLayoutError, "Migration DATA requise"):
                DataLayout(root).initialize()
            self.assertFalse((root / "memory").exists())


    def test_schema_v1_migration_requires_explicit_approval_and_preserves_files(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary) / "data"
            for name in LEGACY_V1_DATA_DIRECTORIES:
                (root / name).mkdir(parents=True, exist_ok=True)
                (root / name).chmod(0o700)
            sentinel = root / "memory" / "keep.json"
            sentinel.write_text("private user data", encoding="utf-8")
            manifest = {
                "format": "ORION-SERVER-DATA",
                "schema_version": 1,
                "created_at_ms": 1,
                "directories": list(LEGACY_V1_DATA_DIRECTORIES),
            }
            (root / "metadata" / "data_schema.json").write_text(json.dumps(manifest), encoding="utf-8")
            layout = DataLayout(root)
            with self.assertRaisesRegex(DataLayoutError, "Migration DATA requise"):
                layout.initialize()
            self.assertFalse((root / "tasks").exists())
            with self.assertRaisesRegex(DataLayoutError, "Approbation explicite"):
                layout.migrate_schema()
            self.assertFalse((root / "tasks").exists())
            result = layout.migrate_schema(explicitly_approved=True)
            self.assertEqual("ready", result["status"])
            self.assertEqual(2, result["schema_version"])
            self.assertEqual("private user data", sentinel.read_text(encoding="utf-8"))
            self.assertTrue((root / "tasks").is_dir())
            self.assertTrue((root / "security").is_dir())
            self.assertTrue((root / "settings").is_dir())

    def test_server_build_initializes_and_advertises_data_fabric(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            config = ServerConfig(
                home=root / "home",
                data_dir=root / "data",
                models_dir=root / "models",
                cache_dir=root / "cache",
                log_dir=root / "logs",
                host="127.0.0.1",
                port=0,
                profile="linux-pc",
                model_url=None,
            )
            core, token = build(config)
            self.assertTrue(token)
            self.assertEqual(core.status()["authority"], "ORION_SERVER_CORE")
            data_capability = next(
                item for item in core.capabilities.describe(core.model.available)
                if item["id"] == "data.fabric"
            )
            self.assertEqual(data_capability["status"], "ready")
            self.assertTrue((root / "data" / "metadata" / "data_schema.json").is_file())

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
