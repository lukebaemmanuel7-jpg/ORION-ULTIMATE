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
class SyncConflict:
    record_id: str
    kind: str
    local_fingerprint: str
    remote_fingerprint: str
    differing_metadata: tuple[str, ...] = ()


@dataclass(frozen=True)
class SyncApplyResult:
    status: str
    imported_ids: tuple[str, ...]
    identical_ids: tuple[str, ...]
    conflict_ids: tuple[str, ...]
    failed_ids: tuple[str, ...]
    conflict_details: tuple[SyncConflict, ...] = ()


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
    seen_ids = set()
    for item in data["records"]:
        if not isinstance(item, dict):
            raise ValueError("Enregistrement de lot invalide.")
        record = decode_record(base64.b64decode(item["ormem_base64"], validate=True))
        # Re-check the signed batch's routing metadata against the decoded
        # portable record at the import boundary (defence in depth).
        if (record.domain not in ALLOWED_RECORD_DOMAINS
            or item.get("id") != record.id
            or item.get("domain") != record.domain
            or item.get("fingerprint") != record.fingerprint
            or record.id in seen_ids):
            raise ValueError("Identité ou domaine de l'enregistrement incohérent.")
        seen_ids.add(record.id)
        incoming.append(record)

    new_ids, identical_ids, conflicts, conflict_details = [], [], [], []
    repository = memory_service.repository
    for record in incoming:
        existing = repository.get(record.id)
        if existing is None:
            # A fingerprint collision under another ID is also an identity
            # conflict; importing it would create duplicate semantic memory.
            same_content = repository.find_by_fingerprint(record.domain, record.fingerprint)
            if same_content is not None and same_content.id != record.id:
                conflicts.append(record.id)
                conflict_details.append(SyncConflict(
                    record_id=record.id, kind="FINGERPRINT_IDENTITY_CONFLICT",
                    local_fingerprint=same_content.fingerprint,
                    remote_fingerprint=record.fingerprint,
                ))
            else:
                new_ids.append(record.id)
        elif existing.domain != record.domain:
            conflicts.append(record.id)
            conflict_details.append(SyncConflict(
                record_id=record.id, kind="DOMAIN_IDENTITY_CONFLICT",
                local_fingerprint=existing.fingerprint,
                remote_fingerprint=record.fingerprint,
            ))
        elif existing.fingerprint != record.fingerprint:
            conflicts.append(record.id)
            conflict_details.append(SyncConflict(
                record_id=record.id, kind="CONTENT_CONFLICT",
                local_fingerprint=existing.fingerprint,
                remote_fingerprint=record.fingerprint,
            ))
        elif existing == record:
            identical_ids.append(record.id)
        else:
            # upsert() replaces metadata even when the content fingerprint is
            # unchanged. Never silently replace provenance, timestamps, tags,
            # category, or importance during synchronization.
            differing = tuple(
                name for name in (
                    "category", "subject", "content", "source", "tags",
                    "created_at_ms", "updated_at_ms", "importance",
                ) if getattr(existing, name) != getattr(record, name)
            )
            conflicts.append(record.id)
            conflict_details.append(SyncConflict(
                record_id=record.id, kind="METADATA_CONFLICT",
                local_fingerprint=existing.fingerprint,
                remote_fingerprint=record.fingerprint,
                differing_metadata=differing,
            ))
    if conflicts:
        # Preserve the entire encrypted inbox item as PENDING. No local write
        # occurs until a future explicit conflict-resolution workflow decides.
        return SyncApplyResult(
            "CONFLICT_REVIEW_REQUIRED", (), tuple(identical_ids),
            tuple(conflicts), (), tuple(conflict_details),
        )

    imported, failed = [], []
    by_id = {record.id: record for record in incoming}
    # Each record write is atomic in the portable repository. The batch is
    # deliberately resumable rather than pretending to be a multi-file
    # transaction: after a crash, already-written records compare as identical
    # and only missing records are retried. The inbox stays PENDING until the
    # caller observes APPLIED and durably marks it.
    for record_id in new_ids:
        try:
            if memory_service.repository.upsert(by_id[record_id]):
                imported.append(record_id)
            else:
                failed.append(record_id)
        except Exception:
            # Preserve the pending batch for a safe retry; never mark APPLIED.
            failed.append(record_id)
    status = "APPLIED" if not failed else ("PARTIAL_FAILURE" if imported or identical_ids else "FAILED")
    return SyncApplyResult(status, tuple(imported), tuple(identical_ids), (), tuple(failed))
