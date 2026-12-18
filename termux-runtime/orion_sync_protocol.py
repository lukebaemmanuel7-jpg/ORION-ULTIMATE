"""Signed, replay-protected wire envelope for ORION sync batches.

This is a transport-neutral protocol codec. It does not open sockets, manage
private keys, pair peers, or apply received records. Cryptographic signing and
verification are injected by the platform keystore adapter.
"""
from __future__ import annotations

import base64
from dataclasses import dataclass
import hashlib
import json
import re
from typing import Callable

from orion_federation import FederatedDevice, PeerTrustStore, ReplayGuard
from orion_memory import decode_record
from orion_sync_batch import ALLOWED_RECORD_DOMAINS, MAX_BATCH_BYTES

MAX_WIRE_BYTES = 6 * 1024 * 1024
SESSION_RE = re.compile(r"[A-Za-z0-9-]{16,64}")
DEVICE_RE = re.compile(r"[A-Za-z0-9._-]{8,80}")
HASH_RE = re.compile(r"[a-f0-9]{64}")


@dataclass(frozen=True)
class VerifiedSyncMessage:
    sender: FederatedDevice
    recipient_device_id: str
    session_id: str
    sequence: int
    payload: bytes


def _canonical(value: dict) -> bytes:
    return json.dumps(value, ensure_ascii=False, sort_keys=True,
                      separators=(",", ":")).encode("utf-8")


