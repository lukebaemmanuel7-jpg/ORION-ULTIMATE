"""Strict cross-platform JSON envelope for signed federation revocations.

The signature transcript remains ORION-FEDERATION-REVOCATION-V1 (newline
separated); this module only transports the already-signed statement.
"""
from __future__ import annotations

import base64
import json
import re
import uuid
from dataclasses import dataclass

from orion_federation import FederatedDevice

MAX_BYTES = 16 * 1024
_DEVICE = re.compile(r"[A-Za-z0-9._-]{8,80}")
_KEY = re.compile(r"[a-f0-9]{64}")


def _canonical(value: dict) -> bytes:
    return json.dumps(value, ensure_ascii=False, sort_keys=True,
                      separators=(",", ":"), allow_nan=False).encode("utf-8")


def _unique(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError("Champ JSON dupliqué.")
        result[key] = value
    return result


def _b64(value: bytes) -> str:
    return base64.b64encode(value).decode("ascii")


def _unb64(value: object, *, minimum: int, maximum: int) -> bytes:
    if not isinstance(value, str):
        raise ValueError("Base64 invalide.")
    raw = base64.b64decode(value, validate=True)
    if _b64(raw) != value or not minimum <= len(raw) <= maximum:
        raise ValueError("Base64 non canonique ou taille invalide.")
    return raw


@dataclass(frozen=True)
class FederationRevocationWire:
    issuer: FederatedDevice
    target_device_id: str
    target_signing_key_id: str
    event_id: str
    registry_version: int
    issued_at: int
    signature: bytes

    def signing_payload(self) -> bytes:
        if (not self.issuer.valid() or not _DEVICE.fullmatch(self.target_device_id)
            or not _KEY.fullmatch(self.target_signing_key_id)
            or not isinstance(self.event_id, str)
            or str(uuid.UUID(self.event_id)) != self.event_id
            or type(self.registry_version) is not int or self.registry_version <= 0
            or type(self.issued_at) is not int or self.issued_at <= 0
            or not isinstance(self.signature, bytes) or len(self.signature) != 64
            or (self.issuer.device_id == self.target_device_id
                and self.issuer.signing_key_id == self.target_signing_key_id)):
            raise ValueError("Événement de révocation invalide.")
        return "\n".join((
            "ORION-FEDERATION-REVOCATION-V1", self.issuer.device_id,
            self.issuer.signing_key_id, self.target_device_id,
            self.target_signing_key_id, self.event_id,
            str(self.registry_version), str(self.issued_at),
        )).encode("utf-8")


def encode_revocation(event: FederationRevocationWire) -> bytes:
    event.signing_payload()
    issuer = event.issuer
    value = {
        "format": "ORION-FEDERATION-REVOCATION",
        "version": 1,
        "issuer": {
            "device_id": issuer.device_id,
            "display_name": issuer.display_name,
            "signing_key_id": issuer.signing_key_id,
            "signing_public_key_base64": _b64(issuer.signing_public_key),
            "protocol_version": issuer.protocol_version,
            "key_agreement_public_key_base64": _b64(issuer.key_agreement_public_key),
        },
        "target_device_id": event.target_device_id,
        "target_signing_key_id": event.target_signing_key_id,
        "event_id": event.event_id,
        "registry_version": event.registry_version,
        "issued_at": event.issued_at,
        "signature_base64": _b64(event.signature),
    }
    raw = _canonical(value)
    if len(raw) > MAX_BYTES:
        raise ValueError("Événement de révocation trop volumineux.")
    return raw


def decode_revocation(raw: bytes) -> FederationRevocationWire:
    if not isinstance(raw, bytes) or not 1 <= len(raw) <= MAX_BYTES:
        raise ValueError("Taille d'événement invalide.")
    try:
        value = json.loads(raw.decode("utf-8"), object_pairs_hook=_unique)
        fields = {"format", "version", "issuer", "target_device_id",
                  "target_signing_key_id", "event_id", "registry_version",
                  "issued_at", "signature_base64"}
        if not isinstance(value, dict) or set(value) != fields:
            raise ValueError("Schéma de révocation invalide.")
        issuer_data = value["issuer"]
        issuer_fields = {"device_id", "display_name", "signing_key_id",
                         "signing_public_key_base64", "protocol_version",
                         "key_agreement_public_key_base64"}
        if not isinstance(issuer_data, dict) or set(issuer_data) != issuer_fields:
            raise ValueError("Identité émettrice invalide.")
        if value["format"] != "ORION-FEDERATION-REVOCATION" or type(value["version"]) is not int or value["version"] != 1:
            raise ValueError("Version de révocation non prise en charge.")
        if type(issuer_data["protocol_version"]) is not int:
            raise ValueError("Version d'identité invalide.")
        issuer = FederatedDevice(
            issuer_data["device_id"], issuer_data["display_name"],
            _unb64(issuer_data["signing_public_key_base64"], minimum=1, maximum=512),
            issuer_data["protocol_version"],
            _unb64(issuer_data["key_agreement_public_key_base64"], minimum=0, maximum=256),
        )
        event = FederationRevocationWire(
            issuer, value["target_device_id"], value["target_signing_key_id"],
            value["event_id"], value["registry_version"], value["issued_at"],
            _unb64(value["signature_base64"], minimum=64, maximum=64),
        )
        event.signing_payload()
        if _canonical(value) != raw:
            raise ValueError("JSON de révocation non canonique.")
        return event
    except (UnicodeDecodeError, json.JSONDecodeError, TypeError, KeyError, ValueError) as exc:
        raise ValueError("Enveloppe de révocation malformée.") from exc


def apply_revocation_wire(raw: bytes, *, registry, verify_issuer_authority,
                          verify_signature, now_seconds: int | None = None) -> str:
    """Decode, authenticate and atomically apply through the durable trust registry."""
    event = decode_revocation(raw)
    return registry.apply_signed_revocation(
        issuer=event.issuer,
        target_device_id=event.target_device_id,
        target_key_id=event.target_signing_key_id,
        event_id=event.event_id,
        registry_version=event.registry_version,
        issued_at=event.issued_at,
        signature=event.signature,
        verify_issuer_authority=verify_issuer_authority,
        verify_signature=verify_signature,
        now_seconds=now_seconds,
    )
