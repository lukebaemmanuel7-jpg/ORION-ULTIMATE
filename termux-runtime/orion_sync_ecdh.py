"""P-256 ECDH adapter for ORION's signed pairing v2 and HKDF schedule.

Private-key creation and custody are deliberately injected. Android uses the
non-exportable Android Keystore implementation; Termux may supply a protected
host signer/key-agreement service. This adapter never serializes private keys.
"""
from __future__ import annotations

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec

from orion_federation import FederatedDevice
from orion_sync_key_schedule import derive_pairwise_sync_key


class EcdhP256KeyAgreement:
    def __init__(self, private_key: ec.EllipticCurvePrivateKey):
        if (not isinstance(private_key, ec.EllipticCurvePrivateKey)
            or not isinstance(private_key.curve, ec.SECP256R1)):
            raise ValueError("Une clé privée ECDH secp256r1 est obligatoire.")
        self._private_key = private_key

    @property
    def public_key_x509(self) -> bytes:
        return self._private_key.public_key().public_bytes(
            serialization.Encoding.DER,
            serialization.PublicFormat.SubjectPublicKeyInfo,
        )

    def derive_shared_secret(self, peer_public_key_x509: bytes) -> bytes:
        if not isinstance(peer_public_key_x509, bytes) or not 80 <= len(peer_public_key_x509) <= 256:
            raise ValueError("Clé publique ECDH encodée invalide.")
        peer = serialization.load_der_public_key(peer_public_key_x509)
        if (not isinstance(peer, ec.EllipticCurvePublicKey)
            or not isinstance(peer.curve, ec.SECP256R1)):
            raise ValueError("La clé publique du pair doit être secp256r1.")
        secret = self._private_key.exchange(ec.ECDH(), peer)
        if len(secret) != 32:
            raise ValueError("Secret ECDH P-256 inattendu.")
        return secret

    def derive_sync_key(
        self,
        *,
        local_device: FederatedDevice,
        peer_device: FederatedDevice,
        sender_device_id: str,
        recipient_device_id: str,
        key_version: int,
    ) -> bytes:
        if (not local_device.valid() or not peer_device.valid()
            or local_device.protocol_version != 2 or peer_device.protocol_version != 2
            or self.public_key_x509 != local_device.key_agreement_public_key):
            raise PermissionError("Identité ECDH locale ou distante non liée à la clé privée.")
        if {sender_device_id, recipient_device_id} != {local_device.device_id, peer_device.device_id}:
            raise PermissionError("Direction étrangère à la paire approuvée.")
        secret = bytearray(self.derive_shared_secret(peer_device.key_agreement_public_key))
        try:
            return derive_pairwise_sync_key(
                bytes(secret),
                local_device_id=local_device.device_id,
                peer_device_id=peer_device.device_id,
                local_signing_key_id=local_device.signing_key_id,
                peer_signing_key_id=peer_device.signing_key_id,
                sender_device_id=sender_device_id,
                recipient_device_id=recipient_device_id,
                key_version=key_version,
            )
        finally:
            secret[:] = b"\x00" * len(secret)