def _unique_object(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError("Clé JSON dupliquée.")
        result[key] = value
    return result


def _decode_canonical_base64(value: str) -> bytes:
    """Decode standard Base64 and reject alternate/non-canonical spellings."""
    if not isinstance(value, str):
        raise ValueError("Base64 doit être une chaîne.")
    decoded = base64.b64decode(value, validate=True)
    if base64.b64encode(decoded).decode("ascii") != value:
        raise ValueError("Encodage Base64 non canonique.")
    return decoded


def validate_batch_payload(payload: bytes, expected_recipient: str) -> bool:
    if not isinstance(payload, bytes) or not 1 <= len(payload) <= MAX_BATCH_BYTES:
        return False
    try:
        data = json.loads(payload.decode("utf-8"), object_pairs_hook=_unique_object)
        if (not isinstance(data, dict)
            or set(data) != {"format", "version", "batch_id", "peer_device_id", "batch_index", "records"}
            or data["format"] != "ORION-SYNC-BATCH" or type(data["version"]) is not int or data["version"] != 1
            or data["peer_device_id"] != expected_recipient
            or _canonical(data) != payload
            or not isinstance(data["batch_id"], str)
            or not re.fullmatch(r"batch-[a-f0-9]{32}", data["batch_id"])
            or type(data["batch_index"]) is not int or not 0 <= data["batch_index"] <= 1_000_000
            or not isinstance(data["records"], list) or not 1 <= len(data["records"]) <= 64):
            return False
        seen = set()
        for item in data["records"]:
            if (not isinstance(item, dict) or set(item) != {"id", "domain", "fingerprint", "ormem_base64"}
                or item["domain"] not in ALLOWED_RECORD_DOMAINS
                or not isinstance(item["id"], str) or not re.fullmatch(r"[a-f0-9]{32}", item["id"])
                or item["id"] in seen
                or not isinstance(item["fingerprint"], str) or not HASH_RE.fullmatch(item["fingerprint"])
                or not isinstance(item["ormem_base64"], str)):
                return False
            seen.add(item["id"])
            raw = _decode_canonical_base64(item["ormem_base64"])
            record = decode_record(raw)
            if (record.id != item["id"] or record.domain != item["domain"]
                or record.fingerprint != item["fingerprint"]
                or record.domain not in ALLOWED_RECORD_DOMAINS):
                return False
        return True
    except Exception:
        return False


def build_signed_sync_message(
    payload: bytes,
    *,
    sender: FederatedDevice,
    recipient_device_id: str,
    session_id: str,
    sequence: int,
    signer: Callable[[bytes], bytes],
) -> bytes:
    if (not sender.valid() or not isinstance(recipient_device_id, str)
        or not DEVICE_RE.fullmatch(recipient_device_id)
        or recipient_device_id == sender.device_id
        or not isinstance(session_id, str) or not SESSION_RE.fullmatch(session_id)
        or type(sequence) is not int or not 0 <= sequence <= 2**63 - 1
        or not validate_batch_payload(payload, recipient_device_id)
        or not callable(signer)):
        raise ValueError("Paramètres du message de synchronisation invalides.")
    unsigned = {
        "format": "ORION-SYNC-WIRE",
        "version": 1,
        "sender_device_id": sender.device_id,
        "sender_key_id": sender.signing_key_id,
        "recipient_device_id": recipient_device_id,
        "session_id": session_id,
        "sequence": sequence,
        "payload_sha256": hashlib.sha256(payload).hexdigest(),
        "payload_base64": base64.b64encode(payload).decode("ascii"),
    }
    signature = signer(_canonical(unsigned))
    if not isinstance(signature, bytes) or len(signature) != 64:
        raise ValueError("Le fournisseur de signature doit retourner 64 octets.")
    message = dict(unsigned)
    message["signature_base64"] = base64.b64encode(signature).decode("ascii")
    raw = _canonical(message)
    if len(raw) > MAX_WIRE_BYTES:
        raise ValueError("Message réseau supérieur à la limite autorisée.")
    return raw


def verify_signed_sync_message(
    raw: bytes,
    *,
    expected_sender: FederatedDevice,
    expected_recipient_device_id: str,
    trust_store: PeerTrustStore,
    verifier: Callable[[FederatedDevice, bytes, bytes], bool],
    replay_guard: ReplayGuard,
) -> VerifiedSyncMessage:
    if (not isinstance(raw, bytes) or not 1 <= len(raw) <= MAX_WIRE_BYTES
        or not expected_sender.valid()
        or not isinstance(expected_recipient_device_id, str)
        or not DEVICE_RE.fullmatch(expected_recipient_device_id)
        or not callable(verifier) or not callable(getattr(replay_guard, "accept", None))):
        raise ValueError("Message ou contexte de vérification invalide.")
    try:
        data = json.loads(raw.decode("utf-8"), object_pairs_hook=_unique_object)
        expected = {
            "format", "version", "sender_device_id", "sender_key_id",
            "recipient_device_id", "session_id", "sequence", "payload_sha256",
            "payload_base64", "signature_base64",
        }
        if not isinstance(data, dict) or set(data) != expected:
            raise ValueError("Schéma du message invalide.")
        if (_canonical(data) != raw or data["format"] != "ORION-SYNC-WIRE"
            or type(data["version"]) is not int or data["version"] != 1
            or data["sender_device_id"] != expected_sender.device_id
            or data["sender_key_id"] != expected_sender.signing_key_id
            or data["recipient_device_id"] != expected_recipient_device_id
            or not isinstance(data["session_id"], str) or not SESSION_RE.fullmatch(data["session_id"])
            or type(data["sequence"]) is not int or not 0 <= data["sequence"] <= 2**63 - 1
            or not isinstance(data["payload_sha256"], str) or not HASH_RE.fullmatch(data["payload_sha256"])
            or not isinstance(data["payload_base64"], str)
            or not isinstance(data["signature_base64"], str)):
            raise ValueError("Identité, destinataire ou champs de message invalides.")
        payload = _decode_canonical_base64(data["payload_base64"])
        signature = _decode_canonical_base64(data["signature_base64"])
        if len(signature) != 64 or hashlib.sha256(payload).hexdigest() != data["payload_sha256"]:
            raise ValueError("Signature ou empreinte de charge invalide.")
        if not validate_batch_payload(payload, expected_recipient_device_id):
            raise ValueError("Charge utile de synchronisation invalide.")
        unsigned = {key: value for key, value in data.items() if key != "signature_base64"}
        if trust_store.is_trusted(expected_sender.device_id, expected_sender.signing_key_id) is not True:
            raise PermissionError("La clé exacte de l'émetteur n'est pas approuvée.")
        if verifier(expected_sender, _canonical(unsigned), signature) is not True:
            raise PermissionError("Signature de synchronisation invalide.")
        authenticated_replay = getattr(replay_guard, "accept_authenticated", None)
        replay_accepted = (
            authenticated_replay(data["session_id"], data["sequence"], hashlib.sha256(raw).hexdigest())
            if callable(authenticated_replay)
            else replay_guard.accept(data["session_id"], data["sequence"])
        )
        if not replay_accepted:
            raise PermissionError("Message rejoué, modifié ou hors fenêtre de séquence.")
        return VerifiedSyncMessage(
            sender=expected_sender,
            recipient_device_id=expected_recipient_device_id,
            session_id=data["session_id"],
            sequence=data["sequence"],
            payload=payload,
        )
    except (ValueError, TypeError, KeyError, PermissionError):
        raise
    except Exception as exc:
        raise ValueError("Message de synchronisation malformé.") from exc


@dataclass(frozen=True)
class VerifiedSyncAck:
    sender: FederatedDevice
    recipient_device_id: str
    session_id: str
    sequence: int
    batch_id: str
    batch_digest: str


def build_signed_sync_ack(
    *,
    batch_id: str,
    batch_digest: str,
    sender: FederatedDevice,
    recipient_device_id: str,
    session_id: str,
    sequence: int,
    signer: Callable[[bytes], bytes],
) -> bytes:
    if (not isinstance(batch_id, str) or not re.fullmatch(r"batch-[a-f0-9]{32}", batch_id)
        or not isinstance(batch_digest, str) or not HASH_RE.fullmatch(batch_digest)
        or not sender.valid() or not isinstance(recipient_device_id, str)
        or not DEVICE_RE.fullmatch(recipient_device_id) or recipient_device_id == sender.device_id
        or not isinstance(session_id, str) or not SESSION_RE.fullmatch(session_id)
        or type(sequence) is not int or not 0 <= sequence <= 2**63 - 1
        or not callable(signer)):
        raise ValueError("Paramètres d'accusé de réception invalides.")
    unsigned = {
        "format": "ORION-SYNC-ACK",
        "version": 1,
        "sender_device_id": sender.device_id,
        "sender_key_id": sender.signing_key_id,
        "recipient_device_id": recipient_device_id,
        "session_id": session_id,
        "sequence": sequence,
        "batch_id": batch_id,
        "batch_digest": batch_digest,
    }
    signature = signer(_canonical(unsigned))
    if not isinstance(signature, bytes) or len(signature) != 64:
        raise ValueError("Le fournisseur de signature doit retourner 64 octets.")
    message = dict(unsigned)
    message["signature_base64"] = base64.b64encode(signature).decode("ascii")
    raw = _canonical(message)
    if len(raw) > 16 * 1024:
        raise ValueError("Accusé de réception trop volumineux.")
    return raw


def verify_signed_sync_ack(
    raw: bytes,
    *,
    expected_sender: FederatedDevice,
    expected_recipient_device_id: str,
    trust_store: PeerTrustStore,
    verifier: Callable[[FederatedDevice, bytes, bytes], bool],
    replay_guard: ReplayGuard,
    expected_batch_id: str | None = None,
    expected_batch_digest: str | None = None,
    expected_session_id: str | None = None,
    expected_sequence: int | None = None,
) -> VerifiedSyncAck:
    if (not isinstance(raw, bytes) or not 1 <= len(raw) <= 16 * 1024
        or not expected_sender.valid() or not isinstance(expected_recipient_device_id, str)
        or not DEVICE_RE.fullmatch(expected_recipient_device_id)
        or not callable(verifier) or not callable(getattr(replay_guard, "accept", None))):
        raise ValueError("Contexte d'accusé de réception invalide.")
    try:
        data = json.loads(raw.decode("utf-8"), object_pairs_hook=_unique_object)
        expected = {
            "format", "version", "sender_device_id", "sender_key_id",
            "recipient_device_id", "session_id", "sequence", "batch_id",
            "batch_digest", "signature_base64",
        }
        if not isinstance(data, dict) or set(data) != expected:
            raise ValueError("Schéma d'accusé invalide.")
        if (_canonical(data) != raw or data["format"] != "ORION-SYNC-ACK"
            or type(data["version"]) is not int or data["version"] != 1
            or data["sender_device_id"] != expected_sender.device_id
            or data["sender_key_id"] != expected_sender.signing_key_id
            or data["recipient_device_id"] != expected_recipient_device_id
            or not isinstance(data["session_id"], str) or not SESSION_RE.fullmatch(data["session_id"])
            or type(data["sequence"]) is not int or not 0 <= data["sequence"] <= 2**63 - 1
            or not isinstance(data["batch_id"], str) or not re.fullmatch(r"batch-[a-f0-9]{32}", data["batch_id"])
            or not isinstance(data["batch_digest"], str) or not HASH_RE.fullmatch(data["batch_digest"])
            or not isinstance(data["signature_base64"], str)):
            raise ValueError("Identité ou champs d'accusé invalides.")
        signature = _decode_canonical_base64(data["signature_base64"])
        if len(signature) != 64:
            raise ValueError("Signature d'accusé invalide.")
        unsigned = {key: value for key, value in data.items() if key != "signature_base64"}
        if trust_store.is_trusted(expected_sender.device_id, expected_sender.signing_key_id) is not True:
            raise PermissionError("Clé de l'émetteur d'accusé non approuvée.")
        if verifier(expected_sender, _canonical(unsigned), signature) is not True:
            raise PermissionError("Signature d'accusé invalide.")
        # Bind the signed ACK to the caller's live outbox row before consuming
        # its replay sequence. Otherwise a valid but mismatched ACK can burn the
        # sequence and prevent the correct ACK for that transfer from succeeding.
        if (
            (expected_batch_id is not None and data["batch_id"] != expected_batch_id)
            or (expected_batch_digest is not None and data["batch_digest"] != expected_batch_digest)
            or (expected_session_id is not None and data["session_id"] != expected_session_id)
            or (expected_sequence is not None and data["sequence"] != expected_sequence)
        ):
            raise PermissionError("Accusé signé lié à un autre lot ou contexte.")
        authenticated_replay = getattr(replay_guard, "accept_authenticated", None)
        replay_accepted = (
            authenticated_replay(data["session_id"], data["sequence"], hashlib.sha256(raw).hexdigest())
            if callable(authenticated_replay)
            else replay_guard.accept(data["session_id"], data["sequence"])
        )
        if not replay_accepted:
            raise PermissionError("Accusé rejoué, modifié ou hors fenêtre de séquence.")
        return VerifiedSyncAck(
            sender=expected_sender,
            recipient_device_id=expected_recipient_device_id,
            session_id=data["session_id"],
            sequence=data["sequence"],
            batch_id=data["batch_id"],
            batch_digest=data["batch_digest"],
        )
    except (ValueError, TypeError, KeyError, PermissionError):
        raise
    except Exception as exc:
        raise ValueError("Accusé de synchronisation malformé.") from exc
