"""P-256 ECDSA sync signatures using ORION's fixed 64-byte r||s wire form.

Private-key custody is injected by the host. Android Keystore can provide the
signing callback without exporting private material; this module verifies the
callback's output and verifies Android public identities on Termux.
"""
from __future__ import annotations

import hashlib
from typing import Callable

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec, utils

from orion_federation import FederatedDevice

P256_ORDER = int("FFFFFFFF00000000FFFFFFFFFFFFFFFFBCE6FAADA7179E84F3B9CAC2FC632551", 16)
P256_HALF_ORDER = P256_ORDER >> 1
CHALLENGE_DOMAIN = b"ORION-P256-SIGNER-CHECK-V1\x00"


def _public_key(identity: FederatedDevice):
    if not isinstance(identity, FederatedDevice) or not identity.valid():
        raise ValueError("Identité fédérée invalide.")
    key = serialization.load_der_public_key(identity.signing_public_key)
    if not isinstance(key, ec.EllipticCurvePublicKey) or not isinstance(key.curve, ec.SECP256R1):
        raise ValueError("La clé publique doit être une clé EC secp256r1.")
    return key


def raw_signature_to_der(raw: bytes) -> bytes:
    if not isinstance(raw, bytes) or len(raw) != 64:
        raise ValueError("Signature P-256 brute de 64 octets obligatoire.")
    r = int.from_bytes(raw[:32], "big")
    s = int.from_bytes(raw[32:], "big")
    if not 1 <= r < P256_ORDER or not 1 <= s <= P256_HALF_ORDER:
        raise ValueError("Signature P-256 non canonique.")
    return utils.encode_dss_signature(r, s)


def der_signature_to_raw(der: bytes) -> bytes:
    if not isinstance(der, bytes) or not 8 <= len(der) <= 80:
        raise ValueError("Signature DER P-256 invalide.")
    r, s = utils.decode_dss_signature(der)
    if not 1 <= r < P256_ORDER or not 1 <= s < P256_ORDER:
        raise ValueError("Composante ECDSA hors limites.")
    s = min(s, P256_ORDER - s)
    return r.to_bytes(32, "big") + s.to_bytes(32, "big")


class EcdsaP256SyncSigner:
    """Wrap a protected Android/host signer callback without receiving its key."""

    def __init__(self, identity: FederatedDevice, sign_bytes: Callable[[bytes], bytes]):
        self.identity = identity
        self._public = _public_key(identity)
        if not callable(sign_bytes):
            raise TypeError("Fournisseur de signature obligatoire.")
        self._sign_bytes = sign_bytes
        challenge = CHALLENGE_DOMAIN + hashlib.sha256(
            identity.device_id.encode("ascii") + identity.signing_key_id.encode("ascii")
        ).digest()
        raw = sign_bytes(challenge)
        self._verify_callback_output(challenge, raw)

    def _verify_callback_output(self, message: bytes, raw: bytes) -> None:
        der = raw_signature_to_der(raw)
        self._public.verify(der, message, ec.ECDSA(hashes.SHA256()))

    def __call__(self, message: bytes) -> bytes:
        if not isinstance(message, bytes) or not 1 <= len(message) <= 6 * 1024 * 1024:
            raise ValueError("Message vide ou trop volumineux.")
        raw = self._sign_bytes(message)
        self._verify_callback_output(message, raw)
        return raw


class EcdsaP256SyncVerifier:
    def __call__(self, peer: FederatedDevice, message: bytes, signature: bytes) -> bool:
        if not isinstance(message, bytes) or not message or len(message) > 6 * 1024 * 1024:
            return False
        try:
            public = _public_key(peer)
            public.verify(raw_signature_to_der(signature), message, ec.ECDSA(hashes.SHA256()))
            return True
        except (ValueError, TypeError, InvalidSignature):
            return False


def verify_sync_signature(peer: FederatedDevice, message: bytes, signature: bytes) -> bool:
    return EcdsaP256SyncVerifier()(peer, message, signature)
