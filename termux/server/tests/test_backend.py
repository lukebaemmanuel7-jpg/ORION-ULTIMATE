import base64
import hashlib
import os
import sqlite3
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from modules.documents.extracteurs import extraire
from modules.documents.importateur import decouper_texte
from modules.documents import importateur
from modules.documents.registre_documents import identifier_domaine, connexion
from modules.documents import registre_documents as registry
from modules import memory_store
from modules.task_engine import engine as task_engine
from modules.security_gateway.gateway import encrypt_text, decrypt_text
from modules.task_engine.engine import _split_steps, _PRIVATE, _SIDE_EFFECT, _normaliser_securite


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

    def test_import_rejects_excessive_extracted_text(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "large.txt"
            path.write_text("source", encoding="utf-8")
            with patch.object(
                importateur, "extraire",
                return_value="x" * (importateur.TAILLE_TEXTE_MAX + 1),
            ):
                result = importateur.importer_document(path)
            self.assertFalse(result["succes"])
            self.assertIn("limite de 5 Mo", result["message"])

    def test_registry_connection_is_closed_after_transaction(self):
        connection = None
        with connexion() as db:
            db.execute("SELECT 1")
            connection = db
        with self.assertRaises(sqlite3.ProgrammingError):
            connection.execute("SELECT 1")

    def test_document_passages_are_encrypted_at_rest(self):
        with tempfile.TemporaryDirectory() as directory:
            database = Path(directory) / "documents.sqlite3"
            key = base64.urlsafe_b64encode(bytes(range(32))).decode("ascii").rstrip("=")
            with patch.object(registry, "DATABASE", database), patch.dict(os.environ, {"ORION_DATA_KEY": key}):
                registry.initialiser()
                document = registry.enregistrer_document(
                    "notes.txt", ".txt", Path(directory) / "notes.txt", 20, "a" * 64
                )
                self.assertTrue(document["succes"])
                self.assertTrue(registry.enregistrer_passages(
                    document["id"], ["contenu confidentiel ORION"]
                ))
                with sqlite3.connect(database) as db:
                    stored = db.execute("SELECT contenu FROM passages").fetchone()[0]
                self.assertTrue(stored.startswith("ORION2.8:"))
                self.assertNotIn("contenu confidentiel", stored)
                results = registry.rechercher_passages("confidentiel")
                self.assertEqual(results[0]["contenu"], "contenu confidentiel ORION")

    def test_managed_document_copy_uses_private_permissions(self):
        import stat
        from modules.documents import importateur

        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            source = root / "source.txt"
            source.write_text("Document confidentiel ORION", encoding="utf-8")
            managed = root / "managed"
            with patch.object(importateur, "DOSSIER_ORIGINAUX", managed):
                destination, created = importateur._copier_original(source, "e" * 64)
                self.assertTrue(created)
                self.assertEqual(destination.read_text(encoding="utf-8"), source.read_text(encoding="utf-8"))
                self.assertEqual(stat.S_IMODE(managed.stat().st_mode), 0o700)
                self.assertEqual(stat.S_IMODE(destination.stat().st_mode), 0o600)
                destination.chmod(0o644)
                same_destination, created_again = importateur._copier_original(source, "e" * 64)
                self.assertFalse(created_again)
                self.assertEqual(same_destination, destination)
                self.assertEqual(stat.S_IMODE(destination.stat().st_mode), 0o600)

    def test_corrupt_document_passage_does_not_break_search(self):
        with tempfile.TemporaryDirectory() as directory:
            database = Path(directory) / "documents.sqlite3"
            key = base64.urlsafe_b64encode(bytes(reversed(range(32)))).decode("ascii").rstrip("=")
            with patch.object(registry, "DATABASE", database), patch.dict(os.environ, {"ORION_DATA_KEY": key}):
                registry.initialiser()
                damaged = registry.enregistrer_document(
                    "document-altéré.txt", ".txt", Path(directory) / "a.txt", 10, "c" * 64
                )
                valid = registry.enregistrer_document(
                    "document-valide.txt", ".txt", Path(directory) / "b.txt", 10, "d" * 64
                )
                self.assertTrue(registry.enregistrer_passages(
                    damaged["id"], ["Passage confidentiel endommagé."]
                ))
                self.assertTrue(registry.enregistrer_passages(
                    valid["id"], ["La fibre optique transporte les données numériques."]
                ))
                with sqlite3.connect(database) as db:
                    db.execute(
                        "UPDATE passages SET contenu=? WHERE document_id=?",
                        ("ORION2.8:ciphertext-invalide", damaged["id"])
                    )
                    db.commit()
                # Le contrôle de migration au démarrage doit aussi tolérer cette ligne.
                registry.initialiser()
                results = registry.rechercher_passages("fibre optique données")
                self.assertEqual(len(results), 1)
                self.assertEqual(results[0]["document_id"], valid["id"])

    def test_legacy_plaintext_passages_are_migrated(self):
        with tempfile.TemporaryDirectory() as directory:
            database = Path(directory) / "legacy.sqlite3"
            key = base64.urlsafe_b64encode(bytes(reversed(range(32)))).decode("ascii").rstrip("=")
            with patch.object(registry, "DATABASE", database), patch.dict(os.environ, {"ORION_DATA_KEY": key}):
                registry.initialiser()
                document = registry.enregistrer_document(
                    "ancien.txt", ".txt", Path(directory) / "ancien.txt", 12, "b" * 64
                )
                with sqlite3.connect(database) as db:
                    db.execute(
                        "INSERT INTO passages(document_id, numero, contenu) VALUES (?, ?, ?)",
                        (document["id"], 1, "ancien passage confidentiel"),
                    )
                    db.commit()
                registry.initialiser()
                with sqlite3.connect(database) as db:
                    stored = db.execute("SELECT contenu FROM passages").fetchone()[0]
                self.assertTrue(stored.startswith("ORION2.8:"))
                self.assertEqual(
                    registry.rechercher_passages("confidentiel")[0]["contenu"],
                    "ancien passage confidentiel",
                )


    def test_memory_is_encrypted_searchable_deduplicated_and_deletable(self):
        with tempfile.TemporaryDirectory() as directory:
            memory_dir = Path(directory)
            database = memory_dir / "memory.sqlite3"
            key = base64.urlsafe_b64encode(bytes(range(31, -1, -1))).decode("ascii").rstrip("=")
            with patch.object(memory_store, "MEMORY_DIR", memory_dir), \
                 patch.object(memory_store, "DB_PATH", database), \
                 patch.dict(os.environ, {"ORION_DATA_KEY": key}):
                first = memory_store.memoriser(
                    "Le projet ORION utilise une mémoire locale chiffrée.",
                    "Architecture ORION",
                    "projet",
                    "conversation",
                )
                self.assertEqual(first["status"], "success")
                with sqlite3.connect(database) as db:
                    row = db.execute(
                        "SELECT title,content,category,source FROM memories"
                    ).fetchone()
                self.assertTrue(all(value.startswith("ORION2.8:") for value in row))
                self.assertNotIn("mémoire locale", " ".join(row))
                results = memory_store.rechercher("mémoire locale ORION")
                self.assertEqual(results[0]["title"], "Architecture ORION")
                self.assertIn("mémoire locale", results[0]["content"])
                second = memory_store.memoriser(
                    "Le projet ORION utilise une mémoire locale chiffrée.",
                    "Architecture ORION",
                    "projet",
                    "conversation",
                )
                self.assertEqual(first["id"], second["id"])
                self.assertTrue(second["updated"])
                self.assertTrue(memory_store.supprimer(first["id"]))
                self.assertEqual(memory_store.lister(), [])

    def test_legacy_plaintext_hash_fingerprint_migrates_to_keyed_hmac(self):
        with tempfile.TemporaryDirectory() as directory:
            memory_dir = Path(directory)
            database = memory_dir / "memory.sqlite3"
            key = base64.urlsafe_b64encode(bytes(range(32))).decode("ascii").rstrip("=")
            content = "Souvenir historique ORION à protéger."
            old_fingerprint = hashlib.sha256(
                memory_store._normalize(content).encode("utf-8")
            ).hexdigest()
            with patch.object(memory_store, "MEMORY_DIR", memory_dir), \
                 patch.object(memory_store, "DB_PATH", database), \
                 patch.dict(os.environ, {"ORION_DATA_KEY": key}):
                with sqlite3.connect(database) as db:
                    db.execute("""
                        CREATE TABLE memories (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            fingerprint TEXT NOT NULL UNIQUE,
                            title TEXT NOT NULL,
                            content TEXT NOT NULL,
                            category TEXT NOT NULL,
                            source TEXT NOT NULL,
                            created_at TEXT NOT NULL,
                            updated_at TEXT NOT NULL
                        )
                    """)
                    db.execute(
                        "INSERT INTO memories(fingerprint,title,content,category,source,created_at,updated_at) "
                        "VALUES(?,?,?,?,?,?,?)",
                        (
                            old_fingerprint,
                            encrypt_text("Souvenir historique", memory_store.AD_TITLE),
                            encrypt_text(content, memory_store.AD_CONTENT),
                            encrypt_text("projet", memory_store.AD_CATEGORY),
                            encrypt_text("migration", memory_store.AD_SOURCE),
                            "2026-01-01T00:00:00+00:00",
                            "2026-01-01T00:00:00+00:00",
                        )
                    )
                    db.commit()
                # Le premier accès après migration peut être une écriture :
                # elle doit ouvrir sa transaction sans collision avec celle
                # utilisée pour migrer les empreintes historiques.
                inserted = memory_store.memoriser(
                    "Nouveau souvenir après migration ORION.",
                    "Souvenir récent",
                    "test",
                    "unittest",
                )
                self.assertEqual(inserted["status"], "success")
                listed = memory_store.lister()
                self.assertEqual(
                    {item["title"] for item in listed},
                    {"Souvenir historique", "Souvenir récent"},
                )
                with sqlite3.connect(database) as db:
                    fingerprint, version = db.execute(
                        "SELECT fingerprint,fingerprint_version FROM memories"
                    ).fetchone()
                self.assertEqual(version, 2)
                self.assertNotEqual(fingerprint, old_fingerprint)
                self.assertEqual(fingerprint, memory_store._fingerprint(content))

    def test_corrupt_memory_row_does_not_break_search(self):
        with tempfile.TemporaryDirectory() as directory:
            memory_dir = Path(directory)
            database = memory_dir / "memory.sqlite3"
            key = base64.urlsafe_b64encode(bytes(range(32))).decode("ascii").rstrip("=")
            with patch.object(memory_store, "MEMORY_DIR", memory_dir), \
                 patch.object(memory_store, "DB_PATH", database), \
                 patch.dict(os.environ, {"ORION_DATA_KEY": key}):
                damaged = memory_store.memoriser(
                    "Souvenir confidentiel sur la souveraineté numérique.",
                    "Souvenir altéré", "test", "unittest"
                )
                valid = memory_store.memoriser(
                    "Le réseau local ORION utilise une connexion sécurisée.",
                    "Souvenir valide", "test", "unittest"
                )
                with sqlite3.connect(database) as db:
                    db.execute(
                        "UPDATE memories SET content=? WHERE id=?",
                        ("ORION2.8:ciphertext-invalide", damaged["id"])
                    )
                    db.commit()
                results = memory_store.rechercher("réseau local sécurisé")
                self.assertEqual([item["id"] for item in results], [valid["id"]])
                self.assertEqual(memory_store.lister()[0]["title"], "Souvenir valide")

    def test_missing_memory_key_is_not_misreported_as_corrupt_rows(self):
        from modules.security_gateway import gateway as security_gateway

        with tempfile.TemporaryDirectory() as directory:
            memory_dir = Path(directory)
            database = memory_dir / "memory.sqlite3"
            key = base64.urlsafe_b64encode(bytes(range(32))).decode("ascii").rstrip("=")
            with patch.object(memory_store, "MEMORY_DIR", memory_dir), \
                 patch.object(memory_store, "DB_PATH", database), \
                 patch.dict(os.environ, {"ORION_DATA_KEY": key}):
                memory_store.memoriser("Souvenir nécessitant une clé valide.", "Test clé")
                with patch.object(
                    security_gateway, "_data_key",
                    side_effect=RuntimeError("clé locale indisponible")
                ):
                    with self.assertRaisesRegex(RuntimeError, "clé locale indisponible"):
                        memory_store.rechercher("souvenir clé")

    def test_concurrent_duplicate_memories_are_serialized(self):
        from concurrent.futures import ThreadPoolExecutor
        import threading

        with tempfile.TemporaryDirectory() as directory:
            memory_dir = Path(directory)
            database = memory_dir / "memory.sqlite3"
            key = base64.urlsafe_b64encode(bytes(range(32))).decode("ascii").rstrip("=")
            barrier = threading.Barrier(8)

            def save_same_memory(_):
                barrier.wait(timeout=5)
                return memory_store.memoriser(
                    "Souvenir concurrent ORION à conserver.",
                    "Test concurrence",
                    "test",
                    "unittest",
                )

            with patch.object(memory_store, "MEMORY_DIR", memory_dir), \
                 patch.object(memory_store, "DB_PATH", database), \
                 patch.dict(os.environ, {"ORION_DATA_KEY": key}):
                with ThreadPoolExecutor(max_workers=8) as pool:
                    results = list(pool.map(save_same_memory, range(8)))

                self.assertTrue(all(item["status"] == "success" for item in results))
                self.assertEqual(len({item["id"] for item in results}), 1)
                self.assertEqual(sum(not item["updated"] for item in results), 1)
                with sqlite3.connect(database) as db:
                    self.assertEqual(db.execute("SELECT COUNT(*) FROM memories").fetchone()[0], 1)

    def test_explicit_memory_phrase_is_extracted(self):
        from api import OrionHandler
        self.assertEqual(
            OrionHandler._explicit_memory_content(
                "ORION, souviens-toi que mon projet utilise Termux."
            ),
            "mon projet utilise Termux.",
        )


class PlanningAndSecurityTests(unittest.TestCase):
    def test_explicit_request_steps_are_split(self):
        steps = _split_steps("Lire le document puis résumer les idées ensuite vérifier les sources")
        self.assertGreaterEqual(len(steps), 3)

    def test_sensitive_authentication_data_is_detected(self):
        self.assertIsNotNone(_PRIVATE.search("Voici mon mot de passe"))
        self.assertIsNotNone(_PRIVATE.search(_normaliser_securite("Voici ma clé privée")))

    def test_accented_external_actions_require_approval(self):
        self.assertIsNotNone(_SIDE_EFFECT.search(_normaliser_securite("transfère")))

    def test_authenticated_encryption_round_trip(self):
        key = base64.urlsafe_b64encode(bytes(range(32))).decode("ascii").rstrip("=")
        with patch.dict(os.environ, {"ORION_DATA_KEY": key}):
            encrypted = encrypt_text("mémoire ORION", b"unit-test")
            self.assertNotIn("mémoire ORION", encrypted)
            self.assertEqual(decrypt_text(encrypted, b"unit-test"), "mémoire ORION")
            with self.assertRaises(Exception):
                decrypt_text(encrypted, b"wrong-context")

    def test_task_approval_records_permission_but_never_executes(self):
        with tempfile.TemporaryDirectory() as directory:
            database = Path(directory) / "tasks.sqlite3"
            key = base64.urlsafe_b64encode(bytes(range(32))).decode("ascii").rstrip("=")
            with patch.object(task_engine, "DB_PATH", database), patch.dict(os.environ, {"ORION_DATA_KEY": key}):
                planned = task_engine.planifier("Envoie le rapport puis vérifie la réception")
                self.assertEqual(planned["status"], "success")
                plan = planned["plan"]
                self.assertEqual(plan["status"], "awaiting_approval")
                self.assertTrue(any(step["requires_approval"] for step in plan["steps"]))
                denied = task_engine.confirmer(plan["id"], confirmed=False)
                self.assertEqual(denied["status"], "confirmation_required")
                approved = task_engine.confirmer(plan["id"], confirmed=True)
                self.assertEqual(approved["status"], "success")
                self.assertEqual(approved["plan"]["status"], "approved_not_executed")
                self.assertTrue(all(step["execution"] == "not_executed" for step in approved["plan"]["steps"]))


if __name__ == "__main__":
    unittest.main()
