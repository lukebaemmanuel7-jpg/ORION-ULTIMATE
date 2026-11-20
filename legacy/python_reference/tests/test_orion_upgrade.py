import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))


class OrionUpgradeTests(unittest.TestCase):
    def test_catalogue_search_is_independent_of_user_database(self):
        """Use a disposable fixture; private historical knowledge DB is intentionally excluded."""
        from modules import knowledge

        with tempfile.TemporaryDirectory() as directory:
            database = Path(directory) / "knowledge.db"
            with patch.object(knowledge, "DATABASE", database):
                knowledge.initialiser()
                for index in range(30):
                    domain = "Télécommunications" if index % 2 == 0 else "Informatique"
                    subject = "Fibre optique atténuation" if index == 0 else f"Notion technique {index}"
                    knowledge.ajouter(domain, subject, f"Contenu pédagogique de démonstration {index}.")
                stats = knowledge.statistiques()
                self.assertGreaterEqual(stats["connaissances"], 30)
                self.assertTrue(knowledge.rechercher_pertinente("fibre optique attenuation"))

    def test_backlog_loader_accepts_fixture_without_private_history(self):
        """Validate project-backlog parsing without restoring personal old-project data."""
        from modules import projets

        fixture = {
            "projets": [
                {"id": str(i), "titre": ("Étude télécommunications" if i == 0 else f"Projet exemple {i}"), "statut": "exemple"}
                for i in range(5)
            ],
            "requetes_interrompues": [],
        }
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "projects.json"
            path.write_text(json.dumps(fixture, ensure_ascii=False), encoding="utf-8")
            with patch.object(projets, "FICHIER", path):
                data = projets.charger()
        self.assertGreaterEqual(len(data.get("projets", [])), 5)
        self.assertTrue(any("télécommunications" in p.get("titre", "").lower() for p in data["projets"]))

    def test_server_local_security_configuration(self):
        source = (ROOT / "server.py").read_text(encoding="utf-8")
        self.assertIn('HOST not in ("127.0.0.1", "localhost")', source)
        self.assertIn("MAX_BODY", source)


if __name__ == "__main__":
    unittest.main()
