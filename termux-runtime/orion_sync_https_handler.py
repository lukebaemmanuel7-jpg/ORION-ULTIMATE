"""HTTPS receive adapter: pinned identity -> signed wire verification -> encrypted inbox -> signed ACK.

The handler acknowledges durable staging only. It never approves or imports memory.
"""
from __future__ import annotations

import base64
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
            or not local_device.valid() or local_device.protocol_version != 1
            or not callable(signer) or not callable(verifier)):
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
        # receive() verifies the signature, trust, recipient and replay
        # state, then durably stages the envelope and returns its pending ID.
        # Read the same already-verified wire fields to bind the ACK.
        self.receiver.receive(raw, expected_sender=peer)
        try:
            wire = json.loads(raw.decode("utf-8"))
            payload = base64.b64decode(wire["payload_base64"], validate=True)
            batch = json.loads(payload.decode("utf-8"))
            batch_id = batch["batch_id"]
            session_id = wire["session_id"]
            sequence = wire["sequence"]
        except (UnicodeDecodeError, json.JSONDecodeError, KeyError, TypeError, ValueError) as exc:
            raise ValueError("Lot vérifié malformé.") from exc
        if (not isinstance(batch_id, str) or not re.fullmatch(r"batch-[a-f0-9]{32}", batch_id)
            or not isinstance(session_id, str) or type(sequence) is not int):
            raise ValueError("Identifiants de lot ou de session invalides.")
        ack = build_signed_sync_ack(
            batch_id=batch_id,
            batch_digest=hashlib.sha256(payload).hexdigest(),
            sender=self.local_device,
            recipient_device_id=peer.device_id,
            session_id=session_id,
            sequence=sequence,
            signer=self.signer,
        )
        if not isinstance(ack, bytes) or not 1 <= len(ack) <= MAX_ACK_BYTES:
            raise RuntimeError("Accusé ORION invalide.")
        return ack
