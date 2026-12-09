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
