"""Bounded Termux HTTP adapter for authenticated federation revocations.

TLS termination, bridge authentication and issuer-authority resolution are injected
by the host runtime. This adapter never treats transport authentication as proof
of revocation authority; the trust registry independently verifies the issuer.
"""
from __future__ import annotations

import base64
import hashlib
import json
import re
import time
import uuid
from dataclasses import dataclass
from typing import Callable

from orion_federation import FederatedDevice
from orion_federation_revocation_wire import decode_revocation, apply_revocation_wire

MAX_REVOCATION_REQUEST_BYTES = 16 * 1024
MAX_REVOCATION_ACK_BYTES = 4 * 1024
ACK_DOMAIN = "ORION-FEDERATION-REVOCATION-ACK-V1"
RESULTS = frozenset({
    "APPLIED", "ALREADY_APPLIED", "STALE_REGISTRY_VERSION",
    "NOT_FOUND", "ALREADY_REVOKED", "REJECTED",
})


def _canonical(value: dict) -> bytes:
    return json.dumps(value, ensure_ascii=False, sort_keys=True,
                      separators=(",", ":"), allow_nan=False).encode("utf-8")


@dataclass(frozen=True)
class RevocationHttpResponse:
    status_code: int
    content_type: str
    body: bytes


def revocation_ack_payload(*, ack_id: str, event_id: str, event_fingerprint: str,
                           issuer_device_id: str, target_device_id: str,
                           target_key_id: str, responder_device_id: str,
                           responder_key_id: str, registry_version: int,
                           result: str, issued_at: int) -> bytes:
    if (not isinstance(ack_id, str) or str(uuid.UUID(ack_id)) != ack_id
        or not isinstance(event_id, str) or str(uuid.UUID(event_id)) != event_id
        or not re.fullmatch(r"[a-f0-9]{64}", event_fingerprint)
        or not re.fullmatch(r"[A-Za-z0-9._-]{8,80}", issuer_device_id)
        or not re.fullmatch(r"[A-Za-z0-9._-]{8,80}", target_device_id)
        or not re.fullmatch(r"[a-f0-9]{64}", target_key_id)
        or not re.fullmatch(r"[A-Za-z0-9._-]{8,80}", responder_device_id)
        or not re.fullmatch(r"[a-f0-9]{64}", responder_key_id)
        or type(registry_version) is not int or registry_version <= 0
        or result not in RESULTS or type(issued_at) is not int or issued_at <= 0):
        raise ValueError("Invalid revocation ACK fields")
    return "\n".join((
        ACK_DOMAIN, ack_id, event_id, event_fingerprint, issuer_device_id,
        target_device_id, target_key_id, responder_device_id, responder_key_id,
        str(registry_version), result, str(issued_at),
    )).encode("utf-8")


class OrionFederationRevocationHttpsHandler:
    """One-request handler; host must call only after applying TLS and body framing."""

    def __init__(self, *, registry, verify_issuer_authority,
                 verify_signature, authenticate_request: Callable[[], bool],
                 ack_signer: Callable[[bytes], bytes], ack_signer_device, now_seconds=None):
        if (registry is None or not callable(verify_issuer_authority)
            or not callable(verify_signature) or not callable(authenticate_request)
            or not callable(ack_signer) or not isinstance(ack_signer_device, FederatedDevice)
            or not ack_signer_device.valid()):
            raise ValueError("Revocation HTTP handler requires explicit trust/auth/signing adapters")
        self.registry = registry
        self.verify_issuer_authority = verify_issuer_authority
        self.verify_signature = verify_signature
        self.authenticate_request = authenticate_request
        self.ack_signer = ack_signer
        self.ack_signer_device = ack_signer_device
        self.now_seconds = now_seconds or (lambda: int(time.time()))

    def handle(self, raw_body: bytes) -> RevocationHttpResponse:
        if (not isinstance(raw_body, bytes) or not raw_body or
                len(raw_body) > MAX_REVOCATION_REQUEST_BYTES):
            return self._error(
                413 if isinstance(raw_body, bytes) and
                len(raw_body) > MAX_REVOCATION_REQUEST_BYTES else 400
            )
        try:
            if self.authenticate_request() is not True:
                return self._error(401)
        except Exception:
            return self._error(401)
        return self._handle_authenticated(raw_body)

    def _handle_authenticated(self, raw_body: bytes) -> RevocationHttpResponse:
        """Internal transport entry after the HTTPS adapter verifies its bearer token."""
        if (not isinstance(raw_body, bytes) or not raw_body or
                len(raw_body) > MAX_REVOCATION_REQUEST_BYTES):
            return self._error(
                413 if isinstance(raw_body, bytes) and
                len(raw_body) > MAX_REVOCATION_REQUEST_BYTES else 400
            )
        try:
            event = decode_revocation(raw_body)
            now = self.now_seconds()
            result = apply_revocation_wire(
                raw_body, registry=self.registry,
                verify_issuer_authority=self.verify_issuer_authority,
                verify_signature=self.verify_signature,
                now_seconds=now,
            )
            if result not in RESULTS:
                return self._error(409)
            ack_id = str(uuid.uuid4())
            fingerprint = hashlib.sha256(raw_body).hexdigest()
            payload = revocation_ack_payload(
                ack_id=ack_id, event_id=event.event_id,
                event_fingerprint=fingerprint,
                issuer_device_id=event.issuer.device_id,
                target_device_id=event.target_device_id,
                target_key_id=event.target_signing_key_id,
                responder_device_id=self.ack_signer_device.device_id,
                responder_key_id=self.ack_signer_device.signing_key_id,
                registry_version=event.registry_version,
                result=result, issued_at=now,
            )
            signature = self.ack_signer(payload)
            if not isinstance(signature, bytes) or len(signature) != 64:
                return self._error(503)
            response = _canonical({
                "protocol": "ORION-FEDERATION-REVOCATION-ACK",
                "version": 1, "ack_id": ack_id, "event_id": event.event_id,
                "event_fingerprint": fingerprint,
                "issuer_device_id": event.issuer.device_id,
                "target_device_id": event.target_device_id,
                "target_signing_key_id": event.target_signing_key_id,
                "responder_device_id": self.ack_signer_device.device_id,
                "responder_signing_key_id": self.ack_signer_device.signing_key_id,
                "registry_version": event.registry_version,
                "result": result, "issued_at": now,
                "signature_base64": base64.b64encode(signature).decode("ascii"),
            })
            if len(response) > MAX_REVOCATION_ACK_BYTES:
                return self._error(503)
            return RevocationHttpResponse(200, "application/orion-revocation-ack+json", response)
        except PermissionError:
            return self._error(403)
        except (ValueError, TypeError, KeyError):
            return self._error(400)
        except Exception:
            # No exception detail is reflected to the unauthenticated caller.
            return self._error(503)

    @staticmethod
    def _error(status: int) -> RevocationHttpResponse:
        return RevocationHttpResponse(status, "application/octet-stream", b"")
