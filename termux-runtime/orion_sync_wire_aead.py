"""Peer-scoped AES-256-GCM encryption for signed ORION sync messages.

The envelope exposes routing/session metadata but authenticates it as GCM AAD.
Key custody is injected and must be distinct from signing keys and bridge tokens.
"""
from __future__ import annotations

import os
import struct
from dataclasses import dataclass
from typing import Callable

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

MAGIC = b"ORION-SYNC-AEAD"
VERSION = 1
NONCE_BYTES = 12
TAG_BYTES = 16
KEY_BYTES = 32
MAX_ENVELOPE_BYTES = 6 * 1024 * 1024
_DEVICE = __import__("re").compile(r"[A-Za-z0-9._-]{8,80}")
_SESSION = __import__("re").compile(r"[A-Za-z0-9-]{16,64}")


def _ascii_field(value: str, pattern, label: str) -> bytes:
    if not isinstance(value, str) or not pattern.fullmatch(value):
        raise ValueError(f"{label} invalide.")
    return value.encode("ascii")


def _header(sender: str, recipient: str, session: str, sequence: int,
            key_version: int, nonce: bytes) -> bytes:
    sender_raw = _ascii_field(sender, _DEVICE, "Émetteur")
    recipient_raw = _ascii_field(recipient, _DEVICE, "Destinataire")
    session_raw = _ascii_field(session, _SESSION, "Session")
    if sender == recipient or type(sequence) is not int or not 0 <= sequence <= 2**63 - 1:
        raise ValueError("Contexte de chiffrement ORION invalide.")
    if type(key_version) is not int or key_version <= 0 or len(nonce) != NONCE_BYTES:
        raise ValueError("Version de clé ou nonce invalide.")
    return (MAGIC + bytes((VERSION,)) + struct.pack(">I", key_version)
            + struct.pack(">H", len(sender_raw)) + sender_raw
            + struct.pack(">H", len(recipient_raw)) + recipient_raw
            + struct.pack(">H", len(session_raw)) + session_raw
            + struct.pack(">Q", sequence) + nonce)


@dataclass(frozen=True)
class SyncEnvelopeContext:
    sender_device_id: str
    recipient_device_id: str
    session_id: str
    sequence: int
    key_version: int


def parse_sync_envelope_context(envelope: bytes) -> SyncEnvelopeContext:
    """Parse unauthenticated routing metadata; callers must still authenticate AEAD."""
    if not isinstance(envelope, bytes) or not 64 <= len(envelope) <= MAX_ENVELOPE_BYTES:
        raise ValueError("Enveloppe chiffrée invalide.")
    if envelope[:len(MAGIC)] != MAGIC or len(envelope) <= len(MAGIC) or envelope[len(MAGIC)] != VERSION:
        raise ValueError("Format de chiffrement ORION inconnu.")
    offset = len(MAGIC) + 1
    if offset + 4 > len(envelope):
        raise ValueError("En-tête AEAD tronqué.")
    key_version = struct.unpack(">I", envelope[offset:offset + 4])[0]
    offset += 4

    def read_field(pattern, label):
        nonlocal offset
        if offset + 2 > len(envelope):
            raise ValueError("En-tête tronqué.")
        size = struct.unpack(">H", envelope[offset:offset + 2])[0]
        offset += 2
        if size == 0 or size > 80 or offset + size > len(envelope):
            raise ValueError("Champ d'en-tête invalide.")
        try:
            value = envelope[offset:offset + size].decode("ascii")
        except UnicodeDecodeError as exc:
            raise ValueError("Champ d'en-tête non ASCII.") from exc
        offset += size
        if not pattern.fullmatch(value):
            raise ValueError(f"{label} invalide.")
        return value

    sender = read_field(_DEVICE, "Émetteur")
    recipient = read_field(_DEVICE, "Destinataire")
    session = read_field(_SESSION, "Session")
    if offset + 8 + NONCE_BYTES + TAG_BYTES > len(envelope):
        raise ValueError("Enveloppe tronquée.")
    sequence = struct.unpack(">Q", envelope[offset:offset + 8])[0]
    if sender == recipient or key_version <= 0 or sequence > 2**63 - 1:
        raise ValueError("Contexte AEAD invalide.")
    return SyncEnvelopeContext(sender, recipient, session, sequence, key_version)


