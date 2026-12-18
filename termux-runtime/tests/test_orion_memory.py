import base64
import hashlib
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from orion_memory import (
    MemoryRecord, PortableMemoryRepository, decode_record, encode_record, make_record
)


class PortableMemoryCodecTests(unittest.TestCase):
    def test_binary_round_trip_preserves_unicode_and_tags(self):
        record = make_record(
            "KNOWLEDGE", "science", "Photosynthèse", "La lumière nourrit les plantes.",
            tags={"biologie", "énergie"}, now_epoch_ms=123
        )
        self.assertEqual(record, decode_record(encode_record(record)))

    def test_shared_kotlin_python_v1_binary_vector(self):
        fixture = (Path(__file__).resolve().parents[2] /
                   "orion-core/src/test/resources/portable-memory-v1-basic.hex")
        expected = bytes.fromhex(fixture.read_text(encoding="ascii").strip())
        record = MemoryRecord(
            id="0123456789abcdef0123456789abcdef", domain="KNOWLEDGE",
            category="science", subject="Solar system", content="Two words",
            source="test", tags=("alpha", "énergie"), created_at_ms=1,
            updated_at_ms=2, importance=70, fingerprint="a" * 64,
        )
        self.assertEqual(expected, encode_record(record))
        self.assertEqual(record, decode_record(expected))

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

    def test_whitespace_normalization_matches_kotlin_contract(self):
        spaced = make_record("KNOWLEDGE", "science", "Solar system", "Two words", now_epoch_ms=1)
        tabbed = make_record("KNOWLEDGE", "science", "Solar\tsystem", "Two\nwords", now_epoch_ms=1)
        self.assertEqual(spaced.fingerprint, tabbed.fingerprint)
        self.assertEqual(spaced.id, tabbed.id)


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

    def test_repository_rejects_forged_semantic_identity(self):
        from dataclasses import replace
        record = make_record("KNOWLEDGE", "science", "Plants", "Photosynthesis", now_epoch_ms=2)
        forged = replace(record, fingerprint="a" * 64, id="b" * 32)
        self.assertFalse(self.repository.upsert(forged))

    def test_repository_detects_rechecksummed_semantic_identity_tampering(self):
        from dataclasses import replace
        record = make_record("KNOWLEDGE", "science", "Plants", "Photosynthesis", now_epoch_ms=2)
        self.assertTrue(self.repository.upsert(record))
        forged = replace(record, content="Altered content")
        target = self.root / "data" / "knowledge" / "knowledge" / (record.id + ".ormem")
        target.write_bytes(encode_record(forged))
        with self.assertRaisesRegex(ValueError, "semantic identity"):
            self.repository.get(record.id)

    def test_duplicate_fingerprint_is_rejected(self):
        first = make_record("KNOWLEDGE", "science", "Plants", "Photosynthesis", now_epoch_ms=2)
        second = make_record("KNOWLEDGE", "science", "plants", "photosynthesis", now_epoch_ms=3)
        self.assertEqual(first.fingerprint, second.fingerprint)
        self.assertTrue(self.repository.upsert(first))
        self.assertFalse(self.repository.upsert(second))


    def test_interrupted_temporary_write_does_not_replace_committed_record(self):
        record = make_record("KNOWLEDGE", "science", "Plants", "Committed content", now_epoch_ms=2)
        self.assertTrue(self.repository.upsert(record))
        target = self.root / "data" / "knowledge" / "knowledge" / (record.id + ".ormem")
        (target.parent / ".orion-memory-interrupted.tmp").write_bytes(b"partial")
        reopened = PortableMemoryRepository(self.root)
        self.assertEqual(record, reopened.get(record.id))


    def test_real_subprocess_crash_before_atomic_replace_preserves_previous_record(self):
        import orion_memory
        record = make_record("KNOWLEDGE", "recovery", "Crash boundary", "Committed value", now_epoch_ms=2)
        self.assertTrue(self.repository.upsert(record))
        encoded = base64.b64encode(encode_record(record)).decode("ascii")
        module_root = str(Path(__file__).resolve().parents[1])
        child = r"""
import base64, os, sys
import orion_memory
from orion_memory import PortableMemoryRepository, decode_record
root, payload = sys.argv[1], sys.argv[2]
repo = PortableMemoryRepository(root)
committed = decode_record(base64.b64decode(payload))
orion_memory.os.replace = lambda *_args, **_kwargs: os._exit(77)
repo.upsert(committed)
os._exit(78)
"""
        env = os.environ.copy()
        env["PYTHONPATH"] = module_root + os.pathsep + env.get("PYTHONPATH", "")
        result = subprocess.run(
            [sys.executable, "-c", child, str(self.root), encoded],
            env=env, stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=10,
        )
        self.assertEqual(77, result.returncode, result.stderr.decode("utf-8", "replace"))
        recovered = PortableMemoryRepository(self.root).get(record.id)
        self.assertEqual("Committed value", recovered.content)

    def test_oversized_record_is_rejected_before_unbounded_read(self):
        record = make_record("KNOWLEDGE", "science", "Plants", "Content", now_epoch_ms=2)
        self.assertTrue(self.repository.upsert(record))
        target = self.root / "data" / "knowledge" / "knowledge" / (record.id + ".ormem")
        target.write_bytes(b"x" * (64 * 1024 + 1))
        with self.assertRaisesRegex(ValueError, "invalid record size"):
            self.repository.get(record.id)

    def test_file_lock_serializes_distinct_repository_instances_in_one_process(self):
        import threading
        import time
        other = PortableMemoryRepository(self.root)
        entered = threading.Event()
        release = threading.Event()
        acquired = threading.Event()

        def hold_first():
            with self.repository._locked():
                entered.set()
                release.wait(2)

        def acquire_second():
            with other._locked():
                acquired.set()

        first = threading.Thread(target=hold_first)
        second = threading.Thread(target=acquire_second)
        first.start()
        self.assertTrue(entered.wait(1))
        second.start()
        time.sleep(0.1)
        self.assertFalse(acquired.is_set())
        release.set()
        first.join(2)
        second.join(2)
        self.assertTrue(acquired.is_set())


    def test_file_lock_serializes_independent_processes(self):
        import time
        module_root = str(Path(__file__).resolve().parents[1])
        marker = self.root / "lock-acquired"
        child = r"""
import pathlib, sys
from orion_memory import PortableMemoryRepository
root, marker = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2])
repo = PortableMemoryRepository(root)
with repo._locked():
    marker.write_text("acquired", encoding="ascii")
"""
        env = os.environ.copy()
        env["PYTHONPATH"] = module_root + os.pathsep + env.get("PYTHONPATH", "")
        with self.repository._locked():
            process = subprocess.Popen(
                [sys.executable, "-c", child, str(self.root), str(marker)],
                env=env, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
            )
            time.sleep(0.2)
            self.assertFalse(marker.exists(), "A second process bypassed the shared root lock.")
        stdout, stderr = process.communicate(timeout=5)
        self.assertEqual(0, process.returncode, stderr.decode("utf-8", "replace"))
        self.assertEqual("acquired", marker.read_text(encoding="ascii"))

    def test_integrity_recovery_quarantines_corrupt_bytes_without_deleting_them(self):
        good = make_record("KNOWLEDGE", "science", "Good", "Still readable", now_epoch_ms=2)
        bad = make_record("KNOWLEDGE", "science", "Bad", "Preserve these bytes", now_epoch_ms=3)
        self.assertTrue(self.repository.upsert(good))
        self.assertTrue(self.repository.upsert(bad))
        bad_path = self.root / "data" / "knowledge" / "knowledge" / (bad.id + ".ormem")
        original = bad_path.read_bytes()
        bad_path.write_bytes(original[:-1] + bytes([original[-1] ^ 0x01]))
        report = self.repository.inspect_integrity()
        self.assertEqual(1, report["valid_records"])
        self.assertEqual(1, report["corrupt_records"])
        recovery = self.repository.recover_corrupt_records()
        self.assertEqual(1, len(recovery["quarantined"]))
        self.assertEqual([], recovery["skipped"])
        quarantine_file = self.root / "data" / "security" / "quarantine" / recovery["quarantined"][0]["file"]
        self.assertEqual(original[:-1] + bytes([original[-1] ^ 0x01]), quarantine_file.read_bytes())
        self.assertEqual(good, self.repository.get(good.id))
        self.assertEqual(1, self.repository.count("KNOWLEDGE"))

if __name__ == "__main__":
    unittest.main()