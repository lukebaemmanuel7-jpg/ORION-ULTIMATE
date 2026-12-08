"""Directional peer-key derivation for ORION sync AEAD.

The caller supplies a fresh authenticated ECDH shared secret from the paired
devices. This module never stores or negotiates private keys.
"""
from __future__ import annotations

import hashlib
import re

from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.kdf.hkdf import HKDF

_DEVICE = re.compile(r"[A-Za-z0-9._-]{8,80}")
_KEY_ID = re.compile(r"[a-f0-9]{64}")


def derive_pairwise_sync_key(
    shared_secret: bytes,
    *,
    local_device_id: str,
    peer_device_id: str,
    local_signing_key_id: str,
    peer_signing_key_id: str,
    sender_device_id: str,
    recipient_device_id: str,
    key_version: int,
) -> bytes:
    if not isinstance(shared_secret, bytes) or not 32 <= len(shared_secret) <= 128:
        raise ValueError("Secret ECDH authentifié invalide.")
    if (not isinstance(local_device_id, str) or not _DEVICE.fullmatch(local_device_id)
        or not isinstance(peer_device_id, str) or not _DEVICE.fullmatch(peer_device_id)
        or local_device_id == peer_device_id
        or not isinstance(local_signing_key_id, str) or not _KEY_ID.fullmatch(local_signing_key_id)
        or not isinstance(peer_signing_key_id, str) or not _KEY_ID.fullmatch(peer_signing_key_id)
        or type(key_version) is not int or key_version <= 0):
        raise ValueError("Identité de pair ou version de clé invalide.")
    if not (
        (sender_device_id == local_device_id and recipient_device_id == peer_device_id)
        or (sender_device_id == peer_device_id and recipient_device_id == local_device_id)
    ):
        raise ValueError("Direction de dérivation étrangère à la paire locale.")
    identities = sorted((
        (local_device_id, local_signing_key_id),
        (peer_device_id, peer_signing_key_id),
    ))
    salt_material = (
        "ORION-SYNC-PAIR-SALT-V1\\n"
        + identities[0][0] + "\\n" + identities[0][1] + "\\n"
        + identities[1][0] + "\\n" + identities[1][1]
    ).encode("ascii")
    salt = hashlib.sha256(salt_material).digest()
    info = (
        "ORION-SYNC-AEAD-KEY-V1\\n" + sender_device_id + "\\n"
        + recipient_device_id + "\\n" + str(key_version)
    ).encode("ascii")
    return HKDF(algorithm=hashes.SHA256(), length=32, salt=salt, info=info).derive(shared_secret)
