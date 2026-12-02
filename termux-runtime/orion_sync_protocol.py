"""Versioned signed JSON wire protocol for ORION device synchronization.

Cryptographic signing/verification is injected by platform adapters (e.g. Android
Keystore and a protected Termux key provider). This module never stores keys.
"""
from __future__ import annotations
import base64, hashlib, json, re
from dataclasses import dataclass
from orion_federation import FederatedDevice, PeerTrustStore, ReplayGuard

MAX_WIRE_BYTES = 2 * 1024 * 1024
MAX_PAYLOAD_BYTES = 1024 * 1024
SESSION_RE = re.compile(r"^[A-Za-z0-9_-]{16,128}$")

@dataclass(frozen=True)
class VerifiedSyncMessage:
    payload: bytes
    session_id: str
    sequence: int
    sender_device_id: str

@dataclass(frozen=True)
class VerifiedSyncAck:
    batch_id: str
    batch_digest: str
    session_id: str
    sequence: int

def _canonical(fields: dict) -> bytes:
    return json.dumps(fields, sort_keys=True, separators=(",", ":"), ensure_ascii=False).encode("utf-8")

def _encode(fields: dict, signer) -> bytes:
    signature = signer(_canonical(fields))
    if not isinstance(signature, bytes) or not 16 <= len(signature) <= 512:
        raise ValueError("Signature invalide.")
    envelope = dict(fields, signature_base64=base64.b64encode(signature).decode("ascii"))
    raw = _canonical(envelope)
    if len(raw) > MAX_WIRE_BYTES:
        raise ValueError("Message de synchronisation trop volumineux.")
    return raw

