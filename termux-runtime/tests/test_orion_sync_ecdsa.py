import unittest

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

from orion_federation import FederatedDevice
from orion_sync_ecdsa import (
    EcdsaP256SyncSigner,
    EcdsaP256SyncVerifier,
    der_signature_to_raw,
)


class EcdsaP256SyncTests(unittest.TestCase):
    def setUp(self):
        self.private = ec.generate_private_key(ec.SECP256R1())
        public = self.private.public_key().public_bytes(
            serialization.Encoding.DER,
            serialization.PublicFormat.SubjectPublicKeyInfo,
        )
        self.identity = FederatedDevice("android-device-01", "Android", public)
        self.assertTrue(self.identity.valid())

    def sign_raw(self, message):
        der = self.private.sign(message, ec.ECDSA(hashes.SHA256()))
        return der_signature_to_raw(der)

    def test_android_keystore_style_raw_signature_verifies(self):
        signer = EcdsaP256SyncSigner(self.identity, self.sign_raw)
        verifier = EcdsaP256SyncVerifier()
        message = b"ORION signed sync transcript"
        signature = signer(message)
        self.assertEqual(64, len(signature))
        self.assertTrue(verifier(self.identity, message, signature))
        self.assertFalse(verifier(self.identity, message + b"!", signature))

    def test_signer_rejects_callback_for_another_private_key(self):
        other = ec.generate_private_key(ec.SECP256R1())
        def wrong_sign(message):
            return der_signature_to_raw(other.sign(message, ec.ECDSA(hashes.SHA256())))
        with self.assertRaises(Exception):
            EcdsaP256SyncSigner(self.identity, wrong_sign)

    def test_verifier_rejects_noncanonical_high_s_and_wrong_length(self):
        verifier = EcdsaP256SyncVerifier()
        self.assertFalse(verifier(self.identity, b"message", b"\x00" * 63))
        self.assertFalse(verifier(self.identity, b"message", b"\xff" * 64))


if __name__ == "__main__":
    unittest.main()
