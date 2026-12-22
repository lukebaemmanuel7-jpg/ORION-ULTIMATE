import tempfile
import unittest
from pathlib import Path
from orion_sync_crypto import TermuxSyncIdentity, AesGcmInboxCodec, build_pairing_bundle, approve_pairing_bundle, build_encrypted_sync_envelope, decrypt_verified_sync_payload, load_or_create_storage_key
from orion_federation import FederatedDevice, PeerTrustStore, ReplayGuard
from orion_sync_protocol import verify_signed_sync_message

class SyncCryptoTests(unittest.TestCase):
    def test_p256_signatures_and_shared_key_agreement(self):
        a, b = TermuxSyncIdentity.generate(), TermuxSyncIdentity.generate()
        message = b"ORION signed sync batch"
        signature = a.sign(message)
        self.assertTrue(TermuxSyncIdentity.verify(a.signing_public_key, message, signature))
        self.assertFalse(TermuxSyncIdentity.verify(a.signing_public_key, b"altered", signature))
        salt, session = b"S" * 32, "session-123"
        self.assertEqual(
            a.derive_shared_key(b.agreement_public_key, salt=salt, session_id=session),
            b.derive_shared_key(a.agreement_public_key, salt=salt, session_id=session)
        )

    def test_encrypted_cross_device_batch_round_trip_matches_android_wire_contract(self):
        termux_identity = TermuxSyncIdentity.generate()
        android_identity = TermuxSyncIdentity.generate()
        termux = FederatedDevice("termux-01", "Termux",
            termux_identity.signing_public_key, "termux-p256-v1",
            termux_identity.agreement_public_key)
        android = FederatedDevice("android-01", "Android",
            android_identity.signing_public_key, "android-p256-v1",
            android_identity.agreement_public_key)
        clear = b'{"facts":[{"subject":"ORION","predicate":"mode","value":"offline"}]}'
        wire = build_encrypted_sync_envelope(
            termux_identity, termux.device_id, termux.display_name,
            termux.signing_key_id, android, "batch-01", clear,
            sequence=0, session_id="0123456789abcdef"
        )
        trust = PeerTrustStore()
        trust.trust(termux)
        verified = verify_signed_sync_message(
            wire, expected_sender=termux,
            expected_recipient_device_id=android.device_id,
            trust_store=trust,
            verifier=lambda peer, message, signature:
                TermuxSyncIdentity.verify(peer.signing_public_key, message, signature),
            replay_guard=ReplayGuard()
        )
        batch_id, decrypted = decrypt_verified_sync_payload(android_identity, termux, verified)
        self.assertEqual("batch-01", batch_id)
        self.assertEqual(clear, decrypted)

    def test_encrypted_identity_round_trip_and_wrong_passphrase(self):
        identity = TermuxSyncIdentity.generate()
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "identity.orion"
            identity.save_encrypted(path, "correct horse battery staple")
            loaded = TermuxSyncIdentity.load_encrypted(path, "correct horse battery staple")
            self.assertEqual(identity.fingerprint, loaded.fingerprint)
            with self.assertRaises(Exception):
                TermuxSyncIdentity.load_encrypted(path, "incorrect passphrase")

    def test_portable_storage_key_is_stable_and_passphrase_bound(self):
        with tempfile.TemporaryDirectory() as folder:
            salt_path = Path(folder) / "storage.salt"
            first = load_or_create_storage_key(salt_path, "correct horse battery staple")
            second = load_or_create_storage_key(salt_path, "correct horse battery staple")
            wrong = load_or_create_storage_key(salt_path, "another different passphrase")
            self.assertEqual(32, len(first))
            self.assertEqual(first, second)
            self.assertNotEqual(first, wrong)

    def test_pairing_requires_explicit_approval_and_fingerprint_match(self):
        identity = TermuxSyncIdentity.generate()
        bundle = build_pairing_bundle(identity, "termux-01", "Termux")
        imported = approve_pairing_bundle(bundle,
            expected_fingerprint=identity.fingerprint, user_approved=True)
        self.assertEqual(identity.signing_public_key, imported.signing_public_key)
        self.assertEqual(identity.agreement_public_key, imported.agreement_public_key)
        with self.assertRaises(PermissionError):
            approve_pairing_bundle(bundle,
                expected_fingerprint=identity.fingerprint, user_approved=False)
        with self.assertRaises(PermissionError):
            approve_pairing_bundle(bundle,
                expected_fingerprint="0" * 64, user_approved=True)

    def test_aes_gcm_inbox_rejects_tampering(self):
        codec = AesGcmInboxCodec(b"K" * 32)
        envelope = codec.encrypt(b"confidential ORION batch")
        self.assertEqual(b"confidential ORION batch", codec.decrypt(envelope))
        changed = envelope[:-1] + bytes([envelope[-1] ^ 1])
        with self.assertRaises(Exception):
            codec.decrypt(changed)

if __name__ == "__main__":
    unittest.main()
