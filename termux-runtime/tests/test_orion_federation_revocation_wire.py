import hashlib
import json
from pathlib import Path
import unittest
import uuid

from orion_federation import FederatedDevice
from orion_federation_revocation_https_handler import revocation_ack_payload
from orion_federation_revocation_wire import (
    FederationRevocationWire, decode_revocation, encode_revocation,
    apply_revocation_wire,
)


def _event():
    public = b"test-public-key-material"
    issuer = FederatedDevice("android-issuer-0001", "ORION Android", public)
    return FederationRevocationWire(
        issuer=issuer,
        target_device_id="termux-target-0001",
        target_signing_key_id="a" * 64,
        event_id=str(uuid.uuid4()),
        registry_version=7,
        issued_at=1_800_000_000,
        signature=b"s" * 64,
    )


class FederationRevocationWireTests(unittest.TestCase):
    def test_revocation_wire_round_trip_is_canonical_and_preserves_transcript(self):
        event = _event()
        raw = encode_revocation(event)
        restored = decode_revocation(raw)
        self.assertEqual(restored, event)
        self.assertEqual(restored.signing_payload(), event.signing_payload())
        self.assertEqual(encode_revocation(restored), raw)

    def test_revocation_wire_rejects_noncanonical_and_duplicate_fields(self):
        raw = encode_revocation(_event())
        with self.assertRaises(ValueError):
            decode_revocation(raw + b" ")
        with self.assertRaises(ValueError):
            decode_revocation(raw.replace(b'"version":1', b'"version":1,"version":1'))

    def test_revocation_wire_apply_delegates_only_decoded_signed_fields(self):
        event = _event()
        raw = encode_revocation(event)

        class Registry:
            def apply_signed_revocation(self, **kwargs):
                self_check = kwargs
                assert self_check["issuer"] == event.issuer
                assert self_check["target_device_id"] == event.target_device_id
                assert self_check["target_key_id"] == event.target_signing_key_id
                assert self_check["event_id"] == event.event_id
                assert self_check["signature"] == event.signature
                assert self_check["verify_issuer_authority"](event.issuer) is True
                assert self_check["verify_signature"](event.issuer, event.signing_payload(), event.signature) is True
                return "APPLIED"

        result = apply_revocation_wire(
            raw, registry=Registry(),
            verify_issuer_authority=lambda issuer: issuer == event.issuer,
            verify_signature=lambda issuer, payload, signature:
                issuer == event.issuer and payload == event.signing_payload() and signature == event.signature,
            now_seconds=event.issued_at,
        )
        self.assertEqual(result, "APPLIED")

    def test_shared_kotlin_termux_golden_vector_matches_exact_wire_transcript_and_digest(self):
        repository_root = Path(__file__).resolve().parents[2]
        fixture_path = repository_root / "orion-core" / "src" / "test" / "resources" / "federation" / "revocation-v1-golden.json"
        fixture = json.loads(fixture_path.read_text(encoding="utf-8"))
        public = b"orion-cross-platform-vector-public-key"
        issuer = FederatedDevice("android-issuer-0001", "ORION Électronique", public)
        event = FederationRevocationWire(
            issuer=issuer,
            target_device_id="termux-target-0001",
            target_signing_key_id="a" * 64,
            event_id="123e4567-e89b-12d3-a456-426614174000",
            registry_version=7,
            issued_at=1_800_000_000,
            signature=bytes(range(64)),
        )
        raw = encode_revocation(event)
        self.assertEqual(fixture["protocol"], "ORION-FEDERATION-REVOCATION-V1")
        self.assertEqual(raw.decode("utf-8"), fixture["canonical_json"])
        self.assertEqual(event.signing_payload().decode("utf-8"), fixture["signing_transcript"])
        self.assertEqual(hashlib.sha256(raw).hexdigest(), fixture["sha256"])
        restored = decode_revocation(fixture["canonical_json"].encode("utf-8"))
        self.assertEqual(restored, event)

    def test_shared_kotlin_termux_ack_golden_vector_matches_exact_signature_transcript(self):
        repository_root = Path(__file__).resolve().parents[2]
        fixture_path = repository_root / "orion-core" / "src" / "test" / "resources" / "federation" / "revocation-ack-v1-golden.json"
        fixture = json.loads(fixture_path.read_text(encoding="utf-8"))
        transcript = revocation_ack_payload(
            ack_id=fixture["ack_id"],
            event_id=fixture["event_id"],
            event_fingerprint=fixture["event_fingerprint"],
            issuer_device_id=fixture["issuer_device_id"],
            target_device_id=fixture["target_device_id"],
            target_key_id=fixture["target_signing_key_id"],
            responder_device_id=fixture["responder_device_id"],
            responder_key_id=fixture["responder_signing_key_id"],
            registry_version=fixture["registry_version"],
            result=fixture["result"],
            issued_at=fixture["issued_at"],
        )
        self.assertEqual(fixture["protocol"], "ORION-FEDERATION-REVOCATION-ACK-V1")
        self.assertEqual(transcript.decode("utf-8"), fixture["signing_transcript"])


if __name__ == "__main__":
    unittest.main()
