"""Adapters from the common ORION key contract to Termux software stores.

The original TermuxKeyProviderAdapter handles symmetric integrity/encryption
keys. TermuxFederationKeyProviderAdapter separately handles P-256 signing;
both are software-backed and process-exportable, never hardware-backed.
"""
from __future__ import annotations

import hashlib
import hmac
from pathlib import Path

from orion_key_provider_contract import (
    KeyAlgorithm,
    KeyPurpose,
    KeyReference,
    ProviderCapabilities,
    require_capability,
)
from orion_termux_key_provider import TermuxSoftwareKeyProvider


class TermuxKeyProviderAdapter:
    """Common-contract adapter for Termux integrity and encryption keys."""

    PROVIDER_ID = "termux-software"

    def __init__(self, private_directory: str | Path):
        self._store = TermuxSoftwareKeyProvider(private_directory)
        self._capabilities = ProviderCapabilities(
            provider_id=self.PROVIDER_ID,
            supported_purposes=frozenset({KeyPurpose.INTEGRITY, KeyPurpose.ENCRYPTION}),
            supported_algorithms=frozenset({
                KeyAlgorithm.HMAC_SHA256,
                KeyAlgorithm.AES_256_GCM,
            }),
            hardware_backed=False,
            private_material_exportable=True,
            signing_supported=False,
        )

    @property
    def capabilities(self) -> ProviderCapabilities:
        return self._capabilities

    def _validate(self, reference: KeyReference) -> None:
        require_capability(self, reference)
        expected = {
            KeyPurpose.INTEGRITY: KeyAlgorithm.HMAC_SHA256,
            KeyPurpose.ENCRYPTION: KeyAlgorithm.AES_256_GCM,
        }
        if expected.get(reference.purpose) is not reference.algorithm:
            raise ValueError("Couple usage/algorithme incompatible.")

    def create_or_load(self, reference: KeyReference) -> bytes:
        self._validate(reference)
        if reference.purpose is KeyPurpose.SIGNING:
            raise NotImplementedError("Le fournisseur Termux ne gère pas la signature asymétrique.")
        return self._store.get_key(
            reference.purpose.value,
            key_id=reference.key_id,
            version=reference.version,
        )

    def sign(self, reference: KeyReference, message: bytes) -> bytes:
        self._validate(reference)
        if reference.purpose is not KeyPurpose.INTEGRITY:
            raise NotImplementedError("La primitive MAC est réservée à l'intégrité.")
        if not isinstance(message, bytes):
            raise TypeError("Le message doit être de type bytes.")
        return hmac.new(self.create_or_load(reference), message, hashlib.sha256).digest()

    def verify(self, reference: KeyReference, message: bytes, signature: bytes) -> bool:
        if not isinstance(signature, bytes):
            return False
        try:
            expected = self.sign(reference, message)
        except (ValueError, TypeError, PermissionError, NotImplementedError, RuntimeError):
            return False
        return hmac.compare_digest(expected, signature)

    def rotate(self, reference: KeyReference) -> KeyReference:
        self._validate(reference)
        if reference.purpose is KeyPurpose.SIGNING:
            raise NotImplementedError("La rotation de clés de signature n'est pas prise en charge.")
        rotated = KeyReference(
            provider_id=reference.provider_id,
            key_id=reference.key_id,
            version=reference.version + 1,
            purpose=reference.purpose,
            algorithm=reference.algorithm,
        )
        # Materialize the new version before returning its reference. Migration
        # and retirement of the previous version remain caller transactions.
        self.create_or_load(rotated)
        return rotated



class TermuxFederationKeyProviderAdapter:
    """Common-contract adapter for software-backed P-256 device signing.

    KeyReference.key_id is the stable device ID. Public key bytes may be
    returned by create_or_load; private material is never returned. The
    provider is explicitly software-backed and process-exportable.
    """
    PROVIDER_ID = "termux-federation-software"

    def __init__(self, private_directory: str | Path):
        from orion_termux_federation_keystore import TermuxFederationKeyStore
        self._store = TermuxFederationKeyStore(private_directory)
        self._capabilities = ProviderCapabilities(
            provider_id=self.PROVIDER_ID,
            supported_purposes=frozenset({KeyPurpose.SIGNING}),
            supported_algorithms=frozenset({KeyAlgorithm.ECDSA_P256_SHA256}),
            hardware_backed=False,
            private_material_exportable=True,
            signing_supported=True,
        )

    @property
    def capabilities(self) -> ProviderCapabilities:
        return self._capabilities

    def _identity(self, reference: KeyReference):
        require_capability(self, reference)
        if (reference.purpose is not KeyPurpose.SIGNING
            or reference.algorithm is not KeyAlgorithm.ECDSA_P256_SHA256
            or reference.version != 1):
            raise ValueError("Référence de signature Termux non prise en charge.")
        return self._store.create_or_load_identity(reference.key_id, reference.key_id)

    def create_or_load(self, reference: KeyReference) -> bytes:
        return self._identity(reference).signing_public_key

    def _existing_identity(self, reference: KeyReference):
        require_capability(self, reference)
        if (reference.purpose is not KeyPurpose.SIGNING
            or reference.algorithm is not KeyAlgorithm.ECDSA_P256_SHA256
            or reference.version != 1):
            raise ValueError("Référence de signature Termux non prise en charge.")
        return self._store.load_identity(reference.key_id, reference.key_id)

    def sign(self, reference: KeyReference, message: bytes) -> bytes:
        self._existing_identity(reference)
        return self._store.sign(reference.key_id, message)

    def verify(self, reference: KeyReference, message: bytes, signature: bytes) -> bool:
        try:
            from orion_sync_ecdsa import EcdsaP256SyncVerifier
            identity = self._existing_identity(reference)
            return EcdsaP256SyncVerifier()(identity, message, signature)
        except (ValueError, TypeError, PermissionError, RuntimeError, NotImplementedError):
            return False

    def rotate(self, reference: KeyReference) -> KeyReference:
        self._identity(reference)
        raise NotImplementedError(
            "La rotation d'identité fédérée exige un nouvel enrôlement approuvé et une migration de confiance."
        )
