import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from modules.studio import preferences
from modules.connect import registre
from modules.core.diagnostics import rapport

class TestOrion240(unittest.TestCase):
    def test_studio_save_and_validation(self):
        with tempfile.TemporaryDirectory() as tmp:
            cible = Path(tmp) / "prefs.json"
            with patch.object(preferences, "FICHIER", cible):
                saved = preferences.enregistrer({"theme":"cyberpunk", "accent":"violet", "animations":False})
                self.assertEqual(saved["theme"], "cyberpunk")
                self.assertFalse(preferences.lire()["animations"])
                with self.assertRaises(ValueError):
                    preferences.enregistrer({"theme":"inconnu", "accent":"violet", "animations":True})

    def test_connect_register_and_revoke(self):
        with tempfile.TemporaryDirectory() as tmp:
            cible = Path(tmp) / "devices.json"
            with patch.object(registre, "FICHIER", cible):
                item = registre.enregistrer("Raspberry du bureau", "raspberry_pi", ["statut"])
                self.assertEqual(item["etat"], "enregistre_non_appaire")
                self.assertEqual(item["acces"], "aucune_commande_distante")
                self.assertTrue(registre.retirer(item["id"]))
                self.assertEqual(registre.lister(), [])

    def test_connect_rejects_unknown_capability(self):
        with tempfile.TemporaryDirectory() as tmp:
            with patch.object(registre, "FICHIER", Path(tmp) / "devices.json"):
                with self.assertRaises(ValueError):
                    registre.enregistrer("ESP salon", "esp32", ["executer_commande"])

    def test_core_is_read_only_report(self):
        data = rapport()
        self.assertEqual(data["etat"], "operationnel")
        self.assertTrue(data["serveur_local_uniquement"])
        self.assertEqual(data["mode_diagnostic"], "lecture seule")

if __name__ == "__main__":
    unittest.main()