def _decode(raw: bytes):
    if not isinstance(raw, bytes) or not 1 <= len(raw) <= MAX_WIRE_BYTES:
        raise ValueError("Enveloppe de synchronisation invalide.")
    try:
        value = json.loads(raw.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise ValueError("JSON de synchronisation invalide.") from exc
    if not isinstance(value, dict):
        raise ValueError("Enveloppe JSON invalide.")
    signature_text = value.pop("signature_base64", None)
    if not isinstance(signature_text, str):
        raise ValueError("Signature absente.")
    try:
        signature = base64.b64decode(signature_text, validate=True)
    except Exception as exc:
        raise ValueError("Signature mal encodée.") from exc
    if not 16 <= len(signature) <= 512:
        raise ValueError("Taille de signature hors limites.")
    return value, signature

def build_signed_sync_message(payload: bytes, *, sender: FederatedDevice,
                              recipient_device_id: str, session_id: str,
                              sequence: int, signer) -> bytes:
    if not sender.valid() or not isinstance(payload, bytes) or not 1 <= len(payload) <= MAX_PAYLOAD_BYTES:
        raise ValueError("Identité ou contenu du lot invalide.")
    if not re.fullmatch(r"[A-Za-z0-9_.-]{1,128}", recipient_device_id or "") or not SESSION_RE.fullmatch(session_id or "") or type(sequence) is not int or sequence < 0:
        raise ValueError("Destination, session ou séquence invalide.")
    fields = {
        "version": 1, "message_type": "sync_batch",
        "sender_device_id": sender.device_id, "sender_key_id": sender.signing_key_id,
        "recipient_device_id": recipient_device_id, "session_id": session_id,
        "sequence": sequence, "payload_base64": base64.b64encode(payload).decode("ascii"),
    }
    return _encode(fields, signer)

def verify_signed_sync_message(raw: bytes, *, expected_sender: FederatedDevice,
                               expected_recipient_device_id: str,
                               trust_store: PeerTrustStore, verifier, replay_guard: ReplayGuard, consume_replay: bool = True):
    fields, signature = _decode(raw)
    if fields.get("version") != 1 or fields.get("message_type") != "sync_batch":
        raise ValueError("Version ou type de message non pris en charge.")
    if fields.get("sender_device_id") != expected_sender.device_id or fields.get("sender_key_id") != expected_sender.signing_key_id:
        raise PermissionError("Identité de l'émetteur incorrecte.")
    if fields.get("recipient_device_id") != expected_recipient_device_id:
        raise PermissionError("Le message vise un autre appareil.")
    if not trust_store.is_trusted(expected_sender.device_id, expected_sender.signing_key_id):
        raise PermissionError("Clé de l'émetteur non approuvée.")
    session, sequence = fields.get("session_id"), fields.get("sequence")
    if not isinstance(session, str) or not SESSION_RE.fullmatch(session) or type(sequence) is not int or sequence < 0:
        raise ValueError("Session ou séquence invalide.")
    if not verifier(expected_sender, _canonical(fields), signature):
        raise PermissionError("Signature cryptographique invalide.")
    try:
        payload = base64.b64decode(fields["payload_base64"], validate=True)
    except Exception as exc:
        raise ValueError("Charge utile mal encodée.") from exc
    if not 1 <= len(payload) <= MAX_PAYLOAD_BYTES:
        raise ValueError("Charge utile vide ou trop volumineuse.")
    try:
        batch = json.loads(payload.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise ValueError("Lot JSON invalide.") from exc
    if not isinstance(batch, dict) or not isinstance(batch.get("batch_id"), str) or not 1 <= len(batch["batch_id"]) <= 128:
        raise ValueError("Identifiant du lot absent.")
    if consume_replay and not replay_guard.accept(expected_sender.device_id, session, sequence):
        raise PermissionError("Message rejoué ou séquence périmée.")
    return VerifiedSyncMessage(payload, session, sequence, expected_sender.device_id)

def build_signed_sync_ack(*, batch_id: str, batch_digest: str, sender: FederatedDevice,
                          recipient_device_id: str, session_id: str, sequence: int, signer) -> bytes:
    if not sender.valid() or not isinstance(batch_id, str) or not 1 <= len(batch_id) <= 128 or not re.fullmatch(r"[0-9a-f]{64}", batch_digest or ""):
        raise ValueError("Accusé de réception invalide.")
    if not re.fullmatch(r"[A-Za-z0-9_.-]{1,128}", recipient_device_id or "") or not SESSION_RE.fullmatch(session_id or "") or type(sequence) is not int or sequence < 0:
        raise ValueError("Destination, session ou séquence invalide.")
    return _encode({
        "version": 1, "message_type": "sync_ack", "sender_device_id": sender.device_id,
        "sender_key_id": sender.signing_key_id, "recipient_device_id": recipient_device_id,
        "session_id": session_id, "sequence": sequence, "batch_id": batch_id,
        "batch_digest": batch_digest,
    }, signer)

def verify_signed_sync_ack(raw: bytes, *, expected_sender: FederatedDevice,
                           expected_recipient_device_id: str, trust_store: PeerTrustStore,
                           verifier, replay_guard: ReplayGuard) -> VerifiedSyncAck:
    fields, signature = _decode(raw)
    if fields.get("version") != 1 or fields.get("message_type") != "sync_ack":
        raise ValueError("Accusé de réception non pris en charge.")
    if fields.get("sender_device_id") != expected_sender.device_id or fields.get("sender_key_id") != expected_sender.signing_key_id:
        raise PermissionError("Identité du signataire incorrecte.")
    if fields.get("recipient_device_id") != expected_recipient_device_id or not trust_store.is_trusted(expected_sender.device_id, expected_sender.signing_key_id):
        raise PermissionError("Destinataire ou confiance incorrects.")
    session, sequence = fields.get("session_id"), fields.get("sequence")
    if not isinstance(session, str) or not SESSION_RE.fullmatch(session) or type(sequence) is not int or sequence < 0:
        raise ValueError("Session ou séquence invalide.")
    if not verifier(expected_sender, _canonical(fields), signature):
        raise PermissionError("Signature de l'accusé invalide.")
    batch_id, digest = fields.get("batch_id"), fields.get("batch_digest")
    if not isinstance(batch_id, str) or not 1 <= len(batch_id) <= 128 or not re.fullmatch(r"[0-9a-f]{64}", digest or ""):
        raise ValueError("Contenu de l'accusé invalide.")
    if not replay_guard.accept(expected_sender.device_id, session, sequence):
        raise PermissionError("Accusé rejoué.")
    return VerifiedSyncAck(batch_id, digest, session, sequence)
