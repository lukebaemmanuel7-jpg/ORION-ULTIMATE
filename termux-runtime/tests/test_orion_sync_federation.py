import tempfile
import unittest
from pathlib import Path

from orion_federation import FederatedDevice, SQLitePeerTrustStore


class PersistentPeerTrustStoreTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.path = Path(self.temp.name) / "trusted-peers.db"
        self.store = SQLitePeerTrustStore(self.path)
        self.device = FederatedDevice(
            "peer-001", "Trusted peer", b"ed25519-public-key-test-material-32"
        )

    def tearDown(self):
        self.store.close()
        self.temp.cleanup()

    def test_trust_survives_reopen_and_key_is_pinned(self):
        self.store.trust(self.device)
        self.assertTrue(self.store.is_trusted(
            self.device.device_id, self.device.signing_key_id
        ))
        self.store.close()

        self.store = SQLitePeerTrustStore(self.path)
        restored = self.store.get_trusted_device(
            self.device.device_id, self.device.signing_key_id
        )
        self.assertEqual(self.device, restored)

    def test_revocation_persists_and_unknown_key_is_not_trusted(self):
        self.store.trust(self.device)
        self.assertTrue(self.store.revoke(
            self.device.device_id, self.device.signing_key_id
        ))
        self.assertFalse(self.store.is_trusted(
            self.device.device_id, self.device.signing_key_id
        ))
        self.assertIsNone(self.store.get_trusted_device(
            self.device.device_id, self.device.signing_key_id
        ))

    def test_invalid_device_cannot_be_pinned(self):
        invalid = FederatedDevice("peer", "bad", b"short")
        with self.assertRaises(ValueError):
            self.store.trust(invalid)


if __name__ == "__main__":
    unittest.main()
