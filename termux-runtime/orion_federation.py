"""Device trust and anti-replay primitives for ORION sync.

Cryptographic key custody and signature operations are injected by the host.
This module stores public-key identities only; it never generates or exports
private keys.
"""
from __future__ import annotations

import hashlib
import threading
from dataclasses import dataclass


@dataclass(frozen=True)
class FederatedDevice:
    device_id: str
    name: str
    public_key: bytes

    @property
    def signing_key_id(self) -> str:
        return hashlib.sha256(self.public_key).hexdigest()

    def valid(self) -> bool:
        return (
            isinstance(self.device_id, str) and 1 <= len(self.device_id) <= 128
            and isinstance(self.name, str) and 1 <= len(self.name.strip()) <= 128
            and isinstance(self.public_key, bytes) and 16 <= len(self.public_key) <= 4096
        )


class PeerTrustStore:
    """In-memory pin set; production hosts must persist it in protected storage."""

    def __init__(self):
        self._devices: dict[tuple[str, str], FederatedDevice] = {}
        self._lock = threading.RLock()

    def trust(self, device: FederatedDevice) -> None:
        if not isinstance(device, FederatedDevice) or not device.valid():
            raise ValueError("Identité d'appareil invalide.")
        with self._lock:
            self._devices[(device.device_id, device.signing_key_id)] = device

    def revoke(self, device_id: str, key_id: str) -> bool:
        with self._lock:
            return self._devices.pop((device_id, key_id), None) is not None

    def is_trusted(self, device_id: str, key_id: str) -> bool:
        with self._lock:
            return (device_id, key_id) in self._devices

    def get_trusted_device(self, device_id: str, key_id: str) -> FederatedDevice | None:
        with self._lock:
            return self._devices.get((device_id, key_id))


class ReplayGuard:
    """Rejects repeated or out-of-order sequence numbers per peer and session."""

    def __init__(self):
        self._highest: dict[tuple[str, str], int] = {}
        self._lock = threading.Lock()

    def accept(self, device_id: str, session_id: str, sequence: int) -> bool:
        if (
            not device_id
            or not isinstance(session_id, str)
            or not 16 <= len(session_id) <= 128
            or not isinstance(sequence, int)
            or isinstance(sequence, bool)
            or sequence < 0
        ):
            return False
        key = (device_id, session_id)
        with self._lock:
            previous = self._highest.get(key, -1)
            if sequence <= previous:
                return False
            self._highest[key] = sequence
            return True
