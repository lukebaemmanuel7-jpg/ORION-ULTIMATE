"""Consent-gated creation and reconstruction of bounded ORION sync batches.

Only KNOWLEDGE, DOCUMENT and TASK records are eligible in this first Termux
adapter. PERSONAL, CONVERSATION and SYSTEM data are deliberately excluded.
This module prepares encrypted-outbox metadata and a deterministic payload;
it does not open sockets or transmit data.
"""
from __future__ import annotations

import base64
from dataclasses import dataclass
import hashlib
import json
import re
import time
import uuid
from typing import Iterable

from orion_federation import sync_permitted
from orion_memory import encode_record
from orion_sync_journal import SyncJournalEntry, SyncState

ALLOWED_RECORD_DOMAINS = frozenset({"KNOWLEDGE", "DOCUMENT", "TASK"})
DOMAIN_LIMIT = 64
MAX_BATCH_BYTES = 4 * 1024 * 1024


@dataclass(frozen=True)
class PreparedSyncBatch:
    entry: SyncJournalEntry
    payload: bytes


def _canonical_payload(batch_id: str, peer_device_id: str, batch_index: int,
                       records: list[dict]) -> bytes:
    envelope = {
        "format": "ORION-SYNC-BATCH",
        "version": 1,
        "batch_id": batch_id,
        "peer_device_id": peer_device_id,
        "batch_index": batch_index,
        "records": records,
    }
    raw = json.dumps(envelope, ensure_ascii=False, sort_keys=True,
                     separators=(",", ":")).encode("utf-8")
    if not 1 <= len(raw) <= MAX_BATCH_BYTES:
        raise ValueError("Lot de synchronisation vide ou supérieur à 4 Mio.")
    return raw


def _records_payload(memory_service, item_ids: Iterable[str], allowed_domains: set[str]) -> list[dict]:
    if not isinstance(item_ids, (tuple, list)) or not 1 <= len(item_ids) <= DOMAIN_LIMIT:
        raise ValueError("Nombre d'éléments du lot invalide.")
    records = []
    seen = set()
    for record_id in item_ids:
        if not isinstance(record_id, str) or not re.fullmatch(r"[a-f0-9]{32}", record_id) or record_id in seen:
            raise ValueError("Identifiant de mémoire invalide ou dupliqué.")
        seen.add(record_id)
        record = memory_service.repository.get(record_id)
        if record is None or record.domain not in allowed_domains:
            raise ValueError("Un élément a disparu ou n'est pas autorisé pour la synchronisation.")
        encoded = encode_record(record)
        records.append({
            "id": record.id,
            "domain": record.domain,
            "fingerprint": record.fingerprint,
            "ormem_base64": base64.b64encode(encoded).decode("ascii"),
        })
    records.sort(key=lambda item: item["id"])
    return records


def prepare_sync_batch(
    memory_service,
    journal,
    trust_store,
    *,
    peer_device_id: str,
    peer_key_id: str,
    local_device_id: str,
    requested_domains: set[str],
    approved_domains: set[str],
    consent_approved_at: int,
    consent_expires_at: int,
    now: int | None = None,
    batch_index: int = 0,
) -> PreparedSyncBatch:
    """Create one bounded pending batch only after exact-key and consent checks."""
    timestamp = int(time.time()) if now is None else now
    if type(timestamp) is not int or timestamp <= 0:
        raise ValueError("Horodatage invalide.")
    if (not isinstance(requested_domains, set) or not requested_domains
        or not requested_domains.issubset(ALLOWED_RECORD_DOMAINS)
        or not isinstance(approved_domains, set)
        or not requested_domains.issubset(approved_domains)
        or type(batch_index) is not int or not 0 <= batch_index <= 1_000_000):
        raise PermissionError("Domaines ou index de lot non autorisés.")
    if not sync_permitted(
        peer_device_id, peer_key_id, local_device_id,
        requested_domains, approved_domains, trust_store,
        consent_approved_at=consent_approved_at,
        consent_expires_at=consent_expires_at, now=timestamp,
    ):
        raise PermissionError("Pair non approuvé ou consentement absent/expiré.")
    source_records = memory_service.repository.search(
        domains=tuple(sorted(requested_domains)), limit=10_000
    )
    queued = journal.load_all()
    # An acknowledged item must not be selected again for the same peer:
    # otherwise the oldest DOMAIN_LIMIT records permanently starve later records.
    acknowledged_ids = {
        item_id for existing in queued
        if existing.peer_device_id == peer_device_id
        and existing.state == SyncState.ACKNOWLEDGED
        for item_id in existing.item_ids
    }
    selected = sorted(
        (record for record in source_records if record.id not in acknowledged_ids),
        key=lambda record: (record.updated_at_ms, record.id),
    )[:DOMAIN_LIMIT]
    if not selected:
        raise ValueError("Aucun nouvel enregistrement admissible à synchroniser.")
    item_ids = tuple(sorted(record.id for record in selected))
    selected_ids = set(item_ids)
    for existing in queued:
        if (existing.peer_device_id == peer_device_id
            and existing.state in {SyncState.PENDING, SyncState.IN_FLIGHT, SyncState.FAILED}
            and selected_ids.intersection(existing.item_ids)):
            raise ValueError("Un ou plusieurs éléments sont déjà présents dans un lot non acquitté.")
    batch_id = "batch-" + uuid.uuid4().hex
    records_payload = _records_payload(memory_service, item_ids, requested_domains)
    payload = _canonical_payload(batch_id, peer_device_id, batch_index, records_payload)
    digest = hashlib.sha256(payload).hexdigest()
    entry = SyncJournalEntry(
        entry_id=batch_id,
        peer_device_id=peer_device_id,
        batch_index=batch_index,
        batch_digest=digest,
        item_ids=item_ids,
        state=SyncState.PENDING,
        attempts=0,
        created_at=timestamp,
        updated_at=timestamp,
        next_attempt_at=timestamp,
    )
    if not journal.put(entry):
        raise RuntimeError("Le journal durable a refusé le lot.")
    return PreparedSyncBatch(entry=entry, payload=payload)


def reconstruct_pending_payload(memory_service, journal, entry_id: str) -> bytes:
    """Rebuild a queued payload and verify its digest before any future transport."""
    entries = [entry for entry in journal.load_all() if entry.entry_id == entry_id]
    if len(entries) != 1:
        raise KeyError("Lot absent ou ambigu.")
    entry = entries[0]
    if entry.state not in {SyncState.PENDING, SyncState.FAILED, SyncState.IN_FLIGHT}:
        raise ValueError("État de lot non exportable.")
    allowed = set(ALLOWED_RECORD_DOMAINS)
    records = _records_payload(memory_service, entry.item_ids, allowed)
    payload = _canonical_payload(
        entry.entry_id, entry.peer_device_id, entry.batch_index, records
    )
    if not hashlib.sha256(payload).hexdigest() == entry.batch_digest:
        raise ValueError("Le contenu source a changé depuis la mise en file; export refusé.")
    return payload
