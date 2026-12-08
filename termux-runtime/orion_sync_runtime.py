"""Fail-closed startup integration for ORION's authenticated sync runtime.

This module wires the authenticated registry into the actual receive handler.
Platform key custody, signing and TLS termination remain host responsibilities
and are mandatory injected dependencies; this module supplies no insecure
fallbacks.
"""
from __future__ import annotations

from pathlib import Path
from typing import Callable

from orion_federation import FederatedDevice, ReplayGuard
from orion_sync_https_handler import OrionSyncHttpsReceiveHandler
from orion_trust_registry import OrionAuthenticatedTrustRegistry


class RegistryBackedSyncTrust:
    """Permission-aware adapter consumed by the signed sync receiver."""

    def __init__(self, registry: OrionAuthenticatedTrustRegistry):
        self.registry = registry

    def get_trusted_device(self, device_id: str, key_id: str) -> FederatedDevice | None:
        # Receiving an inbound sync batch requires an explicit write grant.
        if not self.registry.authorize(device_id, key_id, "sync:write"):
            return None
        return self.registry.get_trusted_device(device_id, key_id)

    def get_trusted_device_by_id(self, device_id: str) -> FederatedDevice | None:
        device = self.registry.get_trusted_device_by_id(device_id)
        if device is None or not self.registry.authorize(
            device.device_id, device.signing_key_id, "sync:write"
        ):
            return None
        return device

    def is_trusted(self, device_id: str, key_id: str) -> bool:
        return self.registry.is_trusted(device_id, key_id)

    def is_authorized(self, device_id: str, key_id: str,
                      permission: str, domain: str | None = None) -> bool:
        return self.registry.authorize(
            device_id, key_id, permission, domain=domain
        )


class OrionSyncTrustRuntime:
    """Owns registry startup and produces the only supported receive handler.

    Construction verifies the registry MACs, audit chain and every record
    before exposing a handler. A corrupted registry or missing platform key
    prevents the runtime from starting.
    """

    def __init__(
        self,
        database_path: str | Path,
        *,
        integrity_key_provider: Callable[[], bytes],
        verify_device_proof: Callable[[FederatedDevice, bytes, bytes], bool],
        verify_admin_approval: Callable[[bytes, bytes], bool],
    ):
        self.registry = OrionAuthenticatedTrustRegistry(
            database_path,
            integrity_key_provider=integrity_key_provider,
            verify_device_proof=verify_device_proof,
            verify_admin_approval=verify_admin_approval,
        )
        if not self.registry.verify_integrity():
            self.registry.close()
            raise RuntimeError("Intégrité du registre de confiance non vérifiée.")
        self.trust_store = RegistryBackedSyncTrust(self.registry)

    def create_receive_handler(
        self,
        *,
        inbox,
        local_device: FederatedDevice,
        signer: Callable[[bytes], bytes],
        verifier: Callable[[FederatedDevice, bytes, bytes], bool],
        replay_guard: ReplayGuard,
    ) -> OrionSyncHttpsReceiveHandler:
        from orion_sync_replay import SQLiteReplayGuard
        if not isinstance(replay_guard, SQLiteReplayGuard):
            raise TypeError("Le runtime réseau Termux exige un garde anti-rejeu SQLite durable.")
        if not self.registry.verify_integrity():
            raise RuntimeError("Registre de confiance altéré; synchronisation arrêtée.")
        if not isinstance(local_device, FederatedDevice) or local_device.protocol_version != 1:
            raise ValueError("Le récepteur JSON historique est réservé aux identités v1.")
        return OrionSyncHttpsReceiveHandler(
            inbox=inbox,
            trust_store=self.trust_store,
            local_device=local_device,
            signer=signer,
            verifier=verifier,
            replay_guard=replay_guard,
        )

 
    def create_encrypted_receive_handler(
        self, *, inbox, local_device: FederatedDevice, signer,
        verifier, replay_guard, wire_cipher,
    ):
        """Create the AEAD-only receive path after revalidating the trust registry."""
        from orion_sync_encrypted_https_handler import OrionEncryptedSyncHttpsReceiveHandler
        from orion_sync_replay import SQLiteReplayGuard
        if not isinstance(replay_guard, SQLiteReplayGuard):
            raise TypeError("Le runtime réseau Termux exige un garde anti-rejeu SQLite durable.")
        if not self.registry.verify_integrity():
            raise RuntimeError("Registre de confiance altéré; synchronisation arrêtée.")
        if (not isinstance(local_device, FederatedDevice) or not local_device.valid()
            or local_device.protocol_version != 2):
            raise ValueError("Une identité locale de protocole v2 est obligatoire.")
        return OrionEncryptedSyncHttpsReceiveHandler(
            inbox=inbox, trust_store=self.trust_store,
            local_device=local_device, signer=signer, verifier=verifier,
            replay_guard=replay_guard, wire_cipher=wire_cipher,
        )

    def create_encrypted_https_server(
        self, *, host: str, port: int, ssl_context,
        inbox, local_device: FederatedDevice, signer, verifier,
        replay_guard, wire_cipher, allow_lan: bool = False,
    ):
        """Build, but do not start, the AEAD-only mTLS HTTPS server."""
        from orion_sync_transport import OrionSyncHttpsServer
        handler = self.create_encrypted_receive_handler(
            inbox=inbox, local_device=local_device, signer=signer,
            verifier=verifier, replay_guard=replay_guard, wire_cipher=wire_cipher,
        )
        return OrionSyncHttpsServer(
            host, port, ssl_context=ssl_context,
            receive_handler=handler, allow_lan=allow_lan,
        )

    def close(self) -> None:
        self.registry.close()
