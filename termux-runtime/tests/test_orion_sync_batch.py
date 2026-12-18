import tempfile
import unittest
from pathlib import Path

from orion_federation import FederatedDevice
from orion_memory import make_record
from orion_memory_service import OrionMemoryService
from orion_sync_batch import prepare_sync_batch, reconstruct_pending_payload
from orion_sync_journal import SQLiteSyncJournalStore, SyncState


def encrypt(clear, aad):
    return 1, b"TEST:" + clear[::-1] + b":" + aad


def decrypt(cipher, aad, version):
    if version != 1 or not cipher.startswith(b"TEST:") or not cipher.endswith(b":" + aad):
        raise ValueError("test authentication failure")
    return cipher[5:-len(aad)-1][::-1]


class Trust:
    def __init__(self, peer):
        self.peer = peer
    def is_trusted(self, device_id, key_id):
        return device_id == self.peer.device_id and key_id == self.peer.signing_key_id


class SyncBatchTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.memory = OrionMemoryService(self.root / "memory")
        self.journal = SQLiteSyncJournalStore(
            self.root / "journal.db", encrypt=encrypt, decrypt=decrypt
        )
        self.peer = FederatedDevice("device-peer-001", "Trusted peer", b"public-peer-key")
        self.trust = Trust(self.peer)
        record = make_record(
            "KNOWLEDGE", "web_research", "ORION sync",
            "A selected knowledge item.", source="https://example.invalid/",
            tags=("selected",), now_epoch_ms=1000,
        )
        self.assertTrue(self.memory.repository.upsert(record))
        self.record = record

    def tearDown(self):
        self.journal.close()
        self.temp.cleanup()

    def prepare(self, **overrides):
        args = dict(
            peer_device_id=self.peer.device_id,
            peer_key_id=self.peer.signing_key_id,
            local_device_id="device-local-001",
            requested_domains={"KNOWLEDGE"},
            approved_domains={"KNOWLEDGE"},
            consent_approved_at=100,
            consent_expires_at=200,
            now=150,
        )
        args.update(overrides)
        return prepare_sync_batch(self.memory, self.journal, self.trust, **args)

    def test_prepares_encrypted_outbox_metadata_and_reconstructs_payload(self):
        prepared = self.prepare()
        self.assertEqual("PENDING", prepared.entry.state.value)
        self.assertEqual((self.record.id,), prepared.entry.item_ids)
        self.assertLessEqual(len(prepared.payload), 4 * 1024 * 1024)
        self.assertEqual(prepared.payload, reconstruct_pending_payload(
            self.memory, self.journal, prepared.entry.entry_id
        ))
        self.assertEqual(1, self.journal.count())


    def test_acknowledged_items_do_not_starve_later_records(self):
        for index in range(1, 65):
            record = make_record(
                "KNOWLEDGE", "web_research", f"ORION sync item {index}",
                f"Distinct knowledge payload {index}.",
                now_epoch_ms=1000 + index,
            )
            self.assertTrue(self.memory.repository.upsert(record))

        first = self.prepare()
        self.assertEqual(64, len(first.entry.item_ids))
        self.assertTrue(self.journal.transition(
            first.entry.entry_id, expected_states=(SyncState.PENDING,),
            new_state=SyncState.IN_FLIGHT, now=150,
        ))
        self.assertTrue(self.journal.transition(
            first.entry.entry_id, expected_states=(SyncState.IN_FLIGHT,),
            new_state=SyncState.ACKNOWLEDGED, now=151,
        ))

        second = self.prepare(batch_index=1)
        self.assertEqual(1, len(second.entry.item_ids))
        self.assertTrue(set(first.entry.item_ids).isdisjoint(second.entry.item_ids))

    def test_batch_selection_scans_records_beyond_the_old_ten_thousand_cap(self):
        records = [
            make_record(
                "KNOWLEDGE", "web_research", f"Large store item {index}",
                f"Distinct content {index}.", now_epoch_ms=index + 1,
            )
            for index in range(10_001)
        ]

        class LargeRepository:
            def __init__(self, values):
                self.values = values
                self.by_id = {record.id: record for record in values}

            def iter_records(self, domains):
                for record in self.values:
                    if record.domain in domains:
                        yield record

            def get(self, record_id):
                return self.by_id.get(record_id)

        class MemoryFacade:
            pass

        memory = MemoryFacade()
        memory.repository = LargeRepository(records)
        prepared = prepare_sync_batch(
            memory, self.journal, self.trust,
            peer_device_id=self.peer.device_id,
            peer_key_id=self.peer.signing_key_id,
            local_device_id="device-local-001",
            requested_domains={"KNOWLEDGE"},
            approved_domains={"KNOWLEDGE"},
            consent_approved_at=100,
            consent_expires_at=200,
            now=150,
        )
        self.assertEqual(64, len(prepared.entry.item_ids))
        self.assertIn(records[0].id, prepared.entry.item_ids)
        self.assertNotIn(records[-1].id, prepared.entry.item_ids)

    def test_all_acknowledged_records_do_not_create_duplicate_batch(self):
        prepared = self.prepare()
        self.assertTrue(self.journal.transition(
            prepared.entry.entry_id, expected_states=(SyncState.PENDING,),
            new_state=SyncState.IN_FLIGHT, now=150,
        ))
        self.assertTrue(self.journal.transition(
            prepared.entry.entry_id, expected_states=(SyncState.IN_FLIGHT,),
            new_state=SyncState.ACKNOWLEDGED, now=151,
        ))
        with self.assertRaisesRegex(ValueError, "Aucun nouvel"):
            self.prepare(batch_index=1)

    def test_prevents_duplicate_items_in_unacknowledged_batches(self):
        self.prepare()
        # Existing immutable batches are excluded; a second batch must not
        # duplicate their records or let them block later eligible records.
        with self.assertRaisesRegex(ValueError, "Aucun nouvel"):
            self.prepare(batch_index=1)

    def test_rejects_untrusted_peer_or_expired_consent(self):
        with self.assertRaises(PermissionError):
            self.prepare(peer_key_id="0" * 64)
        with self.assertRaises(PermissionError):
            self.prepare(now=201)

    def test_personal_and_conversation_domains_are_never_exported(self):
        with self.assertRaises(PermissionError):
            self.prepare(requested_domains={"PERSONAL"}, approved_domains={"PERSONAL"})
        with self.assertRaises(PermissionError):
            self.prepare(requested_domains={"CONVERSATION"}, approved_domains={"CONVERSATION"})

    def test_reconstruction_fails_if_source_record_was_deleted(self):
        prepared = self.prepare()
        self.assertTrue(self.memory.repository.delete(self.record.id))
        with self.assertRaises(ValueError):
            reconstruct_pending_payload(self.memory, self.journal, prepared.entry.entry_id)

    def test_no_records_means_no_empty_batch(self):
        self.assertTrue(self.memory.repository.delete(self.record.id))
        with self.assertRaisesRegex(ValueError, "Aucun"):
            self.prepare()
        self.assertEqual(0, self.journal.count())


if __name__ == "__main__":
    unittest.main()
