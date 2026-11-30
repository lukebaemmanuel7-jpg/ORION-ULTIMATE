"""AES-256-GCM adapter for the Termux sync journal.

Key custody is intentionally outside this module. A platform key resolver must
return 32-byte keys by version and identify the active version. Never persist
those keys beside the SQLite database or hard-code them in source.
"""
from __future__ import annotations

import os
from typing import Callable

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.ciphers.aead import AESGCM


class AesGcmSyncCipher:
    NONCE_BYTES = 12
    KEY_BYTES = 32
    TAG_BYTES = 16

    def __init__(
        self,
        *,
        active_key_version: Callable[[], int],
        key_resolver: Callable[[int], bytes],
    ):
        if not callable(active_key_version) or not callable(key_resolver):
            raise ValueError("Un résolveur de clés protégé est obligatoire.")
        self._active_key_version = active_key_version
        self._key_resolver = key_resolver

    def _key(self, version: int) -> bytes:
        if type(version) is not int or version <= 0:
            raise ValueError("Version de clé invalide.")
        key = self._key_resolver(version)
        if not isinstance(key, bytes) or len(key) != self.KEY_BYTES:
            raise ValueError("Le résolveur doit fournir une clé AES-256.")
        return key

    def encrypt(self, plaintext: bytes, associated_data: bytes) -> tuple[int, bytes]:
        if not isinstance(plaintext, bytes) or not plaintext:
            raise ValueError("Texte clair invalide.")
        if not isinstance(associated_data, bytes):
            raise ValueError("Données associées invalides.")
        version = self._active_key_version()
        key = self._key(version)
        nonce = os.urandom(self.NONCE_BYTES)
        ciphertext = AESGCM(key).encrypt(nonce, plaintext, associated_data)
        return version, nonce + ciphertext

    def decrypt(self, envelope: bytes, associated_data: bytes, key_version: int) -> bytes:
        if (not isinstance(envelope, bytes)
            or len(envelope) <= self.NONCE_BYTES + self.TAG_BYTES
            or not isinstance(associated_data, bytes)):
            raise ValueError("Enveloppe chiffrée invalide.")
        key = self._key(key_version)
        nonce, ciphertext = envelope[:self.NONCE_BYTES], envelope[self.NONCE_BYTES:]
        try:
            return AESGCM(key).decrypt(nonce, ciphertext, associated_data)
        except InvalidTag as exc:
            raise ValueError("Authentification AES-GCM échouée.") from exc


def open_encrypted_sync_journal(
    database_path,
    *,
    active_key_version: Callable[[], int],
    key_resolver: Callable[[int], bytes],
    capacity: int = 2048,
):
    """Build the production-shaped SQLite store with the AES-GCM adapter.

    The caller remains responsible for injecting a protected key resolver.
    This helper never supplies a default key source or plaintext fallback.
    """
    from orion_sync_journal import SQLiteSyncJournalStore

    cipher = AesGcmSyncCipher(
        active_key_version=active_key_version,
        key_resolver=key_resolver,
    )
    return SQLiteSyncJournalStore(
        database_path,
        encrypt=cipher.encrypt,
        decrypt=cipher.decrypt,
        capacity=capacity,
    )
