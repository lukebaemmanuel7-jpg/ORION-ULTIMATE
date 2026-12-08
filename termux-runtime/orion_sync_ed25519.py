"""Ed25519 signing and verification adapter for ORION sync.

Private-key custody is deliberately injected by the host. On Termux this
module does NOT create, persist, derive, or protect private keys. A caller may
bridge an OS-backed key service through the signer callback; ordinary
cryptography private-key objects are suitable for tests/development only.
"""
from __future__ import annotations

import hashlib
from typing import Callable

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives.asymmetric.ed25519 import (
    Ed25519PublicKey,
)
from cryptography.hazmat.primitives.serialization import Encoding, PublicFormat

from orion_federation import FederatedDevice


CHALLENGE_DOMAIN = b"ORION-ED25519-SIGNER-CHECK-V1\x00"


def raw_public_key(public_key: Ed25519PublicKey) -> bytes:
    if not isinstance(public_key, Ed25519PublicKey):
        raise TypeError("Une clé publique Ed25519 est obligatoire.")
    return public_key.public_bytes(Encoding.Raw, PublicFormat.Raw)


class Ed25519SyncSigner:
    """Adapt a protected host signing operation to the sync protocol callback.

    The challenge check proves that the injected signing operation controls
    the private key corresponding to the public key pinned in this identity.
    The callback must keep key material inside its own protected boundary.
    """

    def __init__(self, identity: FederatedDevice, sign_bytes: Callable[[bytes], bytes]):
        if not isinstance(identity, FederatedDevice) or not identity.valid():
            raise ValueError("Identité fédérée invalide.")
        if len(identity.signing_public_key) != 32 or not callable(sign_bytes):
            raise ValueError("Clé publique Ed25519 ou fournisseur de signature invalide.")
        self.identity = identity
        self._sign_bytes = sign_bytes
        self._public_key = Ed25519PublicKey.from_public_bytes(identity.signing_public_key)
        challenge = CHALLENGE_DOMAIN + hashlib.sha256(
            identity.device_id.encode("utf-8") + identity.signing_key_id.encode("ascii")
        ).digest()
        signature = sign_bytes(challenge)
        if not isinstance(signature, bytes) or len(signature) != 64:
            raise ValueError("Le fournisseur Ed25519 doit retourner une signature de 64 octets.")
        try:
            self._public_key.verify(signature, challenge)
        except (InvalidSignature, ValueError) as exc:
            raise PermissionError("La clé privée ne correspond pas à l'identité épinglée.") from exc

    def __call__(self, message: bytes) -> bytes:
        if not isinstance(message, bytes) or not message or len(message) > 6 * 1024 * 1024:
            raise ValueError("Message de signature vide ou trop volumineux.")
        signature = self._sign_bytes(message)
        if not isinstance(signature, bytes) or len(signature) != 64:
            raise ValueError("Signature Ed25519 invalide.")
        return signature


class Ed25519SyncVerifier:
    """Callable verifier compatible with federation and sync protocol APIs."""

    def __call__(self, peer: FederatedDevice, message: bytes, signature: bytes) -> bool:
        if (not isinstance(peer, FederatedDevice) or not peer.valid()
            or len(peer.signing_public_key) != 32
            or not isinstance(message, bytes) or not isinstance(signature, bytes)
            or len(signature) != 64):
            return False
        try:
            Ed25519PublicKey.from_public_bytes(peer.signing_public_key).verify(signature, message)
            return True
        except (InvalidSignature, ValueError, TypeError):
            return False


def build_sync_signer(identity: FederatedDevice, sign_bytes: Callable[[bytes], bytes]):
    """Return the protocol-compatible callable after key-possession validation."""
    return Ed25519SyncSigner(identity, sign_bytes)


def verify_sync_signature(peer: FederatedDevice, message: bytes, signature: bytes) -> bool:
    """Convenience function for pairing, wire-message and ACK verification."""
    return Ed25519SyncVerifier()(peer, message, signature)
