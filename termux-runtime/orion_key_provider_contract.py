"""Platform-neutral contracts for ORION cryptographic key providers.

This module defines the stable vocabulary shared by Android, Termux and PC
runtimes. It does not claim that the platform adapters have been implemented.
Private key material must never be serialized by this contract.
"""
from __future__ import annotations

from dataclasses import dataclass
from enum import Enum
from typing import Protocol, runtime_checkable


class KeyPurpose(str, Enum):
    INTEGRITY = "integrity"
    ENCRYPTION = "encryption"
    SIGNING = "signing"


class KeyAlgorithm(str, Enum):
    HMAC_SHA256 = "HMAC-SHA256"
    AES_256_GCM = "AES-256-GCM"
    ED25519 = "Ed25519"
    ECDSA_P256_SHA256 = "ECDSA-P256-SHA256"


_ALLOWED_ALGORITHMS_BY_PURPOSE = {
    KeyPurpose.INTEGRITY: frozenset({KeyAlgorithm.HMAC_SHA256}),
    KeyPurpose.ENCRYPTION: frozenset({KeyAlgorithm.AES_256_GCM}),
    KeyPurpose.SIGNING: frozenset({
        KeyAlgorithm.ED25519,
        KeyAlgorithm.ECDSA_P256_SHA256,
    }),
}


@dataclass(frozen=True, order=True)
class KeyReference:
    """Non-secret key handle; never contains key bytes or export material."""
    provider_id: str
    key_id: str
    version: int
    purpose: KeyPurpose
    algorithm: KeyAlgorithm

    def __post_init__(self) -> None:
        for label, value in (("provider_id", self.provider_id), ("key_id", self.key_id)):
            if not isinstance(value, str) or not value or len(value) > 96:
                raise ValueError(f"{label} invalide.")
            if any(ch not in "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789._-" for ch in value):
                raise ValueError(f"{label} invalide.")
        if isinstance(self.version, bool) or not isinstance(self.version, int) or self.version < 1:
            raise ValueError("Version de clé invalide.")
        if not isinstance(self.purpose, KeyPurpose) or not isinstance(self.algorithm, KeyAlgorithm):
            raise ValueError("Usage ou algorithme de clé invalide.")
        if self.algorithm not in _ALLOWED_ALGORITHMS_BY_PURPOSE[self.purpose]:
            raise ValueError(
                f"Algorithme {self.algorithm.value} incompatible avec l'usage "
                f"{self.purpose.value}."
            )


@dataclass(frozen=True)
class ProviderCapabilities:
    provider_id: str
    supported_purposes: frozenset[KeyPurpose]
    supported_algorithms: frozenset[KeyAlgorithm]
    hardware_backed: bool
    private_material_exportable: bool
    signing_supported: bool

    def __post_init__(self) -> None:
        if not isinstance(self.provider_id, str) or not self.provider_id:
            raise ValueError("Identifiant fournisseur obligatoire.")
        if not self.supported_purposes or not self.supported_purposes.issubset(_ALLOWED_ALGORITHMS_BY_PURPOSE):
            raise ValueError("Usages cryptographiques fournisseur invalides.")
        if not self.supported_algorithms:
            raise ValueError("Au moins un algorithme pris en charge est obligatoire.")
        allowed = frozenset(
            algorithm
            for purpose in self.supported_purposes
            for algorithm in _ALLOWED_ALGORITHMS_BY_PURPOSE[purpose]
        )
        if not self.supported_algorithms.issubset(allowed):
            raise ValueError("Algorithme annoncé incompatible avec les usages du fournisseur.")
        if self.signing_supported != (KeyPurpose.SIGNING in self.supported_purposes):
            raise ValueError("Capacités de signature incohérentes.")
        if self.hardware_backed and self.private_material_exportable:
            raise ValueError("Une clé privée matérielle ne peut pas être déclarée exportable.")


@runtime_checkable
class KeyProvider(Protocol):
    """Common adapter contract; methods must fail closed on unsupported use."""

    @property
    def capabilities(self) -> ProviderCapabilities: ...

    def create_or_load(self, reference: KeyReference) -> bytes:
        """Return secret bytes only for exportable symmetric keys."""
        ...

    def sign(self, reference: KeyReference, message: bytes) -> bytes:
        """Sign without returning private key material."""
        ...

    def verify(self, reference: KeyReference, message: bytes, signature: bytes) -> bool:
        ...

    def rotate(self, reference: KeyReference) -> KeyReference:
        """Create next version; callers must coordinate transactional migration."""
        ...


def require_capability(provider: KeyProvider, reference: KeyReference) -> None:
    caps = provider.capabilities
    if reference.provider_id != caps.provider_id:
        raise PermissionError("La référence appartient à un autre fournisseur.")
    if reference.purpose not in caps.supported_purposes:
        raise NotImplementedError(f"Usage non pris en charge: {reference.purpose.value}")
    if reference.algorithm not in caps.supported_algorithms:
        raise NotImplementedError(f"Algorithme non pris en charge: {reference.algorithm.value}")