class AesGcmSyncWireCipher:
    """Versioned peer-scoped AEAD; key resolvers must be protected and durable."""
    def __init__(self, *, active_key_version: Callable[[str], int],
                 key_resolver: Callable[[str, int, str, str], bytes],
                 nonce_source: Callable[[int], bytes] = os.urandom):
        if not callable(active_key_version) or not callable(key_resolver):
            raise ValueError("Un résolveur de clés pair-à-pair protégé est obligatoire.")
        self._active = active_key_version
        self._resolve = key_resolver
        if not callable(nonce_source):
            raise ValueError("Source de nonce invalide.")
        self._nonce_source = nonce_source

    def _key(self, peer_id: str, version: int, sender: str, recipient: str) -> bytes:
        if not _DEVICE.fullmatch(peer_id) or type(version) is not int or version <= 0:
            raise ValueError("Identité ou version de clé invalide.")
        key = self._resolve(peer_id, version, sender, recipient)
        if not isinstance(key, bytes) or len(key) != KEY_BYTES:
            raise ValueError("Le résolveur doit fournir une clé AES-256.")
        return key

    def encrypt(self, plaintext: bytes, *, sender_device_id: str,
                recipient_device_id: str, session_id: str, sequence: int) -> bytes:
        if not isinstance(plaintext, bytes) or not 1 <= len(plaintext) <= MAX_ENVELOPE_BYTES - 256:
            raise ValueError("Message signé vide ou trop volumineux.")
        version = self._active(recipient_device_id)
        key = self._key(recipient_device_id, version, sender_device_id, recipient_device_id)
        nonce = self._nonce_source(NONCE_BYTES)
        if not isinstance(nonce, bytes) or len(nonce) != NONCE_BYTES:
            raise ValueError("Le générateur doit fournir un nonce de 12 octets.")
        header = _header(sender_device_id, recipient_device_id, session_id, sequence, version, nonce)
        ciphertext = AESGCM(key).encrypt(nonce, plaintext, header)
        envelope = header + ciphertext
        if len(envelope) > MAX_ENVELOPE_BYTES:
            raise ValueError("Enveloppe chiffrée supérieure à la limite.")
        return envelope

    def decrypt(self, envelope: bytes, *, sender_device_id: str,
                recipient_device_id: str, session_id: str, sequence: int) -> bytes:
        if not isinstance(envelope, bytes) or not 64 <= len(envelope) <= MAX_ENVELOPE_BYTES:
            raise ValueError("Enveloppe chiffrée invalide.")
        try:
            offset = len(MAGIC)
            if envelope[:offset] != MAGIC or envelope[offset] != VERSION:
                raise ValueError("Format de chiffrement ORION inconnu.")
            offset += 1
            version = struct.unpack(">I", envelope[offset:offset + 4])[0]
            offset += 4

            def read_field(pattern, label):
                nonlocal offset
                if offset + 2 > len(envelope):
                    raise ValueError("En-tête tronqué.")
                size = struct.unpack(">H", envelope[offset:offset + 2])[0]
                offset += 2
                if size == 0 or size > 80 or offset + size > len(envelope):
                    raise ValueError("Champ d'en-tête invalide.")
                raw = envelope[offset:offset + size]
                offset += size
                value = raw.decode("ascii")
                if not pattern.fullmatch(value):
                    raise ValueError(f"{label} invalide.")
                return value

            sender = read_field(_DEVICE, "Émetteur")
            recipient = read_field(_DEVICE, "Destinataire")
            session = read_field(_SESSION, "Session")
            if offset + 8 + NONCE_BYTES + TAG_BYTES > len(envelope):
                raise ValueError("Enveloppe tronquée.")
            actual_sequence = struct.unpack(">Q", envelope[offset:offset + 8])[0]
            offset += 8
            nonce = envelope[offset:offset + NONCE_BYTES]
            offset += NONCE_BYTES
            if (sender != sender_device_id or recipient != recipient_device_id
                or session != session_id or actual_sequence != sequence):
                raise PermissionError("Contexte de pair, session ou séquence inattendu.")
            header = envelope[:offset]
            ciphertext = envelope[offset:]
            key = self._key(sender_device_id, version, sender_device_id, recipient_device_id)
            return AESGCM(key).decrypt(nonce, ciphertext, header)
        except InvalidTag as exc:
            raise PermissionError("Authentification AEAD échouée : clé ou métadonnées incorrectes.") from exc
        except (UnicodeDecodeError, struct.error) as exc:
            raise ValueError("En-tête AEAD malformé.") from exc


def build_encrypted_signed_sync_message(payload: bytes, *, sender, recipient_device_id: str,
                                        session_id: str, sequence: int, signer,
                                        cipher: AesGcmSyncWireCipher) -> bytes:
    from orion_sync_protocol import build_signed_sync_message
    signed = build_signed_sync_message(
        payload, sender=sender, recipient_device_id=recipient_device_id,
        session_id=session_id, sequence=sequence, signer=signer,
    )
    return cipher.encrypt(
        signed, sender_device_id=sender.device_id,
        recipient_device_id=recipient_device_id,
        session_id=session_id, sequence=sequence,
    )


def decrypt_and_verify_signed_sync_message(envelope: bytes, *, expected_sender,
                                           expected_recipient_device_id: str,
                                           session_id: str, sequence: int,
                                           cipher: AesGcmSyncWireCipher,
                                           trust_store, verifier, replay_guard):
    from orion_sync_protocol import verify_signed_sync_message
    signed = cipher.decrypt(
        envelope, sender_device_id=expected_sender.device_id,
        recipient_device_id=expected_recipient_device_id,
        session_id=session_id, sequence=sequence,
    )
    verified = verify_signed_sync_message(
        signed, expected_sender=expected_sender,
        expected_recipient_device_id=expected_recipient_device_id,
        trust_store=trust_store, verifier=verifier, replay_guard=replay_guard,
    )
    if verified.session_id != session_id or verified.sequence != sequence:
        raise PermissionError("Le transcript signé ne correspond pas à l'enveloppe AEAD.")
    return verified
