"""Termux-side federation primitives matching the shared ORION policy.

No networking, key generation, private-key storage, or automatic trust-on-first-use
is performed here. Protocol-v2 platform adapters inject a P-256 ECDSA/SHA-256
verifier using the canonical 64-byte low-S r||s signature representation and
a durable peer trust store.
"""
from __future__ import annotations

from dataclasses import dataclass
from enum import Enum
from hashlib import sha256
import re
import secrets
import time
import uuid
from typing import Callable, Mapping


DEVICE_ID = re.compile(r"[A-Za-z0-9._-]{8,80}")
KEY_ID = re.compile(r"[a-f0-9]{64}")
MAX_INVITATION_SECONDS = 300
NONCE_BYTES = 32


def _valid_p256_public_key(encoded: bytes) -> bool:
    if not isinstance(encoded, bytes) or not 80 <= len(encoded) <= 256:
        return False
    try:
        from cryptography.hazmat.primitives import serialization
        from cryptography.hazmat.primitives.asymmetric import ec
        key = serialization.load_der_public_key(encoded)
        return isinstance(key, ec.EllipticCurvePublicKey) and isinstance(key.curve, ec.SECP256R1)
    except (TypeError, ValueError):
        return False


@dataclass(frozen=True)
class FederatedDevice:
    device_id: str
    display_name: str
    signing_public_key: bytes
    protocol_version: int = 1
    key_agreement_public_key: bytes = b""

    @property
    def signing_key_id(self) -> str:
        return sha256(self.signing_public_key).hexdigest()

    def valid(self) -> bool:
        return bool(
            isinstance(self.device_id, str) and DEVICE_ID.fullmatch(self.device_id)
            and isinstance(self.display_name, str)
            and isinstance(self.signing_public_key, bytes)
            and isinstance(self.protocol_version, int) and not isinstance(self.protocol_version, bool)
            and 1 <= len(self.display_name) <= 80
            and not any(ord(c) < 32 or ord(c) == 127 for c in self.display_name)
            and 1 <= len(self.signing_public_key) <= 512
            and self.protocol_version in (1, 2)
            and (
                (self.protocol_version == 1 and self.key_agreement_public_key == b"")
                or (self.protocol_version == 2 and _valid_p256_public_key(self.key_agreement_public_key))
            )
        )


@dataclass(frozen=True)
class PairingInvitation:
    initiator: FederatedDevice
    invitation_id: str
    nonce: bytes
    created_at: int
    expires_at: int

    @classmethod
    def create(cls, device: FederatedDevice, now: int | None = None):
        if not device.valid():
            raise ValueError("Invalid local device identity")
        if now is not None and (
            isinstance(now, bool) or not isinstance(now, int) or now <= 0
        ):
            raise ValueError("Invalid invitation timestamp")
        timestamp = int(time.time()) if now is None else now
        return cls(device, str(uuid.uuid4()), secrets.token_bytes(NONCE_BYTES),
                   timestamp, timestamp + MAX_INVITATION_SECONDS)

    def valid(self, now: int | None = None) -> bool:
        if now is not None and (isinstance(now, bool) or not isinstance(now, int) or now < 0):
            return False
        timestamp = int(time.time()) if now is None else now
        try:
            uuid.UUID(self.invitation_id)
        except (ValueError, TypeError, AttributeError):
            return False
        return bool(
            isinstance(self.nonce, bytes)
            and isinstance(self.created_at, int) and not isinstance(self.created_at, bool)
            and isinstance(self.expires_at, int) and not isinstance(self.expires_at, bool)
            and isinstance(self.initiator, FederatedDevice) and self.initiator.valid()
            and len(self.nonce) == NONCE_BYTES
            and self.created_at > 0 and self.expires_at > self.created_at
            and self.expires_at - self.created_at <= MAX_INVITATION_SECONDS
            and self.created_at <= timestamp <= self.expires_at
        )


@dataclass(frozen=True)
class PairingChallenge:
    invitation_id: str
    responder: FederatedDevice
    challenge_nonce: bytes
    signature: bytes
    initiator_signature: bytes


