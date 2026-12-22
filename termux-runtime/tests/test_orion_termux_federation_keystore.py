import os
import stat
import tempfile
import unittest
from pathlib import Path

from orion_federation import FederatedDevice
from orion_key_provider_contract import KeyAlgorithm, KeyPurpose, KeyReference
from orion_sync_ecdsa import EcdsaP256SyncVerifier
from orion_termux_federation_keystore import MAGIC, TermuxFederationIdentityService, TermuxFederationKeyStore
from orion_termux_key_provider_adapter import TermuxFederationKeyProviderAdapter


class TermuxFederationKeyStoreTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.directory = Path(self.temp.name) / "private-keys"
        self.directory.mkdir(mode=0o700)
        os.chmod(self.directory, 0o700)
        self.store = TermuxFederationKeyStore(self.directory)

    def tearDown(self):
        self.temp.cleanup()

    def test_identity_signing_and_ecdH_keys_persist_encrypted_at_rest(self):
        identity = self.store.create_or_load_identity("termux-node-001", "Termux")
        self.assertTrue(identity.valid())
        self.assertEqual(2, identity.protocol_version)
        message = b"ORION Termux ECDSA test"
        signature = self.store.sign(identity.device_id, message)
        self.assertEqual(64, len(signature))
        self.assertTrue(EcdsaP256SyncVerifier()(identity, message, signature))
        self.assertFalse(EcdsaP256SyncVerifier()(identity, message + b"!", signature))

        encrypted_files = list(self.directory.glob("federation-*.enc"))
        self.assertEqual(2, len(encrypted_files))
        for path in encrypted_files:
            raw = path.read_bytes()
            self.assertTrue(raw.startswith(MAGIC))
            self.assertEqual(0o600, stat.S_IMODE(path.stat().st_mode))
            self.assertNotIn(b"PRIVATE KEY", raw)

        reopened = TermuxFederationKeyStore(self.directory).create_or_load_identity(
            identity.device_id, identity.display_name
        )
        self.assertEqual(identity.signing_key_id, reopened.signing_key_id)
        self.assertEqual(identity.key_agreement_public_key, reopened.key_agreement_public_key)

    def test_identity_service_persists_device_id_across_instances(self):
        first = TermuxFederationIdentityService(self.directory)
        second = TermuxFederationIdentityService(self.directory)
        identity_a = first.load_or_create_identity("Termux ORION")
        identity_b = second.load_or_create_identity("Termux ORION")
        self.assertEqual(identity_a.device_id, identity_b.device_id)
        self.assertEqual(identity_a.signing_key_id, identity_b.signing_key_id)
        self.assertEqual(identity_a.key_agreement_public_key, identity_b.key_agreement_public_key)
        path = self.directory / "federation-device-id"
        self.assertEqual(0o600, stat.S_IMODE(path.stat().st_mode))

    def test_persisted_identity_does_not_regenerate_a_missing_private_key(self):
        service = TermuxFederationIdentityService(self.directory)
        identity = service.load_or_create_identity("Termux")
        signing_file = next(self.directory.glob("federation-signing-*.enc"))
        signing_file.unlink()
        with self.assertRaises(FileNotFoundError):
            TermuxFederationIdentityService(self.directory).load_or_create_identity("Termux")
        self.assertEqual(identity.device_id, (self.directory / "federation-device-id").read_text())

    def test_two_termux_identities_derive_same_directional_key(self):
        a = self.store.create_or_load_identity("termux-node-001", "A")
        b = self.store.create_or_load_identity("termux-node-002", "B")
        key_a = self.store.derive_sync_key(
            local_device=a, peer_device=b,
            sender_device_id=a.device_id, recipient_device_id=b.device_id,
            key_version=1,
        )
        key_b = self.store.derive_sync_key(
            local_device=b, peer_device=a,
            sender_device_id=a.device_id, recipient_device_id=b.device_id,
            key_version=1,
        )
        self.assertEqual(key_a, key_b)
        reverse = self.store.derive_sync_key(
            local_device=a, peer_device=b,
            sender_device_id=b.device_id, recipient_device_id=a.device_id,
            key_version=1,
        )
        self.assertNotEqual(key_a, reverse)

    def test_common_key_provider_adapter_exposes_public_key_and_signature_only(self):
        adapter = TermuxFederationKeyProviderAdapter(self.directory)
        reference = KeyReference(
            provider_id=adapter.PROVIDER_ID,
            key_id="termux-node-003",
            version=1,
            purpose=KeyPurpose.SIGNING,
            algorithm=KeyAlgorithm.ECDSA_P256_SHA256,
        )
        public = adapter.create_or_load(reference)
        self.assertTrue(public.startswith(b"0"))
        message = b"provider contract"
        signature = adapter.sign(reference, message)
        self.assertTrue(adapter.verify(reference, message, signature))
        self.assertFalse(adapter.verify(reference, message + b"x", signature))
        with self.assertRaises(NotImplementedError):
            adapter.rotate(reference)

    def test_corrupt_or_insecure_private_key_file_fails_closed(self):
        identity = self.store.create_or_load_identity("termux-node-004", "D")
        path = next(self.directory.glob("federation-signing-*.enc"))
        path.write_bytes(b"corrupt")
        with self.assertRaises(ValueError):
            TermuxFederationKeyStore(self.directory).sign(identity.device_id, b"test")
        path.chmod(0o644)
        with self.assertRaises(PermissionError):
            TermuxFederationKeyStore(self.directory).sign(identity.device_id, b"test")


if __name__ == "__main__":
    unittest.main()
