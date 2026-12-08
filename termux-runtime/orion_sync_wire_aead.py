"""End-to-end AES-256-GCM wrapper for signed ORION sync wire messages.

Encryption keys are supplied by a protected, peer-scoped key resolver and MUST
be distinct from Ed25519 signing keys and bridge Bearer credentials. This module
does not generate, persist, negotiate, or export key material.
"""
from __future__ import annotations

import struct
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


def _validate_context(sender: str, recipient: str, session: str, sequence: int) -> None:
    if (not isinstance(sender, str) or not _DEVICE.fullmatch(sender)
        or not isinstance(recipient, str) or not _DEVICE.fullmatch(recipient)
        or sender == recipient or not isinstance(session, str) or not _SESSION.fullmatch(session)
        or type(sequence) is not int or not 0 <= sequence <= 2**63 - 1):
        raise ValueError("Contexte de chiffrement ORION invalide.")


def _aad(sender: str, recipient: str, session: str, sequence: int, key_version: int) -> bytes:
    return ("ORION-SYNC-AEAD-V1\\n" + sender + "\\n" + recipient + "\\n"
            + session + "\\n" + str(sequence) + "\\n" + str(key_version)).encode("ascii")


class AesGcmSyncWireCipher:
    """Peer-scoped AEAD with versioned keys and metadata-bound associated data."""
    def __init__(self, *, active_key_version: Callable[[str], int],
                 key_resolver: Callable[[str, int], bytes]):
        if not callable(active_key_version) or not callable(key_resolver):
            raise ValueError("Un résolveur de clés pair-à-pair protégé est obligatoire.")
        self._active = active_key_version
        self._resolve = key_resolver

    def _key(self, peer_id: str, version: int) -> bytes:
        if not _DEVICE.fullmatch(peer_id) or type(version) is not int or version <= 0:
            raise ValueError("Identité ou version de clé invalide.")
        key = self._resolve(peer_id, version)
        if not isinstance(key, bytes) or len(key) != KEY_BYTES:
            raise ValueError("Le résolveur doit fournir une clé AES-256.")
        return key

    def encrypt(self, plaintext: bytes, *, sender_device_id: str,
                recipient_device_id: str, session_id: str, sequence: int) -> bytes:
        _validate_context(sender_device_id, recipient_device_id, session_id, sequence)
        if not isinstance(plaintext, bytes) or not 1 <= len(plaintext) <= MAX_ENVELOPE_BYTES - 64:
            raise ValueError("Message signé vide ou trop volumineux.")
        version = self._active(recipient_device_id)
        key = self._key(recipient_device_id, version)
        import os
        nonce = os.urandom(NONCE_BYTES)
        ciphertext = AESGCM(key).encrypt(
            nonce, plaintext, _aad(sender_device_id, recipient_device_id, session_id, sequence, version)
        )
        envelope = MAGIC + bytes((VERSION,)) + struct.pack(">I", version) + nonce + ciphertext
        if len(envelope) > MAX_ENVELOPE_BYTES:
            raise ValueError("Enveloppe chiffrée supérieure à la limite.")
        return envelope

    def decrypt(self, envelope: bytes, *, sender_device_id: str,
                recipient_device_id: str, session_id: str, sequence: int) -> bytes:
        _validate_context(sender_device_id, recipient_device_id, session_id, sequence)
        minimum = len(MAGIC) + 1 + 4 + NONCE_BYTES + TAG_BYTES + 1
        if not isinstance(envelope, bytes) or not minimum <= len(envelope) <= MAX_ENVELOPE_BYTES:
            raise ValueError("Enveloppe chiffrée invalide.")
        if envelope[:len(MAGIC)] != MAGIC or envelope[len(MAGIC)] != VERSION:
            raise ValueError("Format de chiffrement ORION inconnu.")
        offset = len(MAGIC) + 1
        version = struct.unpack(">I", envelope[offset:offset + 4])[0]
        if version <= 0:
            raise ValueError("Version de clé invalide.")
        nonce_start = offset + 4
        nonce = envelope[nonce_start:nonce_start + NONCE_BYTES]
        ciphertext = envelope[nonce_start + NONCE_BYTES:]
        key = self._key(sender_device_id, version)
        try:
            return AESGCM(key).decrypt(
                nonce, ciphertext,
                _aad(sender_device_id, recipient_device_id, session_id, sequence, version)
            )
        except InvalidTag as exc:
            raise PermissionError("Authentification AEAD échouée : clé, pair ou contexte incorrect.") from exc
