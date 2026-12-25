import hashlib
import unittest
import tempfile
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from pathlib import Path

from orion_sync_ecdsa import EcdsaP256SyncSigner, EcdsaP256SyncVerifier, der_signature_to_raw

from orion_federation import (
    FederatedDevice, PairingInvitation, PairingChallenge, PairingStatus,
    PeerTrustStore, verify_pairing, pairing_payload, pairing_initiator_proof_payload, ReplayGuard, VectorClock, CausalOrder,
    SyncRecordVersion, ConflictDecision, resolve_conflict, sync_permitted, JsonPeerTrustStore,
)


def device(name):
    key = ("public-" + name).encode()
    return FederatedDevice(name, name, key)


class Trust(PeerTrustStore):
    def __init__(self):
        self.peers = {}
    def is_trusted(self, device_id, key_id):
        return self.peers.get(device_id) == key_id
    def pin(self, peer):
        if peer.device_id in self.peers:
            return False
        self.peers[peer.device_id] = peer.signing_key_id
        return True
    def revoke(self, device_id, explicitly_approved):
        return bool(explicitly_approved and self.peers.pop(device_id, None))


class FederationTests(unittest.TestCase):
    def test_v2_pairing_signatures_bind_both_ecdh_public_keys(self):
        signing_a = ec.generate_private_key(ec.SECP256R1())
        signing_b = ec.generate_private_key(ec.SECP256R1())
        agreement_a = ec.generate_private_key(ec.SECP256R1())
        agreement_b = ec.generate_private_key(ec.SECP256R1())
        def public(key):
            return key.public_key().public_bytes(
                serialization.Encoding.DER,
                serialization.PublicFormat.SubjectPublicKeyInfo,
            )
        a = FederatedDevice(
            "device-A-001", "A", public(signing_a), 2, public(agreement_a)
        )
        b = FederatedDevice(
            "device-B-001", "B", public(signing_b), 2, public(agreement_b)
        )
        sign_a = EcdsaP256SyncSigner(
            a, lambda message: der_signature_to_raw(
                signing_a.sign(message, ec.ECDSA(hashes.SHA256()))
            )
        )
        sign_b = EcdsaP256SyncSigner(
            b, lambda message: der_signature_to_raw(
                signing_b.sign(message, ec.ECDSA(hashes.SHA256()))
            )
        )
        invitation = PairingInvitation.create(a, 1000)
        nonce = b"n" * 32
        challenge = PairingChallenge(
            invitation.invitation_id, b, nonce,
            sign_b(pairing_payload(invitation, b, nonce)),
            sign_a(pairing_initiator_proof_payload(invitation, b, nonce)),
        )
        trust = Trust()
        result = verify_pairing(
            invitation, challenge, verifier=EcdsaP256SyncVerifier(),
            trust_store=trust, explicit_approval=True, now=1001,
        )
        self.assertEqual(PairingStatus.PAIRED, result.status)

        substituted = FederatedDevice(
            b.device_id, b.display_name, b.signing_public_key, 2,
            public(ec.generate_private_key(ec.SECP256R1())),
        )
        tampered = PairingChallenge(
            invitation.invitation_id, substituted, nonce,
            challenge.signature, challenge.initiator_signature,
        )
        self.assertEqual(PairingStatus.REJECTED, verify_pairing(
            invitation, tampered, verifier=EcdsaP256SyncVerifier(),
            trust_store=Trust(), explicit_approval=True, now=1001,
        ).status)

    def test_pairing_requires_explicit_approval(self):
        a, b, trust = device("device-A-001"), device("device-B-001"), Trust()
        invite = PairingInvitation.create(a, 1000)
        challenge = PairingChallenge(invite.invitation_id, b, b"x" * 32, b"s" * 64, b"i" * 64)
        verifier = lambda *_: True
        self.assertEqual(PairingStatus.APPROVAL_REQUIRED,
                         verify_pairing(invite, challenge, verifier=verifier,
                                        trust_store=trust, explicit_approval=False, now=1001).status)
        self.assertEqual(PairingStatus.PAIRED,
                         verify_pairing(invite, challenge, verifier=verifier,
                                        trust_store=trust, explicit_approval=True, now=1001).status)

    def test_bad_signature_and_expiry_fail_closed(self):
        a, b, trust = device("device-A-001"), device("device-B-001"), Trust()
        invite = PairingInvitation.create(a, 1000)
        challenge = PairingChallenge(invite.invitation_id, b, b"x" * 32, b"s" * 64, b"i" * 64)
        self.assertEqual(PairingStatus.REJECTED,
                         verify_pairing(invite, challenge, verifier=lambda *_: False,
                                        trust_store=trust, explicit_approval=True, now=1001).status)
        self.assertEqual(PairingStatus.EXPIRED,
                         verify_pairing(invite, challenge, verifier=lambda *_: True,
                                        trust_store=trust, explicit_approval=True, now=1301).status)

    def test_pairing_invitation_rejects_malformed_initiator_without_raising(self):
        invitation = PairingInvitation(
            initiator=None,
            invitation_id="b9d5c8e1-1a8e-4e23-9b6e-5e9f2c1f4b2a",
            nonce=b"x" * 32,
            created_at=100,
            expires_at=200,
        )
        self.assertFalse(invitation.valid(now=150))

    def test_pairing_invitation_rejects_coerced_time_values(self):
        a = device("device-A-001")
        for invalid in (True, False, 1.5, "1000", 0, -1):
            with self.subTest(create_value=invalid):
                with self.assertRaises(ValueError):
                    PairingInvitation.create(a, invalid)

        invitation = PairingInvitation.create(a, 1000)
        for invalid in (True, 1001.5, "1001", -1):
            with self.subTest(validation_value=invalid):
                self.assertFalse(invitation.valid(invalid))

    def test_replay_guard(self):
        guard = ReplayGuard()
        self.assertTrue(guard.accept("0123456789abcdef", 0))
        self.assertFalse(guard.accept("0123456789abcdef", 0))
        self.assertFalse(guard.accept("0123456789abcdef", 100))
        self.assertTrue(guard.accept("0123456789abcdef", 2))

    def test_vector_clock_causality(self):
        a = VectorClock({"device-A-001": 2})
        b = VectorClock({"device-A-001": 3})
        c = VectorClock({"device-B-001": 1})
        self.assertEqual(CausalOrder.BEFORE, a.compare(b))
        self.assertEqual(CausalOrder.CONCURRENT, a.compare(c))

    def test_concurrent_conflict_needs_merge(self):
        a = SyncRecordVersion("memory-1", "a" * 64, VectorClock({"device-A-001": 1}))
        b = SyncRecordVersion("memory-1", "b" * 64, VectorClock({"device-B-001": 1}))
        self.assertEqual(ConflictDecision.MERGE_REQUIRED, resolve_conflict(a, b))

    def test_sync_requires_exact_key_and_domain_consent(self):
        b, trust = device("device-B-001"), Trust()
        trust.pin(b)
        self.assertTrue(sync_permitted(b.device_id, b.signing_key_id, "device-A-001",
                                       {"MEMORY"}, {"MEMORY"}, trust, consent_approved_at=100, consent_expires_at=200, now=150))
        self.assertFalse(sync_permitted(b.device_id, "0" * 64, "device-A-001",
                                        {"MEMORY"}, {"MEMORY"}, trust, consent_approved_at=100, consent_expires_at=200, now=150))
        self.assertFalse(sync_permitted(b.device_id, b.signing_key_id, "device-A-001",
                                        {"DOCUMENT"}, {"MEMORY"}, trust, consent_approved_at=100, consent_expires_at=200, now=150))


    def test_trust_store_persists_and_requires_explicit_revocation(self):
        peer = device("device-C-001")
        with tempfile.TemporaryDirectory() as root:
            store = JsonPeerTrustStore(Path(root) / "data")
            self.assertTrue(store.pin(peer))
            self.assertTrue(store.is_trusted(peer.device_id, peer.signing_key_id))
            self.assertFalse(store.revoke(peer.device_id, False))
            reopened = JsonPeerTrustStore(Path(root) / "data")
            self.assertTrue(reopened.is_trusted(peer.device_id, peer.signing_key_id))
            self.assertTrue(reopened.revoke(peer.device_id, True))
            self.assertFalse(reopened.is_trusted(peer.device_id, peer.signing_key_id))

    def test_pairing_rejects_missing_initiator_proof(self):
        a, b, trust = device("device-A-001"), device("device-B-001"), Trust()
        invite = PairingInvitation.create(a, 1000)
        challenge = PairingChallenge(invite.invitation_id, b, b"x" * 32, b"s" * 64, b"i" * 64)
        verifier = lambda peer, *_: peer.device_id == b.device_id
        self.assertEqual(PairingStatus.REJECTED,
                         verify_pairing(invite, challenge, verifier=verifier,
                                        trust_store=trust, explicit_approval=True, now=1001).status)


    def test_sync_consent_rejects_invalid_types_and_unapproved_domains(self):
        b, trust = device("device-G-001"), Trust()
        trust.pin(b)
        valid = dict(consent_approved_at=100, consent_expires_at=200, now=150)
        self.assertFalse(sync_permitted(
            b.device_id, b.signing_key_id, "device-A-001",
            {"MEMORY"}, {"MEMORY"}, trust, consent_approved_at=True,
            consent_expires_at=200, now=150,
        ))
        self.assertFalse(sync_permitted(
            b.device_id, b.signing_key_id, "device-A-001",
            {"MEMORY", "UNKNOWN"}, {"MEMORY", "UNKNOWN"}, trust, **valid,
        ))
        self.assertFalse(sync_permitted(
            b.device_id, b.signing_key_id, "device-A-001",
            {"MEMORY"}, {"MEMORY"}, trust, include_deletes=True, **valid,
        ))
        self.assertTrue(sync_permitted(
            b.device_id, b.signing_key_id, "device-A-001",
            {"MEMORY"}, {"MEMORY"}, trust, **valid,
        ))

    def test_sync_consent_expires_and_cannot_be_extended_unbounded(self):
        b, trust = device("device-B-001"), Trust()
        trust.pin(b)
        self.assertFalse(sync_permitted(b.device_id, b.signing_key_id, "device-A-001",
                                        {"MEMORY"}, {"MEMORY"}, trust,
                                        consent_approved_at=100, consent_expires_at=200, now=201))
        self.assertFalse(sync_permitted(b.device_id, b.signing_key_id, "device-A-001",
                                        {"MEMORY"}, {"MEMORY"}, trust,
                                        consent_approved_at=100, consent_expires_at=10000000, now=150))


    def test_corrupt_trust_registry_fails_closed(self):
        peer = device("device-D-001")
        with tempfile.TemporaryDirectory() as root:
            store = JsonPeerTrustStore(Path(root) / "data")
            self.assertTrue(store.pin(peer))
            registry = Path(root) / "data" / "security" / "trusted-peers.json"
            registry.write_text('{"version":1,"peers":[],"peers":[]}', encoding="utf-8")
            with self.assertRaises(ValueError):
                store.is_trusted(peer.device_id, peer.signing_key_id)
            with self.assertRaises(ValueError):
                store.pin(device("device-E-001"))


    def test_delete_sync_requires_separate_explicit_consent(self):
        peer, trust = device("device-F-001"), Trust()
        trust.pin(peer)
        common = dict(consent_approved_at=100, consent_expires_at=200, now=150)
        self.assertFalse(sync_permitted(peer.device_id, peer.signing_key_id, "device-A-001",
                                        {"MEMORY"}, {"MEMORY"}, trust,
                                        include_deletes=True, **common))
        self.assertTrue(sync_permitted(peer.device_id, peer.signing_key_id, "device-A-001",
                                       {"MEMORY"}, {"MEMORY"}, trust,
                                       include_deletes=True, allow_deletes=True, **common))


if __name__ == "__main__":
    unittest.main()
