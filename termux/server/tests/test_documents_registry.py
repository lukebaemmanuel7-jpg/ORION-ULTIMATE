"""Tests d'intégration du registre et de l'import documentaire."""
import os
import stat
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from modules.documents import registre_documents as registre
from modules.documents import importateur
from modules.security_gateway import gateway


class DocumentRegistryTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        root = Path(self.temp.name)
        self.index = root / "index"
        self.index.mkdir(mode=0o700)
        self.db = self.index / "documents.sqlite3"
        self.key_dir = root / "security"
        self.originals = root / "documents" / "originaux"
        self.patches = [
            patch.object(registre, "DOSSIER", self.index),
            patch.object(registre, "DATABASE", self.db),
            patch.object(gateway, "DATA_DIR", self.key_dir),
            patch.object(importateur, "DOSSIER_ORIGINAUX", self.originals),
            patch.object(importateur, "extraire", return_value=(
                "Les télécommunications utilisent des réseaux et des signaux "
                "pour transmettre des informations à distance."
            )),
        ]
        for item in self.patches:
            item.start()
        registre.initialiser()

    def tearDown(self):
        for item in reversed(self.patches):
            item.stop()
        self.temp.cleanup()

    def test_index_storage_permissions_are_private(self):
        with registre.connexion():
            pass
        self.assertEqual(stat.S_IMODE(self.index.stat().st_mode), 0o700)
        self.assertEqual(stat.S_IMODE(self.db.stat().st_mode), 0o600)

    def test_passages_are_encrypted_and_searchable(self):
        source = Path(self.temp.name) / "cours.txt"
        source.write_text("contenu source", encoding="utf-8")
        result = importateur.importer_document(source)
        self.assertTrue(result["succes"])
        with registre.connexion() as db:
            stored = db.execute("SELECT contenu FROM passages").fetchone()[0]
        self.assertTrue(stored.startswith("ORION2.8:"))
        matches = registre.rechercher_passages("réseaux signaux")
        self.assertTrue(matches)
        self.assertIn("réseaux", matches[0]["contenu"])

    def test_duplicate_import_restores_missing_managed_copy(self):
        source = Path(self.temp.name) / "cours.txt"
        source.write_text("contenu source", encoding="utf-8")
        first = importateur.importer_document(source)
        self.assertTrue(first["succes"])
        managed_copy = Path(registre.lister_documents()[0]["chemin"])
        managed_copy.unlink()

        second = importateur.importer_document(source)
        self.assertFalse(second["succes"])
        self.assertEqual(second["message"], "Ce document existe déjà.")
        self.assertTrue(managed_copy.is_file())


if __name__ == "__main__":
    unittest.main()
