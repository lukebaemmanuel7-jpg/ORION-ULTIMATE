import os
import tempfile
import unittest
from pathlib import Path

from orion_key_provider_contract import KeyAlgorithm, KeyPurpose, KeyReference
from orion_termux_key_provider_adapter import TermuxKeyProviderAdapter


class TermuxKeyProviderAdapterTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.directory = Path(self.temp.name) / ".orion" / "keys"
        self.directory.mkdir(parents=True, mode=0o700)
        os.chmod(self.directory.parent, 0o700)
        os.chmod(self.directory, 0o700)
        self.provider = TermuxKeyProviderAdapter(self.directory)

    def tearDown(self):
        self.temp.cleanup()

    def ref(self, purpose=KeyPurpose.INTEGRITY, version=1):
        algorithm = (KeyAlgorithm.HMAC_SHA256 if purpose is KeyPurpose.INTEGRITY
                     else KeyAlgorithm.AES_256_GCM)
        return KeyReference("termux-software", "unit-test", version, purpose, algorithm)

    def test_capabilities_are_explicitly_software_and_exportable(self):
        caps = self.provider.capabilities
        self.assertFalse(caps.hardware_backed)
        self.assertTrue(caps.private_material_exportable)
        self.assertFalse(caps.signing_supported)
        self.assertEqual({KeyPurpose.INTEGRITY, KeyPurpose.ENCRYPTION}, caps.supported_purposes)

    def test_integrity_key_and_mac_are_stable_and_verifiable(self):
        ref = self.ref()
        key = self.provider.create_or_load(ref)
        mac = self.provider.sign(ref, b"orion-registry")
        self.assertEqual(32, len(key))
        self.assertTrue(self.provider.verify(ref, b"orion-registry", mac))
        self.assertFalse(self.provider.verify(ref, b"tampered", mac))
        self.assertEqual(key, self.provider.create_or_load(ref))

    def test_encryption_key_is_separate_from_integrity_key(self):
        integrity = self.provider.create_or_load(self.ref())
        encryption = self.provider.create_or_load(self.ref(KeyPurpose.ENCRYPTION))
        self.assertEqual(32, len(encryption))
        self.assertNotEqual(integrity, encryption)

    def test_rotation_creates_next_version_without_overwriting_old(self):
        first = self.ref()
        old_key = self.provider.create_or_load(first)
        second = self.provider.rotate(first)
        self.assertEqual(2, second.version)
        self.assertNotEqual(old_key, self.provider.create_or_load(second))
        self.assertEqual(old_key, self.provider.create_or_load(first))

    def test_rejects_mismatched_algorithm_and_provider(self):
        wrong_algorithm = KeyReference("termux-software", "unit-test", 1,
                                       KeyPurpose.INTEGRITY, KeyAlgorithm.AES_256_GCM)
        wrong_provider = KeyReference("android-keystore", "unit-test", 1,
                                       KeyPurpose.INTEGRITY, KeyAlgorithm.HMAC_SHA256)
        with self.assertRaises(ValueError):
            self.provider.create_or_load(wrong_algorithm)
        with self.assertRaises(PermissionError):
            self.provider.create_or_load(wrong_provider)

    def test_refuses_asymmetric_signing(self):
        ref = KeyReference("termux-software", "device", 1,
                           KeyPurpose.SIGNING, KeyAlgorithm.ED25519)
        with self.assertRaises(NotImplementedError):
            self.provider.create_or_load(ref)
        with self.assertRaises(NotImplementedError):
            self.provider.rotate(ref)


if __name__ == "__main__":
    unittest.main()