class PairingStatus(str, Enum):
    CHALLENGE_VALID = "challenge_valid"
    APPROVAL_REQUIRED = "approval_required"
    PAIRED = "paired"
    REJECTED = "rejected"
    EXPIRED = "expired"


@dataclass(frozen=True)
class PairingResult:
    status: PairingStatus
    reason: str


class PeerTrustStore:
    """Contract for a durable platform trust store; keys are public only."""
    def is_trusted(self, device_id: str, key_id: str) -> bool:
        raise NotImplementedError

    def pin(self, device: FederatedDevice) -> bool:
        raise NotImplementedError

    def revoke(self, device_id: str, explicitly_approved: bool) -> bool:
        raise NotImplementedError


def pairing_payload(invitation: PairingInvitation, responder: FederatedDevice,
                    challenge_nonce: bytes) -> bytes:
    if (not invitation.initiator.valid() or not responder.valid()
        or not isinstance(challenge_nonce, bytes) or len(challenge_nonce) != NONCE_BYTES):
        raise ValueError("Invalid pairing material")
    if invitation.initiator.protocol_version != responder.protocol_version:
        raise ValueError("Les deux appareils doivent partager la même version de protocole.")
    if responder.protocol_version == 1:
        fields = (
            "ORION-PAIR-V1", invitation.invitation_id,
            invitation.initiator.device_id, invitation.initiator.signing_key_id,
            responder.device_id, responder.signing_key_id,
            invitation.nonce.hex(), challenge_nonce.hex(),
        )
    else:
        fields = (
            "ORION-PAIR-V2", invitation.invitation_id,
            invitation.initiator.device_id, invitation.initiator.signing_key_id,
            sha256(invitation.initiator.key_agreement_public_key).hexdigest(),
            responder.device_id, responder.signing_key_id,
            sha256(responder.key_agreement_public_key).hexdigest(),
            invitation.nonce.hex(), challenge_nonce.hex(),
        )
    return "\n".join(fields).encode("utf-8")


def pairing_initiator_proof_payload(invitation: PairingInvitation, responder: FederatedDevice,
                                       challenge_nonce: bytes) -> bytes:
    if (not invitation.initiator.valid() or not responder.valid()
        or invitation.initiator.protocol_version != responder.protocol_version
        or not isinstance(challenge_nonce, bytes) or len(challenge_nonce) != NONCE_BYTES):
        raise ValueError("Invalid pairing proof material")
    if responder.protocol_version == 1:
        fields = (
            "ORION-PAIR-INIT-V1", invitation.invitation_id,
            invitation.initiator.device_id, invitation.initiator.signing_key_id,
            responder.device_id, responder.signing_key_id,
            invitation.nonce.hex(), challenge_nonce.hex(),
        )
    else:
        fields = (
            "ORION-PAIR-INIT-V2", invitation.invitation_id,
            invitation.initiator.device_id, invitation.initiator.signing_key_id,
            sha256(invitation.initiator.key_agreement_public_key).hexdigest(),
            responder.device_id, responder.signing_key_id,
            sha256(responder.key_agreement_public_key).hexdigest(),
            invitation.nonce.hex(), challenge_nonce.hex(),
        )
    return "\n".join(fields).encode("utf-8")


