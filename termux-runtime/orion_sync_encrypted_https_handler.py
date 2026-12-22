"""Encrypted HTTPS receive path: AEAD -> pinned signature -> durable approval inbox -> encrypted ACK."""
from __future__ import annotations

import hashlib
import json
import re

from orion_federation import FederatedDevice
from orion_sync_protocol import (
    MAX_WIRE_BYTES,
    build_signed_sync_ack,
    verify_signed_sync_message,
)
from orion_sync_wire_aead import parse_sync_envelope_context
from orion_sync_replay import PeerScopedReplayGuard


MAX_ACK_BYTES = 16 * 1024


class _DeferredReplayGuard:
    def __init__(self):
        self.pending = None

    def accept(self, session_id: str, sequence: int) -> bool:
        if self.pending is not None:
            return False
        self.pending = (session_id, sequence)
        return True


class OrionEncryptedSyncHttpsReceiveHandler:
    """Accept only AEAD envelopes; never import or auto-approve received records."""

    def __init__(
        self, *, inbox, trust_store, local_device: FederatedDevice,
        signer, verifier, replay_guard, wire_cipher,
    ):
        if (inbox is None or trust_store is None
            or not isinstance(local_device, FederatedDevice) or not local_device.valid() or local_device.protocol_version != 2
            or not callable(signer) or not callable(verifier)
            or not callable(getattr(replay_guard, "accept", None))
            or not callable(getattr(replay_guard, "accept_authenticated", None))
            or not callable(getattr(inbox, "stage", None))
            or not callable(getattr(inbox, "get_or_create_ack", None))
            or not callable(getattr(wire_cipher, "decrypt", None))
            or not callable(getattr(wire_cipher, "encrypt", None))):
            raise ValueError("Configuration du récepteur chiffré ORION invalide.")
        self.inbox = inbox
        self.trust_store = trust_store
        self.local_device = local_device
        self.signer = signer
        self.verifier = verifier
        self.replay_guard = replay_guard
        self.wire_cipher = wire_cipher

    def __call__(self, envelope: bytes) -> bytes:
        if not isinstance(envelope, bytes) or not 1 <= len(envelope) <= MAX_WIRE_BYTES:
            raise ValueError("Enveloppe réseau ORION vide ou trop volumineuse.")
        context = parse_sync_envelope_context(envelope)
        if context.recipient_device_id != self.local_device.device_id:
            raise PermissionError("Enveloppe destinée à un autre appareil.")
        resolver = getattr(self.trust_store, "get_trusted_device_by_id", None)
        if not callable(resolver):
            raise PermissionError("Le registre ne sait pas résoudre un appareil approuvé sans ambiguïté.")
        peer = resolver(context.sender_device_id)
        if (not isinstance(peer, FederatedDevice) or not peer.valid()
            or peer.device_id != context.sender_device_id or peer.protocol_version != 2):
            raise PermissionError("Aucune identité v2 approuvée pour cet émetteur.")

        signed_wire = self.wire_cipher.decrypt(
            envelope,
            sender_device_id=peer.device_id,
            recipient_device_id=self.local_device.device_id,
            session_id=context.session_id,
            sequence=context.sequence,
        )
        deferred_replay = _DeferredReplayGuard()
        verified = verify_signed_sync_message(
            signed_wire,
            expected_sender=peer,
            expected_recipient_device_id=self.local_device.device_id,
            trust_store=self.trust_store,
            verifier=self.verifier,
            replay_guard=deferred_replay,
        )
        if verified.session_id != context.session_id or verified.sequence != context.sequence:
            raise PermissionError("Le transcript signé ne correspond pas à l'enveloppe AEAD.")

        try:
            batch = json.loads(verified.payload.decode("utf-8"))
            batch_id = batch["batch_id"]
        except (UnicodeDecodeError, json.JSONDecodeError, KeyError, TypeError) as exc:
            raise ValueError("Lot signé vérifié malformé.") from exc
        if not isinstance(batch_id, str) or not re.fullmatch(r"batch-[a-f0-9]{32}", batch_id):
            raise ValueError("Identifiant de lot invalide.")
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
        if deferred_replay.pending != (context.session_id, context.sequence):
            raise PermissionError("Séquence signée absente ou incohérente.")
        fingerprint = hashlib.sha256(signed_wire).hexdigest()
        if not PeerScopedReplayGuard(self.replay_guard, peer.device_id).accept_authenticated(
            context.session_id, context.sequence, fingerprint
        ):
            raise PermissionError("Message différent déjà reçu à cette séquence ou hors fenêtre.")

        batch_digest = hashlib.sha256(verified.payload).hexdigest()

        # Inbox encrypts the verified inner signed message at rest. The outer
        # AEAD envelope is not persisted as plaintext or treated as an import.
        self.inbox.stage(
            signed_wire,
            sender_device_id=peer.device_id,
            sender_key_id=peer.signing_key_id,
            batch_id=batch_id,
            batch_digest=batch_digest,
        )
        signed_ack = self.inbox.get_or_create_ack(
            sender_device_id=peer.device_id,
            sender_key_id=peer.signing_key_id,
            session_id=context.session_id,
            sequence=context.sequence,
            batch_id=batch_id,
            batch_digest=batch_digest,
            create_ack=lambda: build_signed_sync_ack(
                batch_id=batch_id,
                batch_digest=batch_digest,
                sender=self.local_device,
                recipient_device_id=peer.device_id,
                session_id=context.session_id,
                sequence=context.sequence,
                signer=self.signer,
            ),
        )
        encrypted_ack = self.wire_cipher.encrypt(
            signed_ack,
            sender_device_id=self.local_device.device_id,
            recipient_device_id=peer.device_id,
            session_id=context.session_id,
            sequence=context.sequence,
        )
        if not isinstance(encrypted_ack, bytes) or not 1 <= len(encrypted_ack) <= MAX_ACK_BYTES + 256:
            raise RuntimeError("Accusé chiffré ORION invalide.")
        return encrypted_ack
