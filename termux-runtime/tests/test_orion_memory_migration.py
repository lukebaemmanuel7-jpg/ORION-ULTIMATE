import json
import sqlite3
import sys
import tempfile
import unittest
from unittest.mock import patch
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from orion_memory import PortableMemoryRepository
from orion_memory_migration import apply_legacy_migration, preview_legacy_migration


class LegacyMemoryMigrationTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.data = self.root / "data"
        (self.data / "knowledge").mkdir(parents=True)
        (self.data / "memory.json").write_text(
            json.dumps([{"texte": "Souvenir à conserver", "date": "2026-01-01 10:00:00"}]),
            encoding="utf-8"
        )
        (self.data / "history.json").write_text(
            json.dumps([{"utilisateur": "Question", "orion": "Réponse", "date": "2026-01-02T10:00:00Z"}]),
            encoding="utf-8"
        )
        db = sqlite3.connect(self.data / "knowledge" / "orion_knowledge.db")
        db.execute("CREATE TABLE connaissances (id INTEGER PRIMARY KEY, domaine TEXT, sujet TEXT, contenu TEXT, source TEXT)")
        db.execute("INSERT INTO connaissances VALUES (1, 'technique', 'Réseau', 'Définition du réseau', 'source-test')")
        db.commit()
        db.close()
        self.repo_root = self.root / "portable"
        self.repo_root.mkdir()
        self.repository = PortableMemoryRepository(self.repo_root)

    def tearDown(self):
        self.temp.cleanup()

    def test_preview_is_read_only_and_personal_is_excluded_by_default(self):
        report = preview_legacy_migration(self.root, now_epoch_ms=100)
        self.assertEqual(2, report.planned)
        self.assertNotIn("memory.json", report.sources)
        self.assertTrue((self.data / "memory.json").exists())
        self.assertEqual(0, self.repository.count())

    def test_preview_rejects_symlinked_data_parent(self):
        external = self.root / "external-data"
        self.data.rename(external)
        self.data.symlink_to(external, target_is_directory=True)
        report = preview_legacy_migration(self.root, include_personal=True, now_epoch_ms=100)
        self.assertEqual(0, report.planned)
        self.assertTrue(any("symbolique" in error for error in report.errors))
        self.assertTrue((external / "memory.json").exists())
    def test_apply_requires_explicit_confirmation(self):
        report = preview_legacy_migration(self.root, include_personal=True, now_epoch_ms=100)
        blocked = apply_legacy_migration(report, self.repository, confirm_import=False)
        self.assertTrue(blocked.blocked)
        self.assertEqual(0, self.repository.count())

    def test_oversized_legacy_content_is_rejected_without_truncation(self):
        long_text = "x" * 10_001
        (self.data / "memory.json").write_text(
            json.dumps([{"texte": long_text, "date": "2026-01-01T00:00:00Z"}]),
            encoding="utf-8"
        )
        report = preview_legacy_migration(
            self.root, include_personal=True, include_conversations=False,
            include_knowledge=False, now_epoch_ms=100
        )
        self.assertEqual(0, report.planned)
        self.assertTrue(any("sans troncature" in error for error in report.errors))
        self.assertIn(long_text, (self.data / "memory.json").read_text(encoding="utf-8"))

    def test_invalid_legacy_timestamp_blocks_import_instead_of_substituting(self):
        (self.data / "history.json").write_text(
            json.dumps([{"utilisateur": "Question", "orion": "Réponse", "date": "not-a-date"}]),
            encoding="utf-8"
        )
        report = preview_legacy_migration(
            self.root, include_personal=False, include_conversations=True,
            include_knowledge=False, now_epoch_ms=100
        )
        self.assertEqual(0, report.planned)
        self.assertTrue(any("Horodatage legacy invalide" in error for error in report.errors))

    def test_non_object_json_entries_block_the_source(self):
        (self.data / "history.json").write_text(
            json.dumps([{"utilisateur": "Question", "orion": "Réponse"}, "unexpected"]),
            encoding="utf-8"
        )
        report = preview_legacy_migration(
            self.root, include_personal=False, include_conversations=True,
            include_knowledge=False, now_epoch_ms=100
        )
        self.assertEqual(0, report.planned)
        self.assertTrue(any("ne sont pas des objets" in error for error in report.errors))

    def test_oversized_knowledge_subject_is_rejected_without_truncation(self):
        connection = sqlite3.connect(self.data / "knowledge" / "orion_knowledge.db")
        connection.execute("UPDATE connaissances SET sujet=?", ("S" * 301,))
        connection.commit()
        connection.close()
        report = preview_legacy_migration(
            self.root, include_personal=False, include_conversations=False,
            include_knowledge=True, now_epoch_ms=100
        )
        self.assertEqual(0, report.planned)
        self.assertTrue(any("sans troncature" in error for error in report.errors))

    def test_incomplete_existing_inventory_blocks_conflict_preflight(self):
        report = preview_legacy_migration(self.root, include_personal=True, now_epoch_ms=100)
        with patch.object(self.repository, "count", return_value=10_001):
            applied = apply_legacy_migration(report, self.repository, confirm_import=True)
        self.assertTrue(applied.blocked)
        self.assertTrue(any("inventaire complet requis" in error for error in applied.errors))
        self.assertEqual(0, self.repository.count())

    def test_confirmed_migration_imports_without_removing_sources(self):
        report = preview_legacy_migration(self.root, include_personal=True, now_epoch_ms=100)
        applied = apply_legacy_migration(report, self.repository, confirm_import=True)
        self.assertFalse(applied.blocked)
        self.assertEqual(3, applied.applied)
        self.assertEqual(1, self.repository.count("PERSONAL"))
        self.assertEqual(1, self.repository.count("CONVERSATION"))
        self.assertEqual(1, self.repository.count("KNOWLEDGE"))
        self.assertTrue((self.data / "memory.json").exists())
        self.assertTrue((self.data / "history.json").exists())


if __name__ == "__main__":
    unittest.main()