def verify_pairing(invitation: PairingInvitation, challenge: PairingChallenge, *,
                   verifier: Callable[[FederatedDevice, bytes, bytes], bool],
                   trust_store: PeerTrustStore, explicit_approval: bool,
                   now: int | None = None) -> PairingResult:
    if not invitation.valid(now):
        return PairingResult(PairingStatus.EXPIRED, "Invitation expirée ou invalide.")
    if (challenge.invitation_id != invitation.invitation_id or
        not challenge.responder.valid() or
        not isinstance(challenge.challenge_nonce, bytes) or len(challenge.challenge_nonce) != NONCE_BYTES or
        not isinstance(challenge.signature, bytes) or len(challenge.signature) != 64 or
        not isinstance(challenge.initiator_signature, bytes) or len(challenge.initiator_signature) != 64):
        return PairingResult(PairingStatus.REJECTED, "Challenge malformé.")
    if challenge.responder.protocol_version != invitation.initiator.protocol_version:
        return PairingResult(PairingStatus.REJECTED, "Versions de protocole incompatibles.")
    try:
        payload = pairing_payload(invitation, challenge.responder, challenge.challenge_nonce)
        initiator_payload = pairing_initiator_proof_payload(
            invitation, challenge.responder, challenge.challenge_nonce
        )
        if (verifier(invitation.initiator, initiator_payload, challenge.initiator_signature) is not True
            or verifier(challenge.responder, payload, challenge.signature) is not True):
            return PairingResult(PairingStatus.REJECTED, "Preuve de possession d'une des deux clés invalide.")
        if trust_store.is_trusted(challenge.responder.device_id, challenge.responder.signing_key_id):
            return PairingResult(PairingStatus.PAIRED, "Appareil déjà approuvé.")
        if not explicit_approval:
            return PairingResult(PairingStatus.APPROVAL_REQUIRED,
                                 "Vérifier l'empreinte par un canal indépendant et approuver.")
        if trust_store.pin(challenge.responder):
            return PairingResult(PairingStatus.PAIRED, "Appareil appairé.")
    except Exception:
        pass
    return PairingResult(PairingStatus.REJECTED, "Échec de vérification ou de persistance de confiance.")


class ReplayGuard:
    def __init__(self, max_future_gap: int = 64):
        if not 1 <= max_future_gap <= 1024:
            raise ValueError("Invalid replay window")
        self.max_future_gap = max_future_gap
        self._highest: dict[str, int] = {}

    def accept(self, session_id: str, sequence: int) -> bool:
        if not isinstance(session_id, str) or not re.fullmatch(r"[A-Za-z0-9-]{16,64}", session_id) or isinstance(sequence, bool) or not isinstance(sequence, int) or sequence < 0:
            return False
        previous = self._highest.get(session_id, -1)
        if sequence <= previous:
            return False
        if (sequence >= self.max_future_gap if previous < 0
                else sequence - previous > self.max_future_gap):
            return False
        self._highest[session_id] = sequence
        return True

    def forget(self, session_id: str) -> None:
        self._highest.pop(session_id, None)


class CausalOrder(str, Enum):
    BEFORE = "before"
    AFTER = "after"
    EQUAL = "equal"
    CONCURRENT = "concurrent"


@dataclass(frozen=True)
class VectorClock:
    counters: Mapping[str, int]

    def valid(self) -> bool:
        return isinstance(self.counters, Mapping) and len(self.counters) <= 64 and all(
            isinstance(device, str) and DEVICE_ID.fullmatch(device) and isinstance(value, int)
            and not isinstance(value, bool) and value >= 0
            for device, value in self.counters.items()
        )

    def compare(self, other: "VectorClock") -> CausalOrder:
        if not self.valid() or not other.valid():
            raise ValueError("Invalid vector clock")
        keys = self.counters.keys() | other.counters.keys()
        less = any(self.counters.get(k, 0) < other.counters.get(k, 0) for k in keys)
        greater = any(self.counters.get(k, 0) > other.counters.get(k, 0) for k in keys)
        if not less and not greater:
            return CausalOrder.EQUAL
        if less and not greater:
            return CausalOrder.BEFORE
        if greater and not less:
            return CausalOrder.AFTER
        return CausalOrder.CONCURRENT

    def merge(self, other: "VectorClock") -> "VectorClock":
        if not self.valid() or not other.valid():
            raise ValueError("Invalid vector clock")
        return VectorClock({k: max(self.counters.get(k, 0), other.counters.get(k, 0))
                            for k in self.counters.keys() | other.counters.keys()})


class ConflictDecision(str, Enum):
    KEEP_LOCAL = "keep_local"
    ACCEPT_REMOTE = "accept_remote"
    MERGE_REQUIRED = "merge_required"
    IDENTICAL = "identical"


