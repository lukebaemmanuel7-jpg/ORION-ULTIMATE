"""Verified inbound sync gate for Termux transports.

This layer resolves an exact pinned public identity, verifies the complete
canonical signed envelope and replay window, then hands it to an injected
durable encrypted approval inbox. It never imports records or auto-approves.
"""
from __future__ import annotations

import json
from typing import Callable

from orion_federation import FederatedDevice, PeerTrustStore, ReplayGuard
from orion_sync_protocol import VerifiedSyncMessage, verify_signed_sync_message

MAX_WIRE_BYTES = 6 * 1024 * 1024


class OrionSyncReceiveGate:
    """Authenticate inbound wire data before durable staging for user approval.

    resolve_peer(device_id, key_id) must return the exact pinned public identity.
    stage_for_approval(raw_wire, verified_message) must durably encrypt and
    persist the original wire before returning a signed acknowledgement.
    The callback must raise on persistence failure and must never import data.
    """

    def __init__(
        self,
        *,
        local_device_id: str,
        trust_store: PeerTrustStore,
        resolve_peer: Callable[[str, str], FederatedDevice | None],
        verifier: Callable[[FederatedDevice, bytes, bytes], bool],
        replay_guard: ReplayGuard,
        stage_for_approval: Callable[[bytes, VerifiedSyncMessage], bytes],
    ):
        if not isinstance(local_device_id, str) or not local_device_id:
            raise ValueError("Identité locale obligatoire.")
        if not callable(resolve_peer) or not callable(verifier):
            raise TypeError("Résolveur d'identité et vérificateur obligatoires.")
        if not callable(getattr(replay_guard, "accept", None)):
            raise TypeError("Un garde anti-rejeu compatible est obligatoire.")
        if not callable(stage_for_approval):
            raise TypeError("Une boîte de réception durable est obligatoire.")
        self.local_device_id = local_device_id
        self.trust_store = trust_store
        self.resolve_peer = resolve_peer
        self.verifier = verifier
        self.replay_guard = replay_guard
        self.stage_for_approval = stage_for_approval

    def receive_wire(self, raw: bytes) -> bytes:
        if not isinstance(raw, bytes) or not 1 <= len(raw) <= MAX_WIRE_BYTES:
            raise ValueError("Enveloppe réseau vide ou trop volumineuse.")
        try:
            header = json.loads(raw.decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError) as exc:
            raise ValueError("Enveloppe réseau malformée.") from exc
        if not isinstance(header, dict):
            raise ValueError("En-tête réseau invalide.")
        sender_id = header.get("sender_device_id")
        key_id = header.get("sender_key_id")
        recipient_id = header.get("recipient_device_id")
        if recipient_id != self.local_device_id:
            raise PermissionError("Message destiné à un autre appareil.")
        if not isinstance(sender_id, str) or not isinstance(key_id, str):
            raise ValueError("Identité d'émetteur absente.")
        peer = self.resolve_peer(sender_id, key_id)
        if (not isinstance(peer, FederatedDevice) or not peer.valid()
            or peer.device_id != sender_id or peer.signing_key_id != key_id):
            raise PermissionError("Aucune identité publique approuvée pour cette clé exacte.")
        verified = verify_signed_sync_message(
            raw,
            expected_sender=peer,
            expected_recipient_device_id=self.local_device_id,
            trust_store=self.trust_store,
            verifier=self.verifier,
            replay_guard=self.replay_guard,
        )
        # The inbox callback is the only path to an ACK. A failed or volatile
        # staging operation must raise, so the sender cannot discard its outbox.
        acknowledgement = self.stage_for_approval(raw, verified)
        if not isinstance(acknowledgement, bytes) or not 1 <= len(acknowledgement) <= 16 * 1024:
            raise RuntimeError("La boîte de réception n'a pas confirmé un archivage durable.")
        return acknowledgement
