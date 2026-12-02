"""Device identity, pinned peer trust and replay protection for ORION sync."""
from __future__ import annotations
from dataclasses import dataclass
from threading import RLock

@dataclass(frozen=True)
class FederatedDevice:
    device_id: str
    display_name: str
    signing_public_key: bytes
    signing_key_id: str = "default"

    def valid(self) -> bool:
        return (
            isinstance(self.device_id, str) and 1 <= len(self.device_id) <= 128
            and isinstance(self.display_name, str) and 1 <= len(self.display_name) <= 120
            and isinstance(self.signing_key_id, str) and 1 <= len(self.signing_key_id) <= 128
            and isinstance(self.signing_public_key, bytes) and 16 <= len(self.signing_public_key) <= 4096
        )

class PeerTrustStore:
    """In-memory pin store. Production adapters must persist pins securely."""
    def __init__(self):
        self._peers = {}
        self._lock = RLock()

    def trust(self, device: FederatedDevice) -> None:
        if not isinstance(device, FederatedDevice) or not device.valid():
            raise ValueError("Identité d'appareil invalide.")
        with self._lock:
            self._peers[(device.device_id, device.signing_key_id)] = device

    def revoke(self, device_id: str, key_id: str) -> bool:
        with self._lock:
            return self._peers.pop((device_id, key_id), None) is not None

    def is_trusted(self, device_id: str, key_id: str) -> bool:
        with self._lock:
            return (device_id, key_id) in self._peers

    def get_trusted_device(self, device_id: str, key_id: str):
        with self._lock:
            return self._peers.get((device_id, key_id))

class ReplayGuard:
    """Rejects duplicate or stale sequence numbers per peer and session."""
    def __init__(self):
        self._highest = {}
        self._lock = RLock()

    def accept(self, device_id: str, session_id: str, sequence: int) -> bool:
        if not device_id or not session_id or not isinstance(sequence, int) or sequence < 0:
            return False
        key = (device_id, session_id)
        with self._lock:
            previous = self._highest.get(key, -1)
            if sequence <= previous:
                return False
            self._highest[key] = sequence
            return True
