"""Authenticated HTTPS receive handler for ORION's approval-gated inbox."""
from __future__ import annotations

import hashlib
import json
from typing import Callable

from orion_federation import FederatedDevice, PeerTrustStore, ReplayGuard
from orion_sync_protocol import (
    MAX_WIRE_BYTES, build_signed_sync_ack, verify_signed_sync_message, verify_signed_sync_ack,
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

    def __call__(self, raw: bytes) -> bytes:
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
        # Durable AEAD staging must succeed before the sender receives an ACK.
        pending_id = self.inbox.stage(
            raw, sender_device_id=peer.device_id, sender_key_id=peer.signing_key_id,
        )
        if not isinstance(pending_id, str) or len(pending_id) != 64:
            raise RuntimeError("La boîte n'a pas confirmé le staging durable.")
        # Construct the signed ACK before consuming the replay sequence so a
        # transient signing failure does not make a durable staged batch unacknowledgeable.
        try:
            batch = json.loads(verified.payload.decode("utf-8"))
            batch_id = batch["batch_id"]
        except (UnicodeDecodeError, json.JSONDecodeError, KeyError, TypeError) as exc:
            raise ValueError("Lot vérifié illisible.") from exc
        ack = build_signed_sync_ack(
            batch_id=batch_id,
            batch_digest=hashlib.sha256(verified.payload).hexdigest(),
            sender=self.local_device,
            recipient_device_id=peer.device_id,
            session_id=verified.session_id,
            sequence=verified.sequence,
            signer=self.signer,
        )
        # Consume only after the inbox is durable and the response is ready.
        if not self.replay_guard.accept(peer.device_id, verified.session_id, verified.sequence):
            raise PermissionError("Message rejoué ou séquence déjà consommée.")
        return ack


class OrionSyncAckReceiveHandler:
    """Verify an authenticated ACK and delete only its matching durable outbox item."""
    def __init__(self, *, outbox, trust_store: PeerTrustStore,
                 local_device: FederatedDevice,
                 verifier: Callable[[FederatedDevice, bytes, bytes], bool],
                 replay_guard: ReplayGuard):
        if outbox is None or not isinstance(local_device, FederatedDevice) or not local_device.valid():
            raise ValueError("Boîte sortante et identité locale obligatoires.")
        self.outbox = outbox
        self.trust_store = trust_store
        self.local_device = local_device
        self.verifier = verifier
        self.replay_guard = replay_guard

    def __call__(self, raw: bytes) -> bool:
        if not isinstance(raw, bytes) or not 1 <= len(raw) <= MAX_WIRE_BYTES:
            raise ValueError("Accusé ORION invalide.")
        try:
            header = json.loads(raw.decode("utf-8"))
            sender_id, key_id = header.get("sender_device_id"), header.get("sender_key_id")
        except Exception as exc:
            raise ValueError("En-tête d'accusé invalide.") from exc
        resolver = getattr(self.trust_store, "get_trusted_device", None)
        peer = resolver(sender_id, key_id) if callable(resolver) else None
        if not isinstance(peer, FederatedDevice) or not peer.valid():
            raise PermissionError("Émetteur de l'accusé non approuvé.")
        ack = verify_signed_sync_ack(
            raw, expected_sender=peer,
            expected_recipient_device_id=self.local_device.device_id,
            trust_store=self.trust_store, verifier=self.verifier,
            replay_guard=self.replay_guard
        )
        pending = self.outbox.next_pending(peer.device_id)
        if pending is None:
            raise ValueError("Aucun lot en attente pour cet appareil.")
        batch_id, wire = pending
        try:
            envelope = json.loads(wire.decode("utf-8"))
            payload = __import__("base64").b64decode(envelope["payload_base64"], validate=True)
        except Exception as exc:
            raise ValueError("Lot sortant stocké invalide.") from exc
        if ack.session_id != envelope.get("session_id") or ack.sequence != envelope.get("sequence"):
            raise PermissionError("Session ou séquence de l'accusé non liée au lot sortant.")
        if ack.batch_id != batch_id or __import__("hashlib").sha256(payload).hexdigest() != ack.batch_digest:
            raise PermissionError("L'accusé ne correspond pas au lot sortant.")
        return bool(self.outbox.acknowledge(batch_id))


class OrionSyncPollAuthorizer:
    """Authenticates a peer's signed, one-use outbox poll request."""
    def __init__(self, *, trust_store: PeerTrustStore, verifier,
                 nonce_guard, local_device_id: str):
        self.trust_store = trust_store
        self.verifier = verifier
        self.nonce_guard = nonce_guard
        self.local_device_id = local_device_id

    def __call__(self, device_id: str, key_id: str, recipient_device_id: str, nonce: str, signature: bytes) -> bool:
        import re
        if not all(isinstance(x, str) and x for x in (device_id, key_id, recipient_device_id, nonce)):
            return False
        if not re.fullmatch(r"[A-Za-z0-9_-]{24,128}", nonce):
            return False
        if recipient_device_id != self.local_device_id or not isinstance(signature, bytes) or not 16 <= len(signature) <= 512:
            return False
        peer = self.trust_store.get_trusted_device(device_id, key_id)
        if not isinstance(peer, FederatedDevice) or not peer.valid():
            return False
        canonical = chr(10).join(("ORION-SYNC-POLL-v1", "GET", "/v1/sync/outbox", device_id, key_id, recipient_device_id, nonce)).encode("utf-8")
        if not self.verifier(peer, canonical, signature):
            return False
        return bool(self.nonce_guard.accept(device_id, nonce))


class OrionSyncInboxProcessor:
    """Decrypt staged batches and hand them to an idempotent DATA transaction adapter."""
    def __init__(self, *, inbox, identity, trust_store: PeerTrustStore,
                 local_device: FederatedDevice,
                 apply_batch: Callable[[str, str, bytes], bool]):
        if not callable(apply_batch):
            raise TypeError("Un adaptateur DATA transactionnel est obligatoire.")
        self.inbox = inbox
        self.identity = identity
        self.trust_store = trust_store
        self.local_device = local_device
        self.apply_batch = apply_batch

    def process_pending(self, limit: int = 50) -> tuple[int, int]:
        from orion_sync_crypto import TermuxSyncIdentity, decrypt_verified_sync_payload
        if not isinstance(self.identity, TermuxSyncIdentity):
            raise TypeError("Identité cryptographique Termux invalide.")
        applied = failed = 0
        for pending in self.inbox.list_pending(limit):
            try:
                peer = self.trust_store.get_trusted_device(
                    pending.sender_device_id, pending.sender_key_id
                )
                if not isinstance(peer, FederatedDevice) or not peer.valid():
                    raise PermissionError("Pair révoqué ou inconnu.")
                verified = verify_signed_sync_message(
                    pending.wire_message, expected_sender=peer,
                    expected_recipient_device_id=self.local_device.device_id,
                    trust_store=self.trust_store,
                    verifier=lambda device, message, signature:
                        TermuxSyncIdentity.verify(device.signing_public_key, message, signature),
                    replay_guard=ReplayGuard(), consume_replay=False
                )
                batch_id, clear_bytes = decrypt_verified_sync_payload(self.identity, peer, verified)
                clear = bytearray(clear_bytes)
                clear_bytes = b""
                try:
                    if not self.apply_batch(peer.device_id, batch_id, bytes(clear)):
                        failed += 1
                        continue
                finally:
                    clear[:] = b"\\x00" * len(clear)
                if self.inbox.remove(pending.pending_id):
                    applied += 1
                else:
                    failed += 1
            except Exception:
                failed += 1
        return applied, failed
