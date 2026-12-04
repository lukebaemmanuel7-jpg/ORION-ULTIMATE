"""Authenticated HTTPS receive handler for ORION's approval-gated inbox."""
from __future__ import annotations

import hashlib
import json
import threading
from typing import Callable

from orion_federation import FederatedDevice, PeerTrustStore, ReplayGuard
from orion_sync_protocol import (
    MAX_WIRE_BYTES, build_signed_sync_ack, verify_signed_sync_message,
)


class OrionSyncHttpsReceiveHandler:
    """Verify, persist, then ACK an incoming batch without applying it.

    The inbox must be an already-unlocked SQLiteSyncInboxStore using AEAD.
    The local signer must use the device's protected signing-key provider.
    """

    def __init__(
        self, *, inbox, trust_store: PeerTrustStore,
        local_device: FederatedDevice,
        signer: Callable[[bytes], bytes],
        verifier: Callable[[FederatedDevice, bytes, bytes], bool],
        replay_guard: ReplayGuard,
    ):
        if inbox is None or not isinstance(local_device, FederatedDevice) or not local_device.valid():
            raise ValueError("Boîte de réception et identité locale valides obligatoires.")
        if not callable(signer) or not callable(verifier):
            raise TypeError("Fournisseurs de signature obligatoires.")
        if not isinstance(replay_guard, ReplayGuard):
            raise TypeError("Protection anti-rejeu obligatoire.")
        self.inbox = inbox
        self.trust_store = trust_store
        self.local_device = local_device
        self.signer = signer
        self.verifier = verifier
        self.replay_guard = replay_guard
        self._lock = threading.Lock()

    def __call__(self, raw: bytes) -> bytes:
        # Serialize verify/stage/sequence-commit so a failed durable write does
        # not consume the sender's sequence and concurrent duplicates are safe.
        with self._lock:
            return self._receive(raw)

    def _receive(self, raw: bytes) -> bytes:
        if not isinstance(raw, bytes) or not 1 <= len(raw) <= MAX_WIRE_BYTES:
            raise ValueError("Enveloppe ORION invalide.")
        try:
            header = json.loads(raw.decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError) as exc:
            raise ValueError("En-tête ORION malformé.") from exc
        if not isinstance(header, dict):
            raise ValueError("En-tête ORION invalide.")
        sender_id, key_id = header.get("sender_device_id"), header.get("sender_key_id")
        if not isinstance(sender_id, str) or not isinstance(key_id, str):
            raise PermissionError("Identité d'émetteur absente.")
        resolver = getattr(self.trust_store, "get_trusted_device", None)
        if not callable(resolver):
            raise RuntimeError("Le registre de confiance ne sait pas résoudre les clés épinglées.")
        peer = resolver(sender_id, key_id)
        if not isinstance(peer, FederatedDevice) or not peer.valid():
            raise PermissionError("Appareil ou clé non approuvés.")
        verified = verify_signed_sync_message(
            raw, expected_sender=peer,
            expected_recipient_device_id=self.local_device.device_id,
            trust_store=self.trust_store, verifier=self.verifier,
            replay_guard=self.replay_guard, consume_replay=False,
        )
        # Validate the authenticated application payload before any durable
        # write or replay-watermark update. A trusted peer can still send a
        # correctly signed but structurally invalid batch; it must not consume
        # a sequence number or leave poison data in the approval inbox.
        try:
            batch = json.loads(verified.payload.decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError) as exc:
            raise ValueError("Lot vérifié illisible.") from exc
        if not isinstance(batch, dict):
            raise ValueError("Lot vérifié invalide.")
        batch_id = batch.get("batch_id")
        items = batch.get("items")
        if (not isinstance(batch_id, str) or not batch_id.strip()
                or len(batch_id) > 128 or not isinstance(items, list)):
            raise ValueError("Structure du lot invalide.")

        # Durable AEAD staging must succeed before the sender sequence is
        # committed or an ACK is returned. A disk failure remains retryable.
        previously_staged = any(
            item.wire_message == raw for item in self.inbox.list_pending()
        )
        pending_id = self.inbox.stage(
            raw, sender_device_id=peer.device_id, sender_key_id=peer.signing_key_id,
        )
        if not isinstance(pending_id, str) or len(pending_id) != 64:
            raise RuntimeError("La boîte n'a pas confirmé le staging durable.")
        accepted = self.replay_guard.accept(peer.device_id, verified.session_id, verified.sequence)
        if not accepted and not previously_staged:
            self.inbox.remove(pending_id)
            raise PermissionError("Message répété ou séquence non monotone.")
        return build_signed_sync_ack(
            batch_id=batch_id,
            batch_digest=hashlib.sha256(verified.payload).hexdigest(),
            sender=self.local_device,
            recipient_device_id=peer.device_id,
            session_id=verified.session_id,
            sequence=verified.sequence,
            signer=self.signer,
        )
