import hashlib
import unittest

from orion_federation import FederatedDevice
from orion_federation_authority_policy import (
    AUTHORITY_REVOCATION,
    OrionFederationAuthorityPolicy,
    PinnedFederationAuthority,
)


class OrionFederationAuthorityPolicyTests(unittest.TestCase):
    def setUp(self):
        self.now = 1_800_000_000
        self.device = FederatedDevice(
            "orion-admin-0001", "Administrator", b"\x01" * 65
        )
        self.record = PinnedFederationAuthority(
            device_id=self.device.device_id,
            signing_key_id=self.device.signing_key_id,
            public_key_sha256=hashlib.sha256(self.device.signing_public_key).hexdigest(),
            capabilities=frozenset({AUTHORITY_REVOCATION}),
            not_before=self.now - 10,
            expires_at=self.now + 100,
        )

    def test_exact_pinned_key_is_authorized(self):
        policy = OrionFederationAuthorityPolicy([self.record], now_seconds=lambda: self.now)
        self.assertTrue(policy.verify_revocation_issuer(self.device))

    def test_sync_only_or_unknown_capability_is_denied(self):
        policy = OrionFederationAuthorityPolicy([self.record], now_seconds=lambda: self.now)
        self.assertFalse(policy.allows(self.device, "sync:write"))
        self.assertFalse(policy.allows(self.device, "federation:admin"))

    def test_expired_authority_is_denied(self):
        policy = OrionFederationAuthorityPolicy([self.record], now_seconds=lambda: self.now + 100)
        self.assertFalse(policy.verify_revocation_issuer(self.device))

    def test_not_yet_valid_authority_is_denied(self):
        future = PinnedFederationAuthority(
            self.record.device_id, self.record.signing_key_id,
            self.record.public_key_sha256, self.record.capabilities,
            self.now + 1, self.now + 100,
        )
        policy = OrionFederationAuthorityPolicy([future], now_seconds=lambda: self.now)
        self.assertFalse(policy.verify_revocation_issuer(self.device))

    def test_same_device_id_with_different_key_is_denied(self):
        other = FederatedDevice(self.device.device_id, "Administrator", b"\x02" * 65)
        policy = OrionFederationAuthorityPolicy([self.record], now_seconds=lambda: self.now)
        self.assertFalse(policy.verify_revocation_issuer(other))

    def test_duplicate_authority_ids_are_rejected(self):
        with self.assertRaises(ValueError):
            OrionFederationAuthorityPolicy(
                [self.record, self.record], now_seconds=lambda: self.now
            )

    def test_invalid_record_fails_closed_at_construction(self):
        invalid = PinnedFederationAuthority(
            self.record.device_id, "not-a-key-id", self.record.public_key_sha256,
            self.record.capabilities, self.now - 1, self.now + 10,
        )
        with self.assertRaises(ValueError):
            OrionFederationAuthorityPolicy([invalid], now_seconds=lambda: self.now)


if __name__ == "__main__":
    unittest.main()
