"""Bounded one-shot ORION HTTPS delivery coordinator.

The caller supplies explicit endpoint, TLS context, signing identity and durable
ACK replay guard. No background scheduling or implicit network activity occurs.
"""
from __future__ import annotations

from dataclasses import dataclass
import re
import time


@dataclass(frozen=True)
class SyncDeliveryResult:
    entry_id: str
    status: str
    attempts_recorded: bool
    acknowledgement_verified: bool
    detail_code: str | None = None


class OrionSyncDeliveryCoordinator:
    """Transmit one queued batch and acknowledge only its exact signed response."""

    def __init__(self, runtime):
        required = (
            "mark_sync_batch_in_flight", "mark_sync_batch_failed",
            "build_sync_wire_message", "send_sync_wire_https", "accept_sync_ack",
        )
        if runtime is None or any(not callable(getattr(runtime, name, None)) for name in required):
            raise TypeError("Façade ORION de synchronisation incomplète.")
        self.runtime = runtime

    def deliver_one(
        self, entry_id: str, *, endpoint: str, ssl_context,
        sender_device, expected_peer, local_device_id: str,
        session_id: str, sequence: int, signer, verifier, ack_replay_guard,
        now: int | None = None, timeout: float = 10.0, wire_cipher=None,
    ) -> SyncDeliveryResult:
        timestamp = int(time.time()) if now is None else now
        if (not isinstance(entry_id, str) or not re.fullmatch(r"batch-[a-f0-9]{32}", entry_id)
            or not isinstance(endpoint, str) or not endpoint.startswith("https://")
            or not isinstance(local_device_id, str) or not isinstance(session_id, str)
            or type(sequence) is not int or sequence < 0
            or not callable(signer) or not callable(verifier)
            or ssl_context is None or ack_replay_guard is None
            or type(timestamp) is not int or timestamp <= 0
            or not 1 <= timeout <= 30):
            raise ValueError("Paramètres de livraison ORION invalides.")

        if (getattr(sender_device, "protocol_version", 1) == 2
            and (wire_cipher is None or getattr(expected_peer, "protocol_version", 1) != 2)):
            raise ValueError("Les identités v2 exigent le chiffrement AEAD du transport.")
        if wire_cipher is not None and (
            not callable(getattr(wire_cipher, "encrypt", None))
            or not callable(getattr(wire_cipher, "decrypt", None))
        ):
            raise TypeError("Un chiffreur AEAD bidirectionnel est obligatoire.")
        if wire_cipher is not None:
            from orion_sync_replay import SQLiteReplayGuard
            if not isinstance(ack_replay_guard, SQLiteReplayGuard):
                raise TypeError("La réception des accusés v2 exige un garde anti-rejeu SQLite durable.")

        if not self.runtime.mark_sync_batch_in_flight(entry_id, now=timestamp):
            return SyncDeliveryResult(entry_id, "NOT_READY", False, False, "STATE_OR_RETRY_WINDOW")

        try:
            wire = self.runtime.build_sync_wire_message(
                entry_id, sender_device=sender_device,
                recipient_device_id=expected_peer.device_id,
                session_id=session_id, sequence=sequence, signer=signer,
            )
            if wire_cipher is not None:
                wire = wire_cipher.encrypt(
                    wire, sender_device_id=sender_device.device_id,
                    recipient_device_id=expected_peer.device_id,
                    session_id=session_id, sequence=sequence,
                )
            ack = self.runtime.send_sync_wire_https(
                endpoint, wire, ssl_context=ssl_context, timeout=timeout,
            )
            if wire_cipher is not None:
                from orion_sync_wire_aead import parse_sync_envelope_context
                context = parse_sync_envelope_context(ack)
                if (context.sender_device_id != expected_peer.device_id
                    or context.recipient_device_id != local_device_id
                    or context.session_id != session_id or context.sequence != sequence):
                    raise PermissionError("Contexte de l'accusé AEAD inattendu.")
                ack = wire_cipher.decrypt(
                    ack, sender_device_id=expected_peer.device_id,
                    recipient_device_id=local_device_id,
                    session_id=session_id, sequence=sequence,
                )
            replay_guard = ack_replay_guard
            if wire_cipher is not None:
                from orion_sync_replay import PeerScopedReplayGuard
                replay_guard = PeerScopedReplayGuard(ack_replay_guard, expected_peer.device_id)
            accepted = self.runtime.accept_sync_ack(
                entry_id, ack, expected_peer=expected_peer,
                local_device_id=local_device_id, verifier=verifier,
                replay_guard=replay_guard, now=timestamp + 1,
                expected_session_id=session_id, expected_sequence=sequence,
            )
            if not accepted:
                self.runtime.mark_sync_batch_failed(
                    entry_id, error_code="ACK_MISMATCH", now=timestamp + 1,
                )
                return SyncDeliveryResult(entry_id, "FAILED", True, False, "ACK_MISMATCH")
            return SyncDeliveryResult(entry_id, "ACKNOWLEDGED", True, True)
        except Exception as exc:
            # Do not expose network response bodies, URLs or exception strings.
            try:
                self.runtime.mark_sync_batch_failed(
                    entry_id, error_code="DELIVERY_ERROR", now=timestamp + 1,
                )
            except Exception:
                pass
            return SyncDeliveryResult(entry_id, "FAILED", True, False, "DELIVERY_ERROR")
