import unittest

from orion_key_provider_contract import (
    KeyAlgorithm, KeyPurpose, KeyReference, ProviderCapabilities,
)


class KeyProviderContractTests(unittest.TestCase):
    def test_reference_is_non_secret_and_versioned(self):
        ref = KeyReference("termux-software", "registry", 2,
                           KeyPurpose.INTEGRITY, KeyAlgorithm.HMAC_SHA256)
        self.assertEqual(ref.version, 2)
        self.assertFalse(hasattr(ref, "key_bytes"))

    def test_rejects_invalid_version(self):
        with self.assertRaises(ValueError):
            KeyReference("pc", "main", 0, KeyPurpose.ENCRYPTION, KeyAlgorithm.AES_256_GCM)

    def test_rejects_invalid_identifier(self):
        with self.assertRaises(ValueError):
            KeyReference("android", "../escape", 1, KeyPurpose.SIGNING, KeyAlgorithm.ED25519)

    def test_capability_signing_must_be_consistent(self):
        with self.assertRaises(ValueError):
            ProviderCapabilities("termux-software", frozenset({KeyPurpose.INTEGRITY}),
                                 frozenset({KeyAlgorithm.HMAC_SHA256}),
                                 False, True, True)

    def test_hardware_private_key_cannot_be_exportable(self):
        with self.assertRaises(ValueError):
            ProviderCapabilities("android-keystore",
                                 frozenset({KeyPurpose.SIGNING}),
                                 frozenset({KeyAlgorithm.ED25519}),
                                 True, True, True)


if __name__ == "__main__":
    unittest.main()
