import hashlib
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from orion_memory import (
    PortableMemoryRepository, decode_record, encode_record, make_record
)


class PortableMemoryCodecTests(unittest.TestCase):
    def test_binary_round_trip_preserves_unicode_and_tags(self):
        record = make_record(
            "KNOWLEDGE", "science", "Photosynthèse", "La lumière nourrit les plantes.",
            tags={"biologie", "énergie"}, now_epoch_ms=123
        )
        self.assertEqual(record, decode_record(encode_record(record)))

    def test_checksum_tampering_is_rejected(self):
        record = make_record("TASK", "todo", "Task", "Content", now_epoch_ms=1)
        encoded = bytearray(encode_record(record))
        encoded[-1] ^= 0x01
        with self.assertRaises(ValueError):
            decode_record(bytes(encoded))

    def test_identity_is_domain_scoped(self):
        personal = make_record("PERSONAL", "profile", "A", "Same", now_epoch_ms=1)
        knowledge = make_record("KNOWLEDGE", "profile", "A", "Same", now_epoch_ms=1)
        self.assertNotEqual(personal.id, knowledge.id)
        self.assertEqual(personal.fingerprint, knowledge.fingerprint)


class PortableMemoryRepositoryTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.repository = PortableMemoryRepository(self.root)

    def tearDown(self):
        self.temp.cleanup()

    def test_data_tree_and_lock_use_private_permissions(self):
        import os
        self.assertEqual(0o700, (self.root / "data").stat().st_mode & 0o777)
        self.assertEqual(0o700, (self.root / ".orion-staging").stat().st_mode & 0o777)
        self.repository.count()
        self.assertEqual(0o600, (self.root / ".orion-staging" / ".root.lock").stat().st_mode & 0o777)

    def test_repository_rejects_symlink_root(self):
        link = self.root.parent / (self.root.name + "-link")
        try:
            link.symlink_to(self.root, target_is_directory=True)
            with self.assertRaises(ValueError):
                PortableMemoryRepository(link)
        finally:
            if link.is_symlink():
                link.unlink()

    def test_records_persist_across_instances(self):
        record = make_record("KNOWLEDGE", "science", "Plants", "Photosynthesis", now_epoch_ms=2)
        self.assertTrue(self.repository.upsert(record))
        reopened = PortableMemoryRepository(self.root)
        self.assertEqual(record, reopened.get(record.id))
        self.assertEqual(1, reopened.count("KNOWLEDGE"))

    def test_domains_are_isolated(self):
        a = make_record("PERSONAL", "profile", "A", "Same", now_epoch_ms=1)
        b = make_record("KNOWLEDGE", "profile", "A", "Same", now_epoch_ms=1)
        self.assertTrue(self.repository.upsert(a))
        self.assertTrue(self.repository.upsert(b))
        self.assertEqual(1, self.repository.count("PERSONAL"))
        self.assertEqual(1, self.repository.count("KNOWLEDGE"))

    def test_delete_is_exact_and_persistent(self):
        record = make_record("TASK", "todo", "Task", "Do this", now_epoch_ms=3)
        self.assertTrue(self.repository.upsert(record))
        self.assertTrue(self.repository.delete(record.id))
        self.assertIsNone(PortableMemoryRepository(self.root).get(record.id))
        self.assertFalse(self.repository.delete(record.id))

    def test_duplicate_fingerprint_is_rejected(self):
        first = make_record("KNOWLEDGE", "science", "Plants", "Photosynthesis", now_epoch_ms=2)
        second = make_record("KNOWLEDGE", "science", "plants", "photosynthesis", now_epoch_ms=3)
        self.assertEqual(first.fingerprint, second.fingerprint)
        self.assertTrue(self.repository.upsert(first))
        self.assertFalse(self.repository.upsert(second))


if __name__ == "__main__":
    unittest.main()
