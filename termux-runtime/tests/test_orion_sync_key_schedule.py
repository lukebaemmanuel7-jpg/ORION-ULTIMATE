import unittest

from orion_sync_key_schedule import derive_pairwise_sync_key


class PairwiseSyncKeyScheduleTests(unittest.TestCase):
    def setUp(self):
        self.secret = b"authenticated-ecdh-shared-secret-material-32"
        self.a = "device-A-0001"
        self.b = "device-B-0001"
        self.a_key = "a" * 64
        self.b_key = "b" * 64

    def derive_a_to_b(self, version=1):
        return derive_pairwise_sync_key(
            self.secret, local_device_id=self.a, peer_device_id=self.b,
            local_signing_key_id=self.a_key, peer_signing_key_id=self.b_key,
            sender_device_id=self.a, recipient_device_id=self.b, key_version=version,
        )

    def test_both_peers_derive_same_directional_key(self):
        from_a = self.derive_a_to_b()
        from_b = derive_pairwise_sync_key(
            self.secret, local_device_id=self.b, peer_device_id=self.a,
            local_signing_key_id=self.b_key, peer_signing_key_id=self.a_key,
            sender_device_id=self.a, recipient_device_id=self.b, key_version=1,
        )
        self.assertEqual(from_a, from_b)
        self.assertEqual(
            "e5a6e89003f98741a9e36857224ac7019abca2322dbd97d9f4b9e77aebdb2d46",
            from_a.hex(),
        )

    def test_reverse_direction_and_rotation_are_key_separated(self):
        forward = self.derive_a_to_b()
        reverse = derive_pairwise_sync_key(
            self.secret, local_device_id=self.a, peer_device_id=self.b,
            local_signing_key_id=self.a_key, peer_signing_key_id=self.b_key,
            sender_device_id=self.b, recipient_device_id=self.a, key_version=1,
        )
        rotated = self.derive_a_to_b(version=2)
        self.assertNotEqual(forward, reverse)
        self.assertNotEqual(forward, rotated)

    def test_key_identity_or_pair_substitution_changes_key(self):
        original = self.derive_a_to_b()
        changed = derive_pairwise_sync_key(
            self.secret, local_device_id=self.a, peer_device_id=self.b,
            local_signing_key_id="c" * 64, peer_signing_key_id=self.b_key,
            sender_device_id=self.a, recipient_device_id=self.b, key_version=1,
        )
        self.assertNotEqual(original, changed)

    def test_invalid_shared_secret_and_foreign_direction_rejected(self):
        with self.assertRaises(ValueError):
            derive_pairwise_sync_key(
                b"short", local_device_id=self.a, peer_device_id=self.b,
                local_signing_key_id=self.a_key, peer_signing_key_id=self.b_key,
                sender_device_id=self.a, recipient_device_id=self.b, key_version=1,
            )
        with self.assertRaises(ValueError):
            derive_pairwise_sync_key(
                self.secret, local_device_id=self.a, peer_device_id=self.b,
                local_signing_key_id=self.a_key, peer_signing_key_id=self.b_key,
                sender_device_id="device-C-0001", recipient_device_id=self.b, key_version=1,
            )


if __name__ == "__main__":
    unittest.main()
