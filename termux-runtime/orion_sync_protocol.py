"""Canonical signed envelopes for ORION device synchronization.

The host supplies a real asymmetric signer/verifier backed by protected keys.
This module deliberately does not implement cryptography itself.
"""
from __future__ import annotations

import base64
import hashlib
import json
import time
from dataclasses import dataclass
from typing import Callable

from orion_federation import FederatedDevice, PeerTrustStore, ReplayGuard

MAX_WIRE_BYTES = 2 * 1024 * 1024
MAX_PAYLOAD_BYTES = 1024 * 1024
PROTOCOL_VERSION = 1


@dataclass(frozen=True)
class VerifiedSyncMessage:
    sender: FederatedDevice
    recipient_device_id: str
    session_id: str
    sequence: int
    payload: bytes


@dataclass(frozen=True)
class VerifiedSyncAck:
    sender: FederatedDevice
    recipient_device_id: str
    session_id: str
    sequence: int
    batch_id: str
    batch_digest: str


def _canonical(value: dict) -> bytes:
    return json.dumps(value, ensure_ascii=False, sort_keys=True,
                      separators=(",", ":"), allow_nan=False).encode("utf-8")


def _validate_identity(sender: FederatedDevice, recipient_device_id: str,
                       session_id: str, sequence: int) -> None:
    if not sender.valid() or not isinstance(recipient_device_id, str) or not recipient_device_id:
        raise ValueError("Identité de synchronisation invalide.")
    if not isinstance(session_id, str) or not 16 <= len(session_id) <= 128:
        raise ValueError("Identifiant de session invalide.")
    if not isinstance(sequence, int) or isinstance(sequence, bool) or sequence < 0:
        raise ValueError("Séquence invalide.")


def build_signed_sync_message(payload: bytes, *, sender: FederatedDevice,
                              recipient_device_id: str, session_id: str,
                              sequence: int, signer: Callable[[bytes], bytes]) -> bytes:
    _validate_identity(sender, recipient_device_id, session_id, sequence)
    if not isinstance(payload, bytes) or not 1 <= len(payload) <= MAX_PAYLOAD_BYTES:
        raise ValueError("Charge utile invalide.")
    if not callable(signer):
        raise TypeError("Fournisseur de signature absent.")
    envelope = {
        "version": PROTOCOL_VERSION,
        "kind": "sync",
        "sender_device_id": sender.device_id,
        "sender_key_id": sender.signing_key_id,
        "recipient_device_id": recipient_device_id,
        "session_id": session_id,
        "sequence": sequence,
        "issued_at": int(time.time()),
        "payload_base64": base64.b64encode(payload).decode("ascii"),
    }
    signature = signer(_canonical(envelope))
    if not isinstance(signature, bytes) or not 16 <= len(signature) <= 8192:
        raise ValueError("Signature produite invalide.")
    envelope["signature_base64"] = base64.b64encode(signature).decode("ascii")
    raw = _canonical(envelope)
    if len(raw) > MAX_WIRE_BYTES:
        raise ValueError("Enveloppe trop volumineuse.")
    return raw


def verify_signed_sync_message(raw: bytes, *, expected_sender: FederatedDevice,
                               expected_recipient_device_id: str,
                               trust_store: PeerTrustStore,
                               verifier: Callable[[FederatedDevice, bytes, bytes], bool],
                               replay_guard: ReplayGuard,
                               now_seconds: int | None = None,
                               max_clock_skew_seconds: int = 300,
                               consume_replay: bool = True) -> VerifiedSyncMessage:
    envelope = _parse_envelope(raw, "sync")
    sender_id = envelope.get("sender_device_id")
    key_id = envelope.get("sender_key_id")
    if sender_id != expected_sender.device_id or key_id != expected_sender.signing_key_id:
        raise PermissionError("Identité de l'émetteur inattendue.")
    if not trust_store.is_trusted(sender_id, key_id):
        raise PermissionError("Clé d'émetteur non approuvée.")
    if envelope.get("recipient_device_id") != expected_recipient_device_id:
        raise PermissionError("Destinataire incorrect.")
    issued = envelope.get("issued_at")
    now = int(time.time()) if now_seconds is None else now_seconds
    session_id, sequence = envelope.get("session_id"), envelope.get("sequence")
    if (not isinstance(issued, int) or isinstance(issued, bool) or
            not isinstance(session_id, str) or not 16 <= len(session_id) <= 128 or
            not isinstance(sequence, int) or isinstance(sequence, bool) or sequence < 0 or
            max_clock_skew_seconds < 0 or abs(now - issued) > max_clock_skew_seconds):
        raise PermissionError("Horodatage, session ou séquence hors limites.")

    signature = _decode_b64(envelope.pop("signature_base64"), "signature")
    payload = _decode_b64(envelope.get("payload_base64"), "payload")
    if not 1 <= len(payload) <= MAX_PAYLOAD_BYTES:
        raise ValueError("Charge utile hors limites.")
    if not verifier(expected_sender, _canonical(envelope), signature):
        raise PermissionError("Signature de synchronisation invalide.")
    if consume_replay and not replay_guard.accept(sender_id, session_id, sequence):
        raise PermissionError("Message répété ou séquence non monotone.")
    return VerifiedSyncMessage(expected_sender, expected_recipient_device_id,
                               session_id, sequence, payload)


