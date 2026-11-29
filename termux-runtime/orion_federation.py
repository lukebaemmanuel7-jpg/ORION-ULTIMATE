"""Termux-side federation primitives matching the shared ORION policy.

No networking, key generation, private-key storage, or automatic trust-on-first-use
is performed here. Platform adapters inject a real Ed25519 verifier and durable
peer trust store.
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


@dataclass(frozen=True)
class FederatedDevice:
    device_id: str
    display_name: str
    signing_public_key: bytes
    protocol_version: int = 1

    @property
    def signing_key_id(self) -> str:
        return sha256(self.signing_public_key).hexdigest()

    def valid(self) -> bool:
        return bool(
            DEVICE_ID.fullmatch(self.device_id)
            and 1 <= len(self.display_name) <= 80
            and not any(ord(c) < 32 or ord(c) == 127 for c in self.display_name)
            and 1 <= len(self.signing_public_key) <= 512
            and self.protocol_version == 1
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
        timestamp = int(time.time()) if now is None else int(now)
        return cls(device, str(uuid.uuid4()), secrets.token_bytes(NONCE_BYTES),
                   timestamp, timestamp + MAX_INVITATION_SECONDS)

    def valid(self, now: int | None = None) -> bool:
        timestamp = int(time.time()) if now is None else int(now)
        try:
            uuid.UUID(self.invitation_id)
        except (ValueError, TypeError, AttributeError):
            return False
        return bool(
            self.initiator.valid() and len(self.nonce) == NONCE_BYTES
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
    if not invitation.initiator.valid() or not responder.valid() or len(challenge_nonce) != NONCE_BYTES:
        raise ValueError("Invalid pairing material")
    fields = (
        "ORION-PAIR-V1", invitation.invitation_id,
        invitation.initiator.device_id, invitation.initiator.signing_key_id,
        responder.device_id, responder.signing_key_id,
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
        not challenge.responder.valid() or len(challenge.challenge_nonce) != NONCE_BYTES or
        len(challenge.signature) != 64 or len(challenge.initiator_signature) != 64):
        return PairingResult(PairingStatus.REJECTED, "Challenge malformé.")
    payload = pairing_payload(invitation, challenge.responder, challenge.challenge_nonce)
    initiator_payload = "\\n".join((
        "ORION-PAIR-INIT-V1", invitation.invitation_id,
        invitation.initiator.device_id, invitation.initiator.signing_key_id,
        challenge.responder.device_id, challenge.responder.signing_key_id,
        invitation.nonce.hex(), challenge.challenge_nonce.hex(),
    )).encode("utf-8")
    try:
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
        if not re.fullmatch(r"[a-f0-9-]{16,64}", session_id) or isinstance(sequence, bool) or sequence < 0:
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
        return len(self.counters) <= 64 and all(
            DEVICE_ID.fullmatch(device) and isinstance(value, int)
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
                   trust_store: PeerTrustStore) -> bool:
    if (peer_device_id == local_device_id or not DEVICE_ID.fullmatch(peer_device_id)
        or not KEY_ID.fullmatch(peer_key_id) or not requested_domains
        or not requested_domains.issubset(SYNC_DOMAINS)
        or not requested_domains.issubset(approved_domains)):
        return False
    try:
        return trust_store.is_trusted(peer_device_id, peer_key_id) is True
    except Exception:
        return False
