import base64
import json
import tempfile
import unittest
from pathlib import Path

from orion_sync_data_adapter import EncryptedPortableDataAdapter
from orion_sync_crypto import TermuxSyncIdentity, AesGcmInboxCodec
from orion_sync_inbox import SQLiteSyncOutboxStore
from orion_federation import FederatedDevice

class PortableDataAdapterTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name) / "portable-data"
        self.adapter = EncryptedPortableDataAdapter(self.root, b"K" * 32)

    def tearDown(self):
        self.adapter.close()
        self.temp.cleanup()

    def test_import_snapshot_is_encrypted_and_idempotent(self):
        payload = json.dumps({
            "schema_version": 1,
            "memory_facts_tsv": "",
            "portable_memory": [{"title": "Note", "content": "Private fact", "source": "user"}],
            "knowledge": [{"title": "Science", "content": "Verified source text", "source": "https://example.org"}],
            "conversation_history": ["User: Bonjour", "ORION: Réponse"]
        }, ensure_ascii=False).encode()
        self.assertTrue(self.adapter.apply_incoming_batch("peer-a", "batch-a", payload))
        self.assertTrue(self.adapter.apply_incoming_batch("peer-a", "batch-a", payload))
        snapshot = json.loads(self.adapter.snapshot_payload())
        self.assertEqual(1, len(snapshot["portable_memory"]))
        self.assertEqual(1, len(snapshot["knowledge"]))
        self.assertEqual(["User: Bonjour", "ORION: Réponse"], snapshot["conversation_history"])
        for relative in (
            "memory/facts.tsv", "memory/memory.tsv",
            "knowledge/knowledge.tsv", "conversations/history.tsv"
        ):
            raw = (self.root / relative).read_bytes()
            self.assertTrue(raw.startswith(b"OPDATA1"))
            self.assertNotIn(b"Private fact", raw)

    def test_valid_nine_field_structured_memory_journal_is_preserved(self):
        values = ["fact-1", "ORION", "mode", "offline", "ORION works offline",
                  "user", "1700000000000", "0.9", "important"]
        line = "\\t".join(
            base64.urlsafe_b64encode(value.encode()).decode().rstrip("=")
            for value in values
        )
        payload = json.dumps({
            "schema_version": 1, "memory_facts_tsv": line,
            "portable_memory": [], "knowledge": [], "conversation_history": []
        }).encode()
        self.assertTrue(self.adapter.apply_incoming_batch("peer-a", "fact-batch", payload))
        snapshot = json.loads(self.adapter.snapshot_payload())
        self.assertEqual(line, snapshot["memory_facts_tsv"])

    def test_identical_structured_facts_are_deduplicated_but_conflicts_remain(self):
        def row(fact_id, value):
            fields = [fact_id, "ORION", "mode", value, "description", "user",
                      "1700000000000", "0.8", ""]
            return "\\t".join(
                base64.urlsafe_b64encode(field.encode()).decode().rstrip("=")
                for field in fields
            )
        facts = "\\n".join((row("f1", "offline"), row("f2", "offline"), row("f3", "online")))
        payload = json.dumps({
            "schema_version": 1, "memory_facts_tsv": facts,
            "portable_memory": [], "knowledge": [], "conversation_history": []
        }).encode()
        self.assertTrue(self.adapter.apply_incoming_batch("peer-a", "conflict-batch", payload))
        saved = json.loads(self.adapter.snapshot_payload())["memory_facts_tsv"].splitlines()
        self.assertEqual(2, len(saved))

    def test_invalid_memory_journal_is_rejected_before_write(self):
        payload = json.dumps({
            "schema_version": 1, "memory_facts_tsv": "not-a-nine-field-journal",
            "portable_memory": [], "knowledge": [], "conversation_history": []
        }).encode()
        self.assertFalse(self.adapter.apply_incoming_batch("peer-a", "bad-batch", payload))
        self.assertEqual([], json.loads(self.adapter.snapshot_payload())["portable_memory"])

    def test_rejects_oversized_or_malformed_records(self):
        payload = json.dumps({
            "schema_version": 1, "memory_facts_tsv": "",
            "portable_memory": [{"title": "", "content": "x"}],
            "knowledge": [], "conversation_history": []
        }).encode()
        self.assertFalse(self.adapter.apply_incoming_batch("peer-a", "bad-item", payload))

    def test_outbox_snapshot_batch_id_is_stable_for_unchanged_data(self):
        identity = TermuxSyncIdentity.generate()
        peer_identity = TermuxSyncIdentity.generate()
        peer = FederatedDevice("android-peer", "Android",
            peer_identity.signing_public_key, "android-p256-v1",
            peer_identity.agreement_public_key)
        codec = AesGcmInboxCodec(b"O" * 32)
        outbox = SQLiteSyncOutboxStore(
            self.root / "outbox.sqlite", encrypt=codec.encrypt, decrypt=codec.decrypt
        )
        first = self.adapter.enqueue_snapshot(
            identity, "termux-local", "Termux", "termux-p256-v1", peer, outbox
        )
        second = self.adapter.enqueue_snapshot(
            identity, "termux-local", "Termux", "termux-p256-v1", peer, outbox
        )
        self.assertEqual(first, second)
        self.assertEqual(first, outbox.next_pending(peer.device_id)[0])
        outbox.close()

    def test_authenticated_data_file_rejects_tampering(self):
        self.assertTrue(self.adapter.apply_incoming_batch("peer-a", "batch-b", json.dumps({
            "schema_version": 1, "memory_facts_tsv": "",
            "portable_memory": [{"title": "A", "content": "B", "source": None}],
            "knowledge": [], "conversation_history": []
        }).encode()))
        path = self.root / "memory" / "memory.tsv"
        raw = bytearray(path.read_bytes())
        raw[-1] ^= 1
        path.write_bytes(raw)
        with self.assertRaises(Exception):
            self.adapter.snapshot_payload()

if __name__ == "__main__":
    unittest.main()
