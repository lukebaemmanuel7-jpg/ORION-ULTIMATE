import base64
import json
import unittest
import uuid

from orion_federation import FederatedDevice
from orion_federation_revocation_wire import FederationRevocationWire, encode_revocation
from orion_federation_revocation_https_handler import (
    MAX_REVOCATION_REQUEST_BYTES, OrionFederationRevocationHttpsHandler,
    revocation_ack_payload,
)


class _Registry:
    def __init__(self, result="APPLIED"):
        self.result = result
        self.calls = []

    def apply_signed_revocation(self, **kwargs):
        self.calls.append(kwargs)
        self.assertion = kwargs["verify_issuer_authority"](kwargs["issuer"])
        self.signature_assertion = kwargs["verify_signature"](
            kwargs["issuer"],
            b"ORION-FEDERATION-REVOCATION-V1",
            kwargs["signature"],
        )
        return self.result


def _request():
    issuer = FederatedDevice("issuer-device", "ORION admin", b"issuer-public-key")
    event = FederationRevocationWire(
        issuer, "target-device", "a" * 64, str(uuid.uuid4()), 3, 1000, b"s" * 64
    )
    return encode_revocation(event)


class RevocationHttpsHandlerTest(unittest.TestCase):
    def test_authenticated_request_returns_bound_signed_ack(self):
        registry = _Registry()
        signed = []
        handler = OrionFederationRevocationHttpsHandler(
            registry=registry,
            verify_issuer_authority=lambda issuer: issuer.device_id == "issuer-device",
            verify_signature=lambda issuer, payload, signature: signature == b"s" * 64,
            authenticate_request=lambda: True,
            ack_signer=lambda payload: signed.append(payload) or b"a" * 64,
            ack_signer_device=FederatedDevice("termux-device", "ORION Termux", b"termux-public-key"),
            now_seconds=lambda: 1001,
        )
        raw = _request()
        response = handler.handle(raw)
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.content_type, "application/orion-revocation-ack+json")
        ack = json.loads(response.body.decode("utf-8"))
        self.assertEqual(ack["event_fingerprint"], __import__("hashlib").sha256(raw).hexdigest())
        self.assertEqual(ack["result"], "APPLIED")
        self.assertEqual(base64.b64decode(ack["signature_base64"]), b"a" * 64)
        self.assertEqual(len(signed), 1)
        expected_payload = "\\n".join((
            "ORION-FEDERATION-REVOCATION-ACK-V1",
            ack["ack_id"], ack["event_id"], ack["event_fingerprint"],
            "issuer-device", "target-device", "a" * 64,
            "termux-device",
            __import__("hashlib").sha256(b"termux-public-key").hexdigest(),
            "3", "APPLIED", "1001",
        )).encode("utf-8")
        self.assertEqual(signed[0], expected_payload)
        self.assertEqual(len(registry.calls), 1)

    def test_bridge_authentication_is_required_before_registry(self):
        registry = _Registry()
        handler = OrionFederationRevocationHttpsHandler(
            registry=registry, verify_issuer_authority=lambda _: True,
            verify_signature=lambda *_: True, authenticate_request=lambda: False,
            ack_signer=lambda _: b"a" * 64,
            ack_signer_device=FederatedDevice("termux-device", "ORION Termux", b"termux-public-key"),
            now_seconds=lambda: 1001,
        )
        self.assertEqual(handler.handle(_request()).status_code, 401)
        self.assertEqual(registry.calls, [])

    def test_oversized_body_is_rejected(self):
        registry = _Registry()
        handler = OrionFederationRevocationHttpsHandler(
            registry=registry, verify_issuer_authority=lambda _: True,
            verify_signature=lambda *_: True, authenticate_request=lambda: True,
            ack_signer=lambda _: b"a" * 64,
            ack_signer_device=FederatedDevice("termux-device", "ORION Termux", b"termux-public-key"),
        )
        response = handler.handle(b"x" * (MAX_REVOCATION_REQUEST_BYTES + 1))
        self.assertEqual(response.status_code, 413)
        self.assertEqual(registry.calls, [])

    def test_ack_transcript_binds_target_and_result(self):
        payload = revocation_ack_payload(
            ack_id=str(uuid.uuid4()), event_id=str(uuid.uuid4()),
            event_fingerprint="b" * 64, issuer_device_id="issuer-device",
            target_device_id="target-device", target_key_id="c" * 64,
            responder_device_id="termux-device", responder_key_id="d" * 64,
            registry_version=4, result="ALREADY_APPLIED", issued_at=1002,
        )
        self.assertIn(b"target-device", payload)
        self.assertIn(b"ALREADY_APPLIED", payload)
        with self.assertRaises(ValueError):
            revocation_ack_payload(
                ack_id=str(uuid.uuid4()), event_id=str(uuid.uuid4()),
                event_fingerprint="b" * 64, issuer_device_id="issuer-device",
                target_device_id="target-device", target_key_id="c" * 64,
                responder_device_id="termux-device", responder_key_id="d" * 64,
                registry_version=4, result="HTTP_200", issued_at=1002,
            )


if __name__ == "__main__":
    unittest.main()
