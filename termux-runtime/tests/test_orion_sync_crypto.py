import tempfile
import unittest
from pathlib import Path
from orion_sync_crypto import TermuxSyncIdentity, AesGcmInboxCodec, build_pairing_bundle, approve_pairing_bundle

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

    def test_encrypted_identity_round_trip_and_wrong_passphrase(self):
        identity = TermuxSyncIdentity.generate()
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "identity.orion"
            identity.save_encrypted(path, "correct horse battery staple")
            loaded = TermuxSyncIdentity.load_encrypted(path, "correct horse battery staple")
            self.assertEqual(identity.fingerprint, loaded.fingerprint)
            with self.assertRaises(Exception):
                TermuxSyncIdentity.load_encrypted(path, "incorrect passphrase")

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
