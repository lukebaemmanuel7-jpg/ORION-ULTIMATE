import unittest

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec

from orion_federation import FederatedDevice
from orion_sync_ecdh import EcdhP256KeyAgreement


def identity(device_id, agreement):
    signing = ec.generate_private_key(ec.SECP256R1()).public_key().public_bytes(
        serialization.Encoding.DER,
        serialization.PublicFormat.SubjectPublicKeyInfo,
    )
    return FederatedDevice(
        device_id, device_id, signing, protocol_version=2,
        key_agreement_public_key=agreement.public_key_x509,
    )


class EcdhP256Tests(unittest.TestCase):
    def setUp(self):
        self.a_keys = EcdhP256KeyAgreement(ec.generate_private_key(ec.SECP256R1()))
        self.b_keys = EcdhP256KeyAgreement(ec.generate_private_key(ec.SECP256R1()))
        self.a = identity("device-A-0001", self.a_keys)
        self.b = identity("device-B-0001", self.b_keys)

    def test_both_peers_derive_same_shared_secret_and_directional_key(self):
        secret_a = self.a_keys.derive_shared_secret(self.b.key_agreement_public_key)
        secret_b = self.b_keys.derive_shared_secret(self.a.key_agreement_public_key)
        self.assertEqual(secret_a, secret_b)
        key_a = self.a_keys.derive_sync_key(
            local_device=self.a, peer_device=self.b,
            sender_device_id=self.a.device_id, recipient_device_id=self.b.device_id,
            key_version=1,
        )
        key_b = self.b_keys.derive_sync_key(
            local_device=self.b, peer_device=self.a,
            sender_device_id=self.a.device_id, recipient_device_id=self.b.device_id,
            key_version=1,
        )
        self.assertEqual(key_a, key_b)

    def test_reverse_direction_is_key_separated(self):
        forward = self.a_keys.derive_sync_key(
            local_device=self.a, peer_device=self.b,
            sender_device_id=self.a.device_id, recipient_device_id=self.b.device_id,
            key_version=1,
        )
        reverse = self.a_keys.derive_sync_key(
            local_device=self.a, peer_device=self.b,
            sender_device_id=self.b.device_id, recipient_device_id=self.a.device_id,
            key_version=1,
        )
        self.assertNotEqual(forward, reverse)

    def test_identity_must_bind_local_ecdh_public_key(self):
        forged = FederatedDevice(
            self.a.device_id, self.a.display_name, self.a.signing_public_key,
            protocol_version=2, key_agreement_public_key=self.b.key_agreement_public_key,
        )
        with self.assertRaises(PermissionError):
            self.a_keys.derive_sync_key(
                local_device=forged, peer_device=self.b,
                sender_device_id=self.a.device_id, recipient_device_id=self.b.device_id,
                key_version=1,
            )

    def test_v1_identity_cannot_be_used_for_ecdh_sync(self):
        legacy = FederatedDevice(self.a.device_id, self.a.display_name, self.a.signing_public_key)
        with self.assertRaises(PermissionError):
            self.a_keys.derive_sync_key(
                local_device=legacy, peer_device=self.b,
                sender_device_id=self.a.device_id, recipient_device_id=self.b.device_id,
                key_version=1,
            )


if __name__ == "__main__":
    unittest.main()
