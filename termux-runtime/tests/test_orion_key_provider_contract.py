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

    def test_rejects_algorithm_incompatible_with_purpose(self):
        invalid_pairs = (
            (KeyPurpose.INTEGRITY, KeyAlgorithm.AES_256_GCM),
            (KeyPurpose.ENCRYPTION, KeyAlgorithm.HMAC_SHA256),
            (KeyPurpose.SIGNING, KeyAlgorithm.HMAC_SHA256),
            (KeyPurpose.SIGNING, KeyAlgorithm.AES_256_GCM),
        )
        for purpose, algorithm in invalid_pairs:
            with self.subTest(purpose=purpose, algorithm=algorithm):
                with self.assertRaises(ValueError):
                    KeyReference("provider", "key", 1, purpose, algorithm)

    def test_accepts_supported_asymmetric_signing_algorithms(self):
        for algorithm in (KeyAlgorithm.ED25519, KeyAlgorithm.ECDSA_P256_SHA256):
            with self.subTest(algorithm=algorithm):
                ref = KeyReference("android-keystore", "device-signing", 1,
                                   KeyPurpose.SIGNING, algorithm)
                self.assertEqual(algorithm, ref.algorithm)

    def test_capability_signing_must_be_consistent(self):
        with self.assertRaises(ValueError):
            ProviderCapabilities("termux-software", frozenset({KeyPurpose.INTEGRITY}),
                                 frozenset({KeyAlgorithm.HMAC_SHA256}),
                                 False, True, True)

    def test_capabilities_reject_algorithm_outside_declared_purposes(self):
        with self.assertRaises(ValueError):
            ProviderCapabilities("termux-software",
                                 frozenset({KeyPurpose.INTEGRITY}),
                                 frozenset({KeyAlgorithm.HMAC_SHA256, KeyAlgorithm.AES_256_GCM}),
                                 False, True, False)

    def test_hardware_private_key_cannot_be_exportable(self):
        with self.assertRaises(ValueError):
            ProviderCapabilities("android-keystore",
                                 frozenset({KeyPurpose.SIGNING}),
                                 frozenset({KeyAlgorithm.ED25519}),
                                 True, True, True)


if __name__ == "__main__":
    unittest.main()
