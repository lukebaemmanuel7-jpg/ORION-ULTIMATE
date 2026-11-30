import unittest

from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey
from cryptography.hazmat.primitives.serialization import Encoding, PublicFormat

from orion_federation import FederatedDevice
from orion_sync_ed25519 import (
    Ed25519SyncSigner, Ed25519SyncVerifier, build_sync_signer,
)


def device_for(private_key, device_id="device-ed25519-01"):
    public = private_key.public_key().public_bytes(Encoding.Raw, PublicFormat.Raw)
    return FederatedDevice(device_id, "Ed25519 test device", public)


class Ed25519SyncAdapterTests(unittest.TestCase):
    def test_real_ed25519_sign_and_verify(self):
        private = Ed25519PrivateKey.generate()
        identity = device_for(private)
        signer = build_sync_signer(identity, private.sign)
        verifier = Ed25519SyncVerifier()
        message = b"ORION signed sync test"
        signature = signer(message)
        self.assertEqual(len(signature), 64)
        self.assertTrue(verifier(identity, message, signature))
        self.assertFalse(verifier(identity, message + b"!", signature))

    def test_wrong_private_key_is_rejected_at_adapter_creation(self):
        identity = device_for(Ed25519PrivateKey.generate())
        other_private = Ed25519PrivateKey.generate()
        with self.assertRaises(PermissionError):
            Ed25519SyncSigner(identity, other_private.sign)

    def test_malformed_peer_or_signature_fails_closed(self):
        private = Ed25519PrivateKey.generate()
        identity = device_for(private)
        verifier = Ed25519SyncVerifier()
        self.assertFalse(verifier(identity, b"x", b"short"))
        malformed = FederatedDevice("device-ed25519-02", "Bad key", b"not-32-bytes")
        self.assertFalse(verifier(malformed, b"x", b"y" * 64))

    def test_signer_rejects_empty_and_oversized_messages(self):
        private = Ed25519PrivateKey.generate()
        signer = Ed25519SyncSigner(device_for(private), private.sign)
        with self.assertRaises(ValueError):
            signer(b"")
        with self.assertRaises(ValueError):
            signer(b"x" * (6 * 1024 * 1024 + 1))


if __name__ == "__main__":
    unittest.main()