@dataclass(frozen=True)
class SyncRecordVersion:
    record_id: str
    content_hash: str
    clock: VectorClock
    tombstone: bool = False


def resolve_conflict(local: SyncRecordVersion, remote: SyncRecordVersion) -> ConflictDecision:
    if (not re.fullmatch(r"[A-Za-z0-9._-]{1,128}", local.record_id)
        or local.record_id != remote.record_id
        or not KEY_ID.fullmatch(local.content_hash)
        or not KEY_ID.fullmatch(remote.content_hash)
        or not local.clock.valid() or not remote.clock.valid()):
        return ConflictDecision.MERGE_REQUIRED
    if local.content_hash == remote.content_hash and local.tombstone == remote.tombstone:
        return ConflictDecision.IDENTICAL
    order = local.clock.compare(remote.clock)
    if order == CausalOrder.BEFORE:
        return ConflictDecision.ACCEPT_REMOTE
    if order == CausalOrder.AFTER:
        return ConflictDecision.KEEP_LOCAL
    return ConflictDecision.MERGE_REQUIRED


SYNC_DOMAINS = frozenset({"MEMORY", "KNOWLEDGE", "DOCUMENT", "CONVERSATION", "TASK", "SETTINGS"})


def sync_permitted(peer_device_id: str, peer_key_id: str, local_device_id: str,
                   requested_domains: set[str], approved_domains: set[str],
                   trust_store: PeerTrustStore, *, consent_approved_at: int | None = None,
                   consent_expires_at: int | None = None, now: int | None = None,
                   include_deletes: bool = False, allow_deletes: bool = False) -> bool:
    if now is not None and (isinstance(now, bool) or not isinstance(now, int)):
        return False
    timestamp = int(time.time()) if now is None else now
    if (not isinstance(include_deletes, bool) or not isinstance(allow_deletes, bool)
        or (include_deletes and not allow_deletes)
        or not isinstance(requested_domains, set) or not isinstance(approved_domains, set)
        or not all(isinstance(domain, str) for domain in requested_domains | approved_domains)
        or not isinstance(peer_device_id, str) or not isinstance(local_device_id, str)
        or not isinstance(peer_key_id, str)
        or peer_device_id == local_device_id or not DEVICE_ID.fullmatch(peer_device_id)
        or not KEY_ID.fullmatch(peer_key_id) or not requested_domains
        or not requested_domains.issubset(SYNC_DOMAINS)
        or not requested_domains.issubset(approved_domains)
        or isinstance(consent_approved_at, bool) or not isinstance(consent_approved_at, int)
        or isinstance(consent_expires_at, bool) or not isinstance(consent_expires_at, int)
        or consent_approved_at <= 0 or consent_expires_at <= consent_approved_at
        or consent_expires_at - consent_approved_at > 30 * 24 * 60 * 60
        or not consent_approved_at <= timestamp <= consent_expires_at):
        return False
    try:
        return trust_store.is_trusted(peer_device_id, peer_key_id) is True
    except Exception:
        return False


