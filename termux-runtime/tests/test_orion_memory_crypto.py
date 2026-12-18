import os
import sqlite3
import tempfile
import unittest
import json
from unittest.mock import patch
from pathlib import Path

from orion_memory import PortableMemoryRepository, make_record
from orion_memory_crypto import ARCHIVE_MAGIC, MAGIC, OrionMemoryEncryption


class OrionMemoryEncryptionTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.crypto = OrionMemoryEncryption(self.root / "data" / "security" / "memory-keyring.json")
        self.crypto.initialize("correct horse battery staple")

    def tearDown(self):
        self.crypto.lock()
        self.temp.cleanup()

    def test_authenticated_envelope_round_trip_and_tamper_rejection(self):
        plaintext = b"confidential ORION memory"
        encrypted = self.crypto.encrypt_blob(plaintext)
        self.assertTrue(encrypted.startswith(MAGIC))
        self.assertNotIn(plaintext, encrypted)
        self.assertEqual(plaintext, self.crypto.decrypt_blob(encrypted))
        damaged = encrypted[:-1] + bytes([encrypted[-1] ^ 1])
        with self.assertRaisesRegex(ValueError, "Authentification"):
            self.crypto.decrypt_blob(damaged)

    def test_keyring_rejects_broadened_file_permissions(self):
        keyring_path = self.crypto.keyring.path
        os.chmod(keyring_path, 0o644)
        with self.assertRaises(PermissionError):
            OrionMemoryEncryption(keyring_path)

    def test_wrong_passphrase_cannot_unlock(self):
        self.crypto.lock()
        with self.assertRaisesRegex(ValueError, "incorrecte"):
            self.crypto.unlock("wrong passphrase value")
        self.assertFalse(self.crypto.unlocked)

    def test_rotation_keeps_previous_records_readable(self):
        plaintext = b"before rotation"
        first = self.crypto.encrypt_blob(plaintext)
        self.assertEqual(2, self.crypto.rotate())
        second = self.crypto.encrypt_blob(b"after rotation")
        self.assertEqual(plaintext, self.crypto.decrypt_blob(first))
        self.assertEqual(b"after rotation", self.crypto.decrypt_blob(second))

    def test_migration_is_restartable_and_recovery_backup_is_encrypted(self):
        plain = PortableMemoryRepository(self.root)
        record = make_record(
            "PERSONAL", "preference", "Language", "French is preferred",
            now_epoch_ms=123
        )
        self.assertTrue(plain.upsert(record))
        report = self.crypto.migrate_plaintext_records(plain)
        self.assertEqual(1, report["migrated"])
        target = self.root / "data" / "memory" / "personal" / (record.id + ".ormem")
        stored = target.read_bytes()
        self.assertTrue(stored.startswith(MAGIC))
        self.assertNotIn(b"French is preferred", stored)
        backup = self.root / report["backup_directory"] / "data" / "memory" / "personal" / (record.id + ".ormem.backup.enc")
        self.assertTrue(backup.read_bytes().startswith(MAGIC))
        self.assertNotIn(b"French is preferred", backup.read_bytes())
        encrypted_repository = self.crypto.repository(self.root)
        self.assertEqual(record, encrypted_repository.get(record.id))
        self.assertTrue(self.crypto.encryption_report(encrypted_repository)["fully_encrypted"])
        resumed = self.crypto.migrate_plaintext_records(plain)
        self.assertEqual(0, resumed["migrated"])
        self.assertEqual(1, resumed["already_encrypted"])

    def test_migration_recovers_after_interruption(self):
        plain = PortableMemoryRepository(self.root)

        records = [
            make_record(
                "PERSONAL", "preference", f"Item {i}", f"secret {i}",
                now_epoch_ms=101 + i
            )
            for i in range(2)
        ]

        for record in records:
            plain.upsert(record)

        original_write = OrionMemoryEncryption._atomic_private_write
        encrypted_targets = []

        def fail_after_first_encryption(path, payload):
            original_write(path, payload)
            if path.name.endswith(".ormem") and not path.name.endswith(".backup.enc"):
                if path.parent.name == "personal":
                    encrypted_targets.append(path)
                    if len(encrypted_targets) == 1:
                        raise RuntimeError("Interruption simulée")

        with patch.object(
            OrionMemoryEncryption,
            "_atomic_private_write",
            new=staticmethod(fail_after_first_encryption),
        ):
            with self.assertRaisesRegex(RuntimeError, "Interruption simulée"):
                self.crypto.migrate_plaintext_records(plain)

        directory = self.root / "data/memory/personal"
        states = {
            path: path.read_bytes().startswith(MAGIC)
            for path in directory.glob("*.ormem")
        }
        self.assertEqual(1, sum(states.values()))
        self.assertEqual(1, len(states) - sum(states.values()))

        report = self.crypto.migrate_plaintext_records(plain)

        self.assertEqual(1, report["migrated"])
        self.assertEqual(1, report["already_encrypted"])

        encrypted_repository = self.crypto.repository(self.root)
        for record in records:
            self.assertEqual(record, encrypted_repository.get(record.id))

        self.assertTrue(
            self.crypto.encryption_report(encrypted_repository)["fully_encrypted"]
        )

    def test_encrypted_repository_writes_ciphertext_only(self):
        repository = self.crypto.repository(self.root)
        record = make_record("KNOWLEDGE", "science", "Secret", "hidden text", now_epoch_ms=4)
        self.assertTrue(repository.upsert(record))
        path = self.root / "data" / "knowledge" / "knowledge" / (record.id + ".ormem")
        raw = path.read_bytes()
        self.assertTrue(raw.startswith(MAGIC))
        self.assertNotIn(b"hidden text", raw)
        self.assertEqual(record, self.crypto.repository(self.root).get(record.id))

    def test_encrypted_backup_restores_missing_records_without_overwriting(self):
        repository = self.crypto.repository(self.root)
        record = make_record("TASK", "todo", "Backup item", "restore me", now_epoch_ms=9)
        self.assertTrue(repository.upsert(record))
        legacy = self.root / "data" / "history.json"
        legacy.write_text('[{"utilisateur":"old question"}]', encoding="utf-8")
        backup = self.crypto.create_backup(repository)
        backup_path = self.root / backup["backup_directory"] / "data" / "tasks" / "task" / (record.id + ".ormem.backup.enc")
        legacy_backup = self.root / backup["backup_directory"] / "data" / "history.json.legacy.enc"
        self.assertTrue(legacy_backup.read_bytes().startswith(ARCHIVE_MAGIC))
        self.assertNotIn(b"old question", legacy_backup.read_bytes())
        self.assertTrue(backup_path.read_bytes().startswith(MAGIC))
        self.assertNotIn(b"restore me", backup_path.read_bytes())
        self.assertTrue(repository.delete(record.id))
        legacy.unlink()
        restored = self.crypto.restore_backup(repository, backup["backup_directory"])
        self.assertEqual(1, restored["restored"])
        self.assertEqual(1, restored["legacy_restored"])
        self.assertIn("old question", legacy.read_text(encoding="utf-8"))
        self.assertEqual(record, repository.get(record.id))
        repeated = self.crypto.restore_backup(repository, backup["backup_directory"])
        self.assertEqual(1, repeated["already_present"])
        self.assertEqual(0, repeated["conflicts"])

    def test_backup_remains_restorable_after_key_rotation(self):
        repository = self.crypto.repository(self.root)
        record = make_record("TASK", "todo", "Rotated backup", "preserve across key versions", now_epoch_ms=10)
        repository.upsert(record)
        backup = self.crypto.create_backup(repository)
        rotation = self.crypto.rotate_and_reencrypt(repository)
        self.assertEqual(2, rotation["key_version"])
        self.assertEqual(1, rotation["records_reencrypted"])
        stored = (self.root / "data" / "tasks" / "task" / (record.id + ".ormem")).read_bytes()
        self.assertEqual(2, int.from_bytes(stored[len(MAGIC):len(MAGIC) + 4], "big"))
        repository.delete(record.id)
        restored = self.crypto.restore_backup(repository, backup["backup_directory"])
        self.assertEqual(1, restored["restored"])
        self.assertEqual(record, repository.get(record.id))

    def test_incomplete_backup_manifest_is_not_restorable(self):
        repository = self.crypto.repository(self.root)
        record = make_record("TASK", "todo", "Partial backup", "do not restore", now_epoch_ms=12)
        repository.upsert(record)
        backup = self.crypto.create_backup(repository)
        repository.delete(record.id)
        manifest_path = self.root / backup["backup_directory"] / "manifest.json"
        import json
        manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
        manifest["state"] = "in_progress"
        manifest_path.write_text(json.dumps(manifest), encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "incomplète"):
            self.crypto.restore_backup(repository, backup["backup_directory"])
        self.assertIsNone(repository.get(record.id))

    def test_tampered_backup_is_rejected_without_creating_record(self):
        repository = self.crypto.repository(self.root)
        record = make_record("TASK", "todo", "Tamper check", "must not restore", now_epoch_ms=11)
        repository.upsert(record)
        backup = self.crypto.create_backup(repository)
        repository.delete(record.id)
        backup_path = (
            self.root / backup["backup_directory"] / "data" / "tasks" / "task" /
            (record.id + ".ormem.backup.enc")
        )
        damaged = bytearray(backup_path.read_bytes())
        damaged[-1] ^= 0x01
        backup_path.write_bytes(damaged)
        with self.assertRaisesRegex(ValueError, "Authentification"):
            self.crypto.restore_backup(repository, backup["backup_directory"])
        self.assertIsNone(repository.get(record.id))

    def test_sqlite_backup_includes_committed_wal_transactions(self):
        database = self.root / "data" / "knowledge" / "orion_knowledge.db"
        database.parent.mkdir(parents=True, exist_ok=True)
        connection = sqlite3.connect(database)
        try:
            connection.execute("PRAGMA journal_mode=WAL")
            connection.execute("CREATE TABLE notes (value TEXT NOT NULL)")
            connection.execute("INSERT INTO notes(value) VALUES (?)", ("committed-in-wal",))
            connection.commit()
            repository = self.crypto.repository(self.root)
            backup = self.crypto.create_backup(repository)
        finally:
            connection.close()

        database.unlink()
        for suffix in ("-wal", "-shm"):
            sidecar = Path(str(database) + suffix)
            if sidecar.exists():
                sidecar.unlink()
        restored = self.crypto.restore_backup(repository, backup["backup_directory"])
        self.assertEqual(1, restored["legacy_restored"])
        check = sqlite3.connect(database)
        try:
            row = check.execute("SELECT value FROM notes").fetchone()
            self.assertEqual(("committed-in-wal",), row)
        finally:
            check.close()

    def test_encryption_report_bounds_oversized_record_reads(self):
        repository = self.crypto.repository(self.root)
        directory = repository.root / "data" / "memory" / "personal"
        directory.mkdir(parents=True, exist_ok=True)
        oversized = directory / ("a" * 32 + ".ormem")
        oversized.write_bytes(b"x" * (64 * 1024 + 1))

        report = self.crypto.encryption_report(repository)
        self.assertEqual(1, report["invalid_records"])
        self.assertFalse(report["fully_encrypted"])

    def test_legacy_plaintext_sources_keep_full_encryption_flag_false(self):
        repository = self.crypto.repository(self.root)
        legacy = self.root / "data" / "history.json"
        legacy.parent.mkdir(parents=True, exist_ok=True)
        legacy.write_text('[{"utilisateur":"private"}]', encoding="utf-8")
        report = self.crypto.encryption_report(repository)
        self.assertFalse(report["fully_encrypted"])
        self.assertIn("data/history.json", report["legacy_plaintext_sources"])


if __name__ == "__main__":
    unittest.main()
