import base64
import json
import tempfile
import unittest
from pathlib import Path

from orion_federation import FederatedDevice
from orion_memory import encode_record, make_record
from orion_memory_service import OrionMemoryService
from orion_sync_protocol import VerifiedSyncMessage
from orion_sync_apply import apply_verified_sync_message


class SyncApplyTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.memory = OrionMemoryService(Path(self.temp.name) / "memory")
        self.sender = FederatedDevice("device-sender-001", "Sender", b"sender-public")
        self.recipient = "device-local-001"
        record = make_record(
            "KNOWLEDGE", "web_research", "Imported knowledge",
            "An explicitly approved remote fact.",
            source="https://example.invalid/", tags=("remote",),
            now_epoch_ms=1000,
        )
        item = {
            "id": record.id, "domain": record.domain,
            "fingerprint": record.fingerprint,
            "ormem_base64": base64.b64encode(encode_record(record)).decode("ascii"),
        }
        envelope = {
            "format": "ORION-SYNC-BATCH", "version": 1,
            "batch_id": "batch-" + "c" * 32,
            "peer_device_id": self.recipient, "batch_index": 0,
            "records": [item],
        }
        payload = json.dumps(envelope, sort_keys=True, separators=(",", ":")).encode()
        self.message = VerifiedSyncMessage(
            sender=self.sender, recipient_device_id=self.recipient,
            session_id="0123456789abcdef", sequence=0, payload=payload,
        )
        self.record = record

    def tearDown(self):
        self.temp.cleanup()

    def test_requires_explicit_approval_before_any_import(self):
        result = apply_verified_sync_message(
            self.memory, self.message, explicitly_approved=False
        )
        self.assertEqual("APPROVAL_REQUIRED", result.status)
        self.assertEqual(0, self.memory.count("KNOWLEDGE"))

    def test_imports_new_record_then_reports_identical_on_repeat(self):
        first = apply_verified_sync_message(
            self.memory, self.message, explicitly_approved=True
        )
        self.assertEqual("APPLIED", first.status)
        self.assertEqual((self.record.id,), first.imported_ids)
        second = apply_verified_sync_message(
            self.memory, self.message, explicitly_approved=True
        )
        self.assertEqual("APPLIED", second.status)
        self.assertEqual((self.record.id,), second.identical_ids)
        self.assertEqual(1, self.memory.count("KNOWLEDGE"))


    def test_metadata_difference_is_conflict_not_silent_overwrite(self):
        local = make_record(
            "KNOWLEDGE", "web_research", "Imported knowledge",
            "An explicitly approved remote fact.",
            source="local-source", tags=("local",), importance=70,
            now_epoch_ms=2000,
        )
        self.assertEqual(local.id, self.record.id)
        self.memory.repository.upsert(local)

        result = apply_verified_sync_message(
            self.memory, self.message, explicitly_approved=True
        )
        self.assertEqual("CONFLICT_REVIEW_REQUIRED", result.status)
        self.assertEqual((self.record.id,), result.conflict_ids)
        self.assertEqual("METADATA_CONFLICT", result.conflict_details[0].kind)
        self.assertIn("source", result.conflict_details[0].differing_metadata)
        self.assertEqual(local, self.memory.repository.get(local.id))

    def test_same_id_with_changed_content_is_conflict(self):
        local = make_record(
            "KNOWLEDGE", "web_research", "Imported knowledge",
            "A locally edited fact.",
            source="local", now_epoch_ms=2000,
        )
        # Same ID is forced to model a conflicting/corrupt legacy record;
        # the importer must fail closed even if normal IDs are content-derived.
        from dataclasses import replace
        local = replace(local, id=self.record.id)
        self.memory.repository.upsert(local)

        result = apply_verified_sync_message(
            self.memory, self.message, explicitly_approved=True
        )
        self.assertEqual("CONFLICT_REVIEW_REQUIRED", result.status)
        self.assertEqual("CONTENT_CONFLICT", result.conflict_details[0].kind)
        self.assertEqual(local, self.memory.repository.get(local.id))

    def test_existing_same_fingerprint_under_other_id_is_conflict(self):
        from dataclasses import replace
        local = replace(self.record, id="f" * 32)
        self.memory.repository.upsert(local)

        result = apply_verified_sync_message(
            self.memory, self.message, explicitly_approved=True
        )
        self.assertEqual("CONFLICT_REVIEW_REQUIRED", result.status)
        self.assertEqual("FINGERPRINT_IDENTITY_CONFLICT", result.conflict_details[0].kind)
        self.assertEqual(local, self.memory.repository.get(local.id))

    def test_rejects_unverified_message_type(self):
        with self.assertRaises(ValueError):
            apply_verified_sync_message(
                self.memory, object(), explicitly_approved=True
            )


    def test_interrupted_record_write_can_be_retried_without_duplicate_import(self):
        original_upsert = self.memory.repository.upsert
        attempts = {"count": 0}

        def fail_once(record):
            attempts["count"] += 1
            if attempts["count"] == 1:
                raise OSError("simulated interruption before durable write")
            return original_upsert(record)

        self.memory.repository.upsert = fail_once
        first = apply_verified_sync_message(
            self.memory, self.message, explicitly_approved=True
        )
        self.assertEqual("FAILED", first.status)
        self.assertEqual(0, self.memory.count("KNOWLEDGE"))

        self.memory.repository.upsert = original_upsert
        resumed = apply_verified_sync_message(
            self.memory, self.message, explicitly_approved=True
        )
        self.assertEqual("APPLIED", resumed.status)
        self.assertEqual((self.record.id,), resumed.imported_ids)
        repeated = apply_verified_sync_message(
            self.memory, self.message, explicitly_approved=True
        )
        self.assertEqual("APPLIED", repeated.status)
        self.assertEqual((self.record.id,), repeated.identical_ids)
        self.assertEqual(1, self.memory.count("KNOWLEDGE"))

    def test_import_exception_does_not_report_applied(self):
        self.memory.repository.upsert = lambda _record: False
        result = apply_verified_sync_message(
            self.memory, self.message, explicitly_approved=True
        )
        self.assertEqual("FAILED", result.status)
        self.assertEqual((), result.imported_ids)
        self.assertEqual((self.record.id,), result.failed_ids)

if __name__ == "__main__":
    unittest.main()