def build_signed_sync_ack(*, batch_id: str, batch_digest: str,
                          sender: FederatedDevice, recipient_device_id: str,
                          session_id: str, sequence: int,
                          signer: Callable[[bytes], bytes]) -> bytes:
    _validate_identity(sender, recipient_device_id, session_id, sequence)
    if not callable(signer):
        raise TypeError("Fournisseur de signature absent.")
    if not isinstance(batch_id, str) or not batch_id or len(batch_id) > 128:
        raise ValueError("Identifiant de lot invalide.")
    if not isinstance(batch_digest, str) or len(batch_digest) != 64:
        raise ValueError("Empreinte de lot invalide.")
    try:
        int(batch_digest, 16)
    except ValueError as exc:
        raise ValueError("Empreinte de lot invalide.") from exc
    envelope = {
        "version": PROTOCOL_VERSION,
        "kind": "ack",
        "sender_device_id": sender.device_id,
        "sender_key_id": sender.signing_key_id,
        "recipient_device_id": recipient_device_id,
        "session_id": session_id,
        "sequence": sequence,
        "issued_at": int(time.time()),
        "batch_id": batch_id,
        "batch_digest": batch_digest,
    }
    signature = signer(_canonical(envelope))
    if not isinstance(signature, bytes) or not 16 <= len(signature) <= 8192:
        raise ValueError("Signature produite invalide.")
    envelope["signature_base64"] = base64.b64encode(signature).decode("ascii")
    raw = _canonical(envelope)
    if len(raw) > MAX_WIRE_BYTES:
        raise ValueError("Accusé trop volumineux.")
    return raw


def verify_signed_sync_ack(raw: bytes, *, expected_sender: FederatedDevice,
                           expected_recipient_device_id: str,
                           trust_store: PeerTrustStore,
                           verifier: Callable[[FederatedDevice, bytes, bytes], bool],
                           replay_guard: ReplayGuard,
                           now_seconds: int | None = None,
                           max_clock_skew_seconds: int = 300) -> VerifiedSyncAck:
    envelope = _parse_envelope(raw, "ack")
    sender_id, key_id = envelope.get("sender_device_id"), envelope.get("sender_key_id")
    if sender_id != expected_sender.device_id or key_id != expected_sender.signing_key_id:
        raise PermissionError("Identité de l'accusé inattendue.")
    if not trust_store.is_trusted(sender_id, key_id):
        raise PermissionError("Clé d'accusé non approuvée.")
    if envelope.get("recipient_device_id") != expected_recipient_device_id:
        raise PermissionError("Destinataire de l'accusé incorrect.")
    issued = envelope.get("issued_at")
    now = int(time.time()) if now_seconds is None else now_seconds
    session_id, sequence = envelope.get("session_id"), envelope.get("sequence")
    if (not isinstance(issued, int) or isinstance(issued, bool) or
            not isinstance(session_id, str) or not 16 <= len(session_id) <= 128 or
            not isinstance(sequence, int) or isinstance(sequence, bool) or sequence < 0 or
            max_clock_skew_seconds < 0 or abs(now - issued) > max_clock_skew_seconds):
        raise PermissionError("Horodatage, session ou séquence d'accusé hors limites.")
    signature = _decode_b64(envelope.pop("signature_base64"), "signature")
    if not verifier(expected_sender, _canonical(envelope), signature):
        raise PermissionError("Signature de l'accusé invalide.")
    # Validate every signed field before mutating durable replay state. A
    # correctly signed but malformed ACK must not burn its sequence number.
    batch_id, digest = envelope.get("batch_id"), envelope.get("batch_digest")
    if (not isinstance(batch_id, str) or not batch_id or len(batch_id) > 128
            or not isinstance(digest, str) or len(digest) != 64):
        raise ValueError("Contenu de l'accusé invalide.")
    try:
        int(digest, 16)
    except ValueError as exc:
        raise ValueError("Empreinte de l'accusé invalide.") from exc
    if not replay_guard.accept(sender_id, session_id, sequence):
        raise PermissionError("Accusé répété ou séquence non monotone.")
    return VerifiedSyncAck(expected_sender, expected_recipient_device_id,
                           session_id, sequence, batch_id, digest)


def _parse_envelope(raw: bytes, expected_kind: str) -> dict:
    if not isinstance(raw, bytes) or not 1 <= len(raw) <= MAX_WIRE_BYTES:
        raise ValueError("Enveloppe hors limites.")
    try:
        value = json.loads(raw.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise ValueError("Enveloppe JSON invalide.") from exc
    if not isinstance(value, dict) or value.get("version") != PROTOCOL_VERSION or value.get("kind") != expected_kind:
        raise ValueError("Version ou type d'enveloppe incorrect.")
    required = ("sender_device_id", "sender_key_id", "recipient_device_id",
                "session_id", "sequence", "issued_at", "signature_base64")
    if any(key not in value for key in required):
        raise ValueError("Champ obligatoire absent.")
    return value


def _decode_b64(value: object, label: str) -> bytes:
    if not isinstance(value, str):
        raise ValueError(f"Champ {label} invalide.")
    try:
        decoded = base64.b64decode(value, validate=True)
    except (ValueError, TypeError) as exc:
        raise ValueError(f"Champ {label} mal encodé.") from exc
    return decoded
