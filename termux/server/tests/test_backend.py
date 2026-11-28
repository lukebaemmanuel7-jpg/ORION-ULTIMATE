import base64
import os
import sqlite3
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from modules.documents.extracteurs import extraire
from modules.documents.importateur import decouper_texte
from modules.documents.registre_documents import identifier_domaine, connexion
from modules.security_gateway.gateway import encrypt_text, decrypt_text
from modules.task_engine.engine import _split_steps, _PRIVATE


class DocumentTests(unittest.TestCase):
    def test_split_text_preserves_overlap(self):
        parts = decouper_texte(("mot " * 900).strip())
        self.assertGreater(len(parts), 1)
        self.assertLessEqual(max(map(len, parts)), 1200)
        self.assertIn(parts[0][-40:], parts[1])

    def test_domain_detection_handles_accents(self):
        self.assertEqual(identifier_domaine("La télécommunication par fibre optique"), "telecommunications")

    def test_extract_txt(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "cours.txt"
            path.write_text("Réseaux et transmission", encoding="utf-8")
            self.assertEqual(extraire(path), "Réseaux et transmission")

    def test_reject_unsupported_format(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "payload.bin"
            path.write_bytes(b"not allowed")
            with self.assertRaises(ValueError):
                extraire(path)

    def test_registry_connection_is_closed_after_transaction(self):
        connection = None
        with connexion() as db:
            db.execute("SELECT 1")
            connection = db
        with self.assertRaises(sqlite3.ProgrammingError):
            connection.execute("SELECT 1")


class PlanningAndSecurityTests(unittest.TestCase):
    def test_explicit_request_steps_are_split(self):
        steps = _split_steps("Lire le document puis résumer les idées ensuite vérifier les sources")
        self.assertGreaterEqual(len(steps), 3)

    def test_sensitive_authentication_data_is_detected(self):
        self.assertIsNotNone(_PRIVATE.search("Voici mon mot de passe"))

    def test_authenticated_encryption_round_trip(self):
        key = base64.urlsafe_b64encode(bytes(range(32))).decode("ascii").rstrip("=")
        with patch.dict(os.environ, {"ORION_DATA_KEY": key}):
            encrypted = encrypt_text("mémoire ORION", b"unit-test")
            self.assertNotIn("mémoire ORION", encrypted)
            self.assertEqual(decrypt_text(encrypted, b"unit-test"), "mémoire ORION")
            with self.assertRaises(Exception):
                decrypt_text(encrypted, b"wrong-context")


if __name__ == "__main__":
    unittest.main()