class JsonPeerTrustStore(PeerTrustStore):
    """Atomic, bounded registry of public peer identities (never private keys)."""
    MAX_PEERS = 64
    MAX_BYTES = 64 * 1024

    def __init__(self, data_root):
        import json
        import os
        from pathlib import Path
        from threading import RLock
        self._json = json
        self._os = os
        self._root = Path(data_root)
        self._root.mkdir(parents=True, exist_ok=True)
        if self._root.is_symlink() or not self._root.is_dir():
            raise ValueError("Unsafe federation data directory")
        self._path = self._root / "security" / "trusted-peers.json"
        self._lock = RLock()

    def _read(self):
        import json
        if self._path.is_symlink():
            raise ValueError("Unsafe trust registry symlink")
        if not self._path.exists():
            return {}
        if not self._path.is_file():
            raise ValueError("Unsafe trust registry path")
        flags = self._os.O_RDONLY | getattr(self._os, "O_NOFOLLOW", 0)
        fd = self._os.open(str(self._path), flags)
        try:
            stat = self._os.fstat(fd)
            if stat.st_size > self.MAX_BYTES:
                raise ValueError("Trust registry exceeds size limit")
            with self._os.fdopen(fd, "r", encoding="utf-8") as stream:
                fd = -1
                data = json.load(stream, object_pairs_hook=self._reject_duplicate_keys)
        finally:
            if fd >= 0:
                self._os.close(fd)
        if (not isinstance(data, dict) or set(data) != {"version", "peers"} or
                type(data["version"]) is not int or data["version"] != 1):
            raise ValueError("Invalid trust registry schema")
        peers = data["peers"]
        if not isinstance(peers, list) or len(peers) > self.MAX_PEERS:
            raise ValueError("Invalid trust registry entries")
        result = {}
        for item in peers:
            if not isinstance(item, dict) or set(item) != {"device_id", "key_id", "display_name", "public_key"}:
                raise ValueError("Invalid peer record")
            try:
                public_key = bytes.fromhex(item["public_key"])
                peer = FederatedDevice(item["device_id"], item["display_name"], public_key)
            except (TypeError, ValueError):
                raise ValueError("Invalid peer identity")
            if not peer.valid() or peer.signing_key_id != item["key_id"] or peer.device_id in result:
                raise ValueError("Invalid peer fingerprint or duplicate identity")
            result[peer.device_id] = peer
        return result

    @staticmethod
    def _reject_duplicate_keys(pairs):
        result = {}
        for key, value in pairs:
            if key in result:
                raise ValueError("Duplicate trust registry key")
            result[key] = value
        return result

    def _write(self, peers):
        import json
        import tempfile
        self._path.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
        if self._path.parent.is_symlink():
            raise ValueError("Unsafe trust registry directory")
        records = [{
            "device_id": peer.device_id,
            "key_id": peer.signing_key_id,
            "display_name": peer.display_name,
            "public_key": peer.signing_public_key.hex(),
        } for peer in sorted(peers.values(), key=lambda value: value.device_id)]
        payload = json.dumps({"version": 1, "peers": records},
                             ensure_ascii=False, sort_keys=True, separators=(",", ":")).encode("utf-8")
        if len(payload) > self.MAX_BYTES:
            raise ValueError("Trust registry exceeds size limit")
        fd, temp_path = tempfile.mkstemp(prefix=".trusted-peers-", dir=str(self._path.parent))
        try:
            self._os.fchmod(fd, 0o600)
            with self._os.fdopen(fd, "wb") as stream:
                stream.write(payload)
                stream.flush()
                self._os.fsync(stream.fileno())
            self._os.replace(temp_path, self._path)
            directory_fd = self._os.open(str(self._path.parent), self._os.O_RDONLY)
            try:
                self._os.fsync(directory_fd)
            finally:
                self._os.close(directory_fd)
        finally:
            if self._os.path.exists(temp_path):
                self._os.unlink(temp_path)

    def get_trusted_device(self, device_id: str, key_id: str) -> FederatedDevice | None:
        """Return the pinned public identity only when the exact key fingerprint matches."""
        if (not isinstance(device_id, str) or not isinstance(key_id, str)
            or not KEY_ID.fullmatch(key_id)):
            return None
        with self._lock:
            peer = self._read().get(device_id)
            return peer if peer is not None and peer.signing_key_id == key_id else None

    def is_trusted(self, device_id: str, key_id: str) -> bool:
        return self.get_trusted_device(device_id, key_id) is not None

    def pin(self, device: FederatedDevice) -> bool:
        if not device.valid():
            return False
        with self._lock:
            peers = self._read()
            existing = peers.get(device.device_id)
            if existing:
                return existing.signing_key_id == device.signing_key_id
            if len(peers) >= self.MAX_PEERS:
                return False
            peers[device.device_id] = device
            self._write(peers)
            return True

    def revoke(self, device_id: str, explicitly_approved: bool) -> bool:
        if not explicitly_approved:
            return False
        with self._lock:
            peers = self._read()
            if device_id not in peers:
                return False
            del peers[device_id]
            self._write(peers)
            return True
