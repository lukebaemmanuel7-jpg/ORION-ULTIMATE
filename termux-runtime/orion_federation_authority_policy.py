"""Explicit fail-closed policy for federated administrative authorities.

This module deliberately does not enroll, discover, or promote authorities.
The deployment must provision pinned records from an independently trusted
administrative channel. Synchronization permissions are never consulted.
"""
from __future__ import annotations

import hashlib
import hmac
import re
import time
from dataclasses import dataclass
from typing import Callable, Iterable

from orion_federation import FederatedDevice

AUTHORITY_REVOCATION = "federation:revoke"


@dataclass(frozen=True)
class PinnedFederationAuthority:
    device_id: str
    signing_key_id: str
    public_key_sha256: str
    capabilities: frozenset[str]
    not_before: int
    expires_at: int

    def valid(self) -> bool:
        return (
            isinstance(self.device_id, str)
            and 8 <= len(self.device_id) <= 80
            and isinstance(self.signing_key_id, str)
            and re.fullmatch(r"[0-9a-f]{64}", self.signing_key_id) is not None
            and isinstance(self.public_key_sha256, str)
            and re.fullmatch(r"[0-9a-f]{64}", self.public_key_sha256) is not None
            and isinstance(self.capabilities, frozenset)
            and bool(self.capabilities)
            and self.capabilities.issubset({AUTHORITY_REVOCATION})
            and type(self.not_before) is int and self.not_before > 0
            and type(self.expires_at) is int and self.expires_at > self.not_before
        )


class OrionFederationAuthorityPolicy:
    """Exact-key allowlist; caller owns secure provisioning and persistence.

    A matching device ID alone is insufficient: key ID and SHA-256 of the
    exact public-key bytes must also match. Expired, not-yet-valid, malformed,
    duplicate, and unprovisioned records fail closed.
    """

    def __init__(
        self,
        authorities: Iterable[PinnedFederationAuthority],
        *,
        now_seconds: Callable[[], int] | None = None,
    ):
        records = tuple(authorities)
        if any(not isinstance(item, PinnedFederationAuthority) or not item.valid()
               for item in records):
            raise ValueError("Enregistrement d'autorité fédérée invalide.")
        ids = [item.device_id for item in records]
        if len(ids) != len(set(ids)):
            raise ValueError("Identité d'autorité dupliquée.")
        self._authorities = {item.device_id: item for item in records}
        self._now = now_seconds or (lambda: int(time.time()))

    def allows(self, device: FederatedDevice, capability: str) -> bool:
        if not isinstance(device, FederatedDevice) or not device.valid():
            return False
        if capability != AUTHORITY_REVOCATION:
            return False
        record = self._authorities.get(device.device_id)
        if record is None or capability not in record.capabilities:
            return False
        now = self._now()
        if type(now) is not int or not record.not_before <= now < record.expires_at:
            return False
        actual_key_id = device.signing_key_id
        actual_fingerprint = hashlib.sha256(device.signing_public_key).hexdigest()
        return (
            hmac.compare_digest(record.signing_key_id, actual_key_id)
            and hmac.compare_digest(record.public_key_sha256, actual_fingerprint)
        )

    def verify_revocation_issuer(self, device: FederatedDevice) -> bool:
        """Drop-in callback for OrionAuthenticatedTrustRegistry."""
        return self.allows(device, AUTHORITY_REVOCATION)

    @property
    def authority_device_ids(self) -> tuple[str, ...]:
        return tuple(sorted(self._authorities))



MAX_AUTHORITY_MANIFEST_BYTES = 64 * 1024
MAX_PINNED_AUTHORITIES = 32


def _reject_duplicate_json_keys(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError("Clé JSON dupliquée dans le manifeste d'autorité.")
        result[key] = value
    return result


def decode_signed_authority_manifest(
    raw_manifest: bytes,
    *,
    verify_root_signature: Callable[[bytes, bytes], bool],
    now_seconds: Callable[[], int] | None = None,
) -> OrionFederationAuthorityPolicy:
    """Load a root-signed authority allowlist; the root key is supplied out of band.

    Envelope: {"payload": <object>, "signature_base64": <base64>}.
    The signature covers canonical UTF-8 JSON of payload, not the envelope.
    The manifest cannot introduce its own root key or grant capabilities other
    than federation:revoke. Duplicate JSON keys and unknown fields are rejected.
    """
    import base64
    import binascii
    import json

    if (not isinstance(raw_manifest, bytes) or not raw_manifest
        or len(raw_manifest) > MAX_AUTHORITY_MANIFEST_BYTES
        or not callable(verify_root_signature)):
        raise ValueError("Manifeste d'autorité absent, trop volumineux ou vérificateur invalide.")

    try:
        envelope = json.loads(
            raw_manifest.decode("utf-8"),
            object_pairs_hook=_reject_duplicate_json_keys,
            parse_constant=lambda _value: (_ for _ in ()).throw(ValueError("Constante JSON interdite.")),
        )
    except (UnicodeDecodeError, json.JSONDecodeError, ValueError):
        raise ValueError("Manifeste d'autorité JSON invalide.") from None

    if not isinstance(envelope, dict) or set(envelope) != {"payload", "signature_base64"}:
        raise ValueError("Enveloppe du manifeste d'autorité invalide.")
    payload = envelope["payload"]
    encoded_signature = envelope["signature_base64"]
    if not isinstance(payload, dict) or not isinstance(encoded_signature, str):
        raise ValueError("Contenu signé du manifeste invalide.")

    try:
        signature = base64.b64decode(encoded_signature, validate=True)
    except (ValueError, binascii.Error):
        raise ValueError("Signature du manifeste mal encodée.") from None
    if not 32 <= len(signature) <= 512:
        raise ValueError("Taille de signature du manifeste invalide.")
    if base64.b64encode(signature).decode("ascii") != encoded_signature:
        raise ValueError("Signature du manifeste non canonique.")

    if set(payload) != {"schema_version", "authorities"} or type(payload["schema_version"]) is not int or payload["schema_version"] != 1:
        raise ValueError("Version ou champs du manifeste d'autorité non pris en charge.")
    entries = payload["authorities"]
    if not isinstance(entries, list) or len(entries) > MAX_PINNED_AUTHORITIES:
        raise ValueError("Liste des autorités absente ou trop volumineuse.")

    canonical_payload = __import__("json").dumps(
        payload, ensure_ascii=False, sort_keys=True,
        separators=(",", ":"), allow_nan=False,
    ).encode("utf-8")
    try:
        verified = verify_root_signature(canonical_payload, signature)
    except Exception:
        verified = False
    if verified is not True:
        raise PermissionError("Signature de la racine d'autorité invalide.")

    records = []
    expected_fields = {
        "device_id", "signing_key_id", "public_key_sha256",
        "capabilities", "not_before", "expires_at",
    }
    for entry in entries:
        if not isinstance(entry, dict) or set(entry) != expected_fields:
            raise ValueError("Enregistrement d'autorité incomplet ou contenant des champs inconnus.")
        capabilities = entry["capabilities"]
        if (not isinstance(capabilities, list)
            or any(not isinstance(item, str) for item in capabilities)
            or len(capabilities) != len(set(capabilities))):
            raise ValueError("Capacités d'autorité invalides ou dupliquées.")
        records.append(PinnedFederationAuthority(
            device_id=entry["device_id"],
            signing_key_id=entry["signing_key_id"],
            public_key_sha256=entry["public_key_sha256"],
            capabilities=frozenset(capabilities),
            not_before=entry["not_before"],
            expires_at=entry["expires_at"],
        ))
    return OrionFederationAuthorityPolicy(records, now_seconds=now_seconds)
