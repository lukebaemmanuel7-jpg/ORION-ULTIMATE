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
from orion_sync_replay import PeerScopedReplayGuard

MAX_ACK_BYTES = 16 * 1024


class OrionSyncHttpsReceiveHandler:
    def __init__(self, *, inbox, trust_store, local_device: FederatedDevice,
                 signer, verifier, replay_guard):
        if (inbox is None or trust_store is None or not isinstance(local_device, FederatedDevice)
            or not local_device.valid() or local_device.protocol_version != 1
            or not callable(signer) or not callable(verifier)):
            raise ValueError("Configuration du gestionnaire HTTPS ORION invalide.")
        if not callable(getattr(replay_guard, "accept", None)):
            raise TypeError("Garde anti-rejeu obligatoire.")
        self.trust_store = trust_store
        self.local_device = local_device
        self.signer = signer
        self.inbox = inbox
        self.verifier = verifier
        self.replay_guard = replay_guard

    def __call__(self, raw: bytes) -> bytes:
        if not isinstance(raw, bytes) or not 1 <= len(raw) <= MAX_WIRE_BYTES:
            raise ValueError("Message ORION vide ou trop volumineux.")
        try:
            wire = json.loads(raw.decode("utf-8"))
            if not isinstance(wire, dict):
                raise ValueError("En-tête ORION invalide.")
            sender_id, key_id = wire.get("sender_device_id"), wire.get("sender_key_id")
            payload = base64.b64decode(wire["payload_base64"], validate=True)
            batch = json.loads(payload.decode("utf-8"))
            batch_id = batch["batch_id"]
            session_id = wire["session_id"]
            sequence = wire["sequence"]
        except (UnicodeDecodeError, json.JSONDecodeError, KeyError, TypeError, ValueError) as exc:
            raise ValueError("En-tête ou lot ORION invalide.") from exc
        if (not isinstance(sender_id, str) or not isinstance(key_id, str)
            or not re.fullmatch(r"[a-f0-9]{64}", key_id)
            or not isinstance(batch, dict)
            or not isinstance(batch_id, str) or not re.fullmatch(r"batch-[a-f0-9]{32}", batch_id)
            or not isinstance(session_id, str) or not re.fullmatch(r"[A-Za-z0-9-]{16,64}", session_id)
            or type(sequence) is not int or not 0 <= sequence <= 2**63 - 1):
            raise PermissionError("Identité, lot ou session invalide.")

        # Resolve from the local registry; never trust a public key supplied by wire.
        peer = self.trust_store.get_trusted_device(sender_id, key_id)
        if not isinstance(peer, FederatedDevice) or not peer.valid():
            raise PermissionError("Appareil ou clé non approuvé.")
        records = batch.get("records")
        authorize = getattr(self.trust_store, "is_authorized", None)
        if not isinstance(records, list) or not records or not callable(authorize):
            raise PermissionError("Le registre ne fournit pas de consentement par domaine.")
        for item in records:
            domain = item.get("domain") if isinstance(item, dict) else None
            if not isinstance(domain, str) or not authorize(
                peer.device_id, peer.signing_key_id, "sync:write", domain
            ):
                raise PermissionError("Le pair n'est pas autorisé pour un domaine du lot.")

        # The signed verifier commits the replay sequence only after the
        # preflight scope check above. Staging remains approval-only.
        receiver = OrionSyncReceiver(
            self.inbox, trust_store=self.trust_store, verifier=self.verifier,
            replay_guard=PeerScopedReplayGuard(self.replay_guard, peer.device_id),
            local_device_id=self.local_device.device_id,
        )
        receiver.receive(raw, expected_sender=peer)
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
