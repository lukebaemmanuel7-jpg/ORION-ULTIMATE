"""Explicitly approved, conflict-safe application of verified sync payloads.

This adapter imports only new or byte-identical portable memory records. It
never overwrites a differing local record and never applies tombstones.
"""
from __future__ import annotations

import base64
from dataclasses import dataclass
import json

from orion_memory import decode_record
from orion_sync_batch import ALLOWED_RECORD_DOMAINS, MAX_BATCH_BYTES
from orion_sync_protocol import VerifiedSyncMessage, validate_batch_payload


@dataclass(frozen=True)
class SyncApplyResult:
    status: str
    imported_ids: tuple[str, ...]
    identical_ids: tuple[str, ...]
    conflict_ids: tuple[str, ...]
    failed_ids: tuple[str, ...]


def apply_verified_sync_message(
    memory_service,
    message: VerifiedSyncMessage,
    *,
    explicitly_approved: bool,
) -> SyncApplyResult:
    """Import a previously signature-verified message only after explicit approval."""
    if not isinstance(message, VerifiedSyncMessage):
        raise ValueError("Un message vérifié par le protocole ORION est obligatoire.")
    if explicitly_approved is not True:
        return SyncApplyResult("APPROVAL_REQUIRED", (), (), (), ())
    payload = message.payload
    if (not isinstance(payload, bytes) or len(payload) > MAX_BATCH_BYTES
        or not validate_batch_payload(payload, message.recipient_device_id)):
        raise ValueError("Payload vérifié devenu invalide.")
    data = json.loads(payload.decode("utf-8"))
    incoming = []
    for item in data["records"]:
        record = decode_record(base64.b64decode(item["ormem_base64"], validate=True))
        if record.domain not in ALLOWED_RECORD_DOMAINS:
            raise ValueError("Domaine non importable.")
        incoming.append(record)

    new_ids, identical_ids, conflicts = [], [], []
    for record in incoming:
        existing = memory_service.repository.get(record.id)
        if existing is None:
            new_ids.append(record.id)
        elif existing.domain == record.domain and existing.fingerprint == record.fingerprint:
            identical_ids.append(record.id)
        else:
            conflicts.append(record.id)
    if conflicts:
        # Reject the whole batch before writing anything; no last-writer-wins.
        return SyncApplyResult("CONFLICT_REVIEW_REQUIRED", (), tuple(identical_ids),
                               tuple(conflicts), ())

    imported, failed = [], []
    by_id = {record.id: record for record in incoming}
    for record_id in new_ids:
        if memory_service.repository.upsert(by_id[record_id]):
            imported.append(record_id)
        else:
            failed.append(record_id)
    status = "APPLIED" if not failed else ("PARTIAL_FAILURE" if imported else "FAILED")
    return SyncApplyResult(status, tuple(imported), tuple(identical_ids), (), tuple(failed))
