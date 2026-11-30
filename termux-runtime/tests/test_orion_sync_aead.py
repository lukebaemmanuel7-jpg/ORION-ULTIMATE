import unittest

from orion_sync_aead import AesGcmSyncCipher


class AesGcmSyncCipherTests(unittest.TestCase):
    def setUp(self):
        self.keys = {1: b"1" * 32, 2: b"2" * 32}
        self.active = 1
        self.cipher = AesGcmSyncCipher(
            active_key_version=lambda: self.active,
            key_resolver=lambda version: self.keys[version],
        )

    def test_round_trip_and_randomized_nonce(self):
        aad = b"ORION-SYNC-JOURNAL-V1\nbatch-00000001"
        version, first = self.cipher.encrypt(b"private metadata", aad)
        _, second = self.cipher.encrypt(b"private metadata", aad)
        self.assertEqual(1, version)
        self.assertNotEqual(first, second)
        self.assertEqual(b"private metadata", self.cipher.decrypt(first, aad, version))

    def test_authentication_rejects_tampering_and_wrong_aad(self):
        aad = b"entry-A"
        version, envelope = self.cipher.encrypt(b"payload", aad)
        changed = envelope[:-1] + bytes([envelope[-1] ^ 1])
        with self.assertRaises(ValueError):
            self.cipher.decrypt(changed, aad, version)
        with self.assertRaises(ValueError):
            self.cipher.decrypt(envelope, b"entry-B", version)

    def test_old_key_versions_remain_readable_after_rotation(self):
        aad = b"entry-rotation"
        version, envelope = self.cipher.encrypt(b"old record", aad)
        self.active = 2
        new_version, new_envelope = self.cipher.encrypt(b"new record", aad)
        self.assertEqual(2, new_version)
        self.assertEqual(b"old record", self.cipher.decrypt(envelope, aad, version))
        self.assertEqual(b"new record", self.cipher.decrypt(new_envelope, aad, new_version))

    def test_invalid_key_length_fails_closed(self):
        bad = AesGcmSyncCipher(
            active_key_version=lambda: 7,
            key_resolver=lambda _: b"too-short",
        )
        with self.assertRaises(ValueError):
            bad.encrypt(b"payload", b"aad")

    def test_invalid_tag_or_short_envelope_fails_closed(self):
        with self.assertRaises(ValueError):
            self.cipher.decrypt(b"short", b"aad", 1)


if __name__ == "__main__":
    unittest.main()
