"""HTTPS receive adapter: pinned identity -> signed wire verification -> encrypted inbox -> signed ACK.

The handler acknowledges durable staging only. It never approves or imports memory.
"""
from __future__ import annotations

import hashlib
import json
import re

from orion_federation import FederatedDevice
from orion_sync_inbox import OrionSyncReceiver
from orion_sync_protocol import (
    MAX_WIRE_BYTES, build_signed_sync_ack,
)

MAX_ACK_BYTES = 16 * 1024


class OrionSyncHttpsReceiveHandler:
    def __init__(self, *, inbox, trust_store, local_device: FederatedDevice,
                 signer, verifier, replay_guard):
        if (inbox is None or trust_store is None or not isinstance(local_device, FederatedDevice)
            or not local_device.valid() or not callable(signer) or not callable(verifier)):
            raise ValueError("Configuration du gestionnaire HTTPS ORION invalide.")
        from orion_federation import ReplayGuard
        if not isinstance(replay_guard, ReplayGuard):
            raise TypeError("Garde anti-rejeu obligatoire.")
        self.trust_store = trust_store
        self.local_device = local_device
        self.signer = signer
        self.receiver = OrionSyncReceiver(
            inbox, trust_store=trust_store, verifier=verifier,
            replay_guard=replay_guard, local_device_id=local_device.device_id,
        )

    def __call__(self, raw: bytes) -> bytes:
        if not isinstance(raw, bytes) or not 1 <= len(raw) <= MAX_WIRE_BYTES:
            raise ValueError("Message ORION vide ou trop volumineux.")
        try:
            header = json.loads(raw.decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError) as exc:
            raise ValueError("En-tête ORION invalide.") from exc
        if not isinstance(header, dict):
            raise ValueError("En-tête ORION invalide.")
        sender_id, key_id = header.get("sender_device_id"), header.get("sender_key_id")
        if (not isinstance(sender_id, str) or not isinstance(key_id, str)
            or not re.fullmatch(r"[a-f0-9]{64}", key_id)):
            raise PermissionError("Identité publique absente.")
        # Resolve from local trust registry; never trust a key supplied by wire.
        peer = self.trust_store.get_trusted_device(sender_id, key_id)
        if not isinstance(peer, FederatedDevice) or not peer.valid():
            raise PermissionError("Appareil ou clé non approuvé.")
        verified = self.receiver.receive(raw, expected_sender=peer)
        try:
            batch = json.loads(verified.payload.decode("utf-8"))
            batch_id = batch["batch_id"]
        except (UnicodeDecodeError, json.JSONDecodeError, KeyError, TypeError) as exc:
            raise ValueError("Lot vérifié malformé.") from exc
        if not isinstance(batch_id, str) or not re.fullmatch(r"batch-[a-f0-9]{32}", batch_id):
            raise ValueError("Identifiant de lot invalide.")
        ack = build_signed_sync_ack(
            batch_id=batch_id,
            batch_digest=hashlib.sha256(verified.payload).hexdigest(),
            sender=self.local_device,
            recipient_device_id=verified.sender.device_id,
            session_id=verified.session_id,
            sequence=verified.sequence,
            signer=self.signer,
        )
        if not isinstance(ack, bytes) or not 1 <= len(ack) <= MAX_ACK_BYTES:
            raise RuntimeError("Accusé ORION invalide.")
        return ack
