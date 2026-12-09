import hashlib
import uuid

import pytest

from orion_federation import FederatedDevice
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


def test_revocation_wire_round_trip_is_canonical_and_preserves_transcript():
    event = _event()
    raw = encode_revocation(event)
    restored = decode_revocation(raw)
    assert restored == event
    assert restored.signing_payload() == event.signing_payload()
    assert encode_revocation(restored) == raw


def test_revocation_wire_rejects_noncanonical_and_duplicate_fields():
    raw = encode_revocation(_event())
    with pytest.raises(ValueError):
        decode_revocation(raw + b" ")
    with pytest.raises(ValueError):
        decode_revocation(raw.replace(b'"version":1', b'"version":1,"version":1'))


def test_revocation_wire_apply_delegates_only_decoded_signed_fields():
    event = _event()
    raw = encode_revocation(event)

    class Registry:
        def apply_signed_revocation(self, **kwargs):
            assert kwargs["issuer"] == event.issuer
            assert kwargs["target_device_id"] == event.target_device_id
            assert kwargs["target_key_id"] == event.target_signing_key_id
            assert kwargs["event_id"] == event.event_id
            assert kwargs["signature"] == event.signature
            assert kwargs["verify_issuer_authority"](event.issuer) is True
            assert kwargs["verify_signature"](event.issuer, event.signing_payload(), event.signature) is True
            return "APPLIED"

    assert apply_revocation_wire(
        raw, registry=Registry(),
        verify_issuer_authority=lambda issuer: issuer == event.issuer,
        verify_signature=lambda issuer, payload, signature:
            issuer == event.issuer and payload == event.signing_payload() and signature == event.signature,
        now_seconds=event.issued_at,
    ) == "APPLIED"
