"""Non-destructive migration from the legacy Termux JSON/SQLite memory stores.

All legacy inputs are opened read-only. No source file/database is rewritten or
removed. Personal-memory import is disabled unless explicitly selected by the
caller, and applying any migration requires a separate confirmation flag.
"""
from __future__ import annotations

import json
import sqlite3
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

from orion_memory import MemoryRecord, PortableMemoryRepository, make_record


class MigrationReport:
    def __init__(self):
        self.records: list[MemoryRecord] = []
        self.sources: dict[str, int] = {}
        self.errors: list[str] = []
        self.conflicts: list[str] = []
        self.applied = 0
        self.duplicates = 0
        self.blocked = False

    @property
    def planned(self) -> int:
        return len(self.records)

    def summary(self) -> dict[str, Any]:
        return {
            "planned": self.planned,
            "sources": dict(self.sources),
            "errors": list(self.errors),
            "conflicts": list(self.conflicts),
            "applied": self.applied,
            "duplicates": self.duplicates,
            "blocked": self.blocked,
        }


def _timestamp(value: Any, fallback: int) -> int:
    if not value:
        return fallback
    try:
        parsed = datetime.fromisoformat(str(value).replace("Z", "+00:00"))
        if parsed.tzinfo is None:
            parsed = parsed.replace(tzinfo=timezone.utc)
        return max(0, int(parsed.timestamp() * 1000))
    except (TypeError, ValueError, OverflowError) as exc:
        raise ValueError("Horodatage legacy invalide; import bloqué sans substitution silencieuse.") from exc


def _safe_legacy_path(root: Path, path: Path) -> Path:
    """Reject symlinked path components, not only a symlink at the leaf."""
    try:
        relative = path.relative_to(root)
    except ValueError as exc:
        raise ValueError("Source legacy hors de sa racine.") from exc
    current = root
    for part in relative.parts:
        current = current / part
        if current.is_symlink():
            raise ValueError(f"Composant source symbolique refusé: {part}")
        if current.exists() and not current.resolve(strict=True).is_relative_to(root):
            raise ValueError(f"Source legacy hors de sa racine: {part}")
    return path

def _read_json_list(path: Path) -> list[dict[str, Any]]:
    if not path.exists():
        return []
    if path.is_symlink() or not path.is_file():
        raise ValueError(f"Source JSON non sûre: {path.name}")
    if path.stat().st_size > 32 * 1024 * 1024:
        raise ValueError(f"Source JSON trop volumineuse: {path.name}")
    value = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(value, list):
        raise ValueError(f"Format JSON inattendu: {path.name}")
    if any(not isinstance(row, dict) for row in value):
        raise ValueError(f"Une ou plusieurs entrées JSON ne sont pas des objets: {path.name}")
    return value


def _bounded_text(value: Any, maximum: int, field: str, *, required: bool = False) -> str:
    text = str(value if value is not None else "").strip()
    if required and not text:
        raise ValueError(f"Champ obligatoire absent: {field}")
    if len(text.encode("utf-16-be", errors="strict")) // 2 > maximum:
        raise ValueError(f"Champ trop long, import bloqué sans troncature: {field}")
    return text


def _read_knowledge_database(path: Path) -> list[dict[str, Any]]:
    if not path.exists():
        return []
    if path.is_symlink() or not path.is_file():
        raise ValueError("Base de connaissances non sûre.")
    uri = path.resolve().as_uri() + "?mode=ro"
    connection = sqlite3.connect(uri, uri=True)
    try:
        integrity = connection.execute("PRAGMA integrity_check").fetchone()
        if not integrity or integrity[0] != "ok":
            raise ValueError("La base de connaissances source est corrompue.")
        columns = {row[1] for row in connection.execute("PRAGMA table_info(connaissances)")}
        required = {"id", "domaine", "sujet", "contenu", "source"}
        if not required.issubset(columns):
            raise ValueError("Schéma connaissances incompatible.")
        connection.row_factory = sqlite3.Row
        rows = connection.execute(
            "SELECT id, domaine, sujet, contenu, source FROM connaissances ORDER BY id"
        ).fetchall()
        return [dict(row) for row in rows]
    finally:
        connection.close()


def preview_legacy_migration(
    legacy_root: str | Path,
    *,
    include_personal: bool = False,
    include_conversations: bool = True,
    include_knowledge: bool = True,
    now_epoch_ms: int = 0,
) -> MigrationReport:
    root = Path(legacy_root)
    if root.exists() and root.is_symlink():
        raise ValueError("La racine legacy ne peut pas être un lien symbolique.")
    root = root.resolve(strict=True)
    if not root.is_dir():
        raise ValueError("La racine legacy doit être un répertoire.")
    data = root / "data"
    report = MigrationReport()
    now = max(0, now_epoch_ms)

    if include_personal:
        try:
            for row in _read_json_list(_safe_legacy_path(root, data / "memory.json")):
                content = _bounded_text(row.get("texte", ""), 10_000, "memory.json.texte", required=False)
                if not content:
                    continue
                created = _timestamp(row.get("date"), now)
                report.records.append(make_record(
                    "PERSONAL", "user_memory", "Souvenir personnel", content,
                    source="legacy://data/memory.json", tags=("legacy", "personal"),
                    importance=70, now_epoch_ms=created
                ))
                report.sources["memory.json"] = report.sources.get("memory.json", 0) + 1
        except Exception as error:
            report.errors.append(f"memory.json: {error}")

    if include_conversations:
        try:
            for row in _read_json_list(_safe_legacy_path(root, data / "history.json")):
                question = _bounded_text(row.get("utilisateur", ""), 300, "history.json.utilisateur")
                answer = _bounded_text(row.get("orion", ""), 9_600, "history.json.orion")
                if not question or not answer:
                    continue
                created = _timestamp(row.get("date"), now)
                report.records.append(make_record(
                    "CONVERSATION", "legacy_exchange", question or "Échange historique",
                    ("QUESTION: " + question + "\nRÉPONSE: " + answer),
                    source="legacy://data/history.json", tags=("legacy", "conversation"),
                    importance=45, now_epoch_ms=created
                ))
                report.sources["history.json"] = report.sources.get("history.json", 0) + 1
        except Exception as error:
            report.errors.append(f"history.json: {error}")

    if include_knowledge:
        try:
            knowledge_path = data / "knowledge" / "orion_knowledge.db"
            for row in _read_knowledge_database(_safe_legacy_path(root, knowledge_path)):
                subject = _bounded_text(row.get("sujet"), 300, "knowledge.sujet", required=True)
                content = _bounded_text(row.get("contenu"), 10_000, "knowledge.contenu", required=True)
                if not subject or not content:
                    continue
                report.records.append(make_record(
                    "KNOWLEDGE", "technical", subject, content,
                    source=_bounded_text(row.get("source") or "legacy://orion_knowledge.db", 1_000, "knowledge.source"),
                    tags=("legacy", _bounded_text(row.get("domaine") or "general", 48, "knowledge.domaine").lower() or "general"),
                    importance=65, now_epoch_ms=now
                ))
                report.sources["orion_knowledge.db"] = report.sources.get("orion_knowledge.db", 0) + 1
        except Exception as error:
            report.errors.append(f"orion_knowledge.db: {error}")

    seen: dict[str, MemoryRecord] = {}
    for record in report.records:
        previous = seen.get(record.id)
        if previous is not None and previous != record:
            report.conflicts.append(record.id)
        seen[record.id] = record
    if report.conflicts:
        report.errors.append("Identifiants déterministes en conflit dans le lot; application bloquée.")
    return report


def apply_legacy_migration(
    report: MigrationReport,
    repository: PortableMemoryRepository,
    *,
    confirm_import: bool = False,
) -> MigrationReport:
    if not confirm_import:
        report.blocked = True
        return report
    if report.errors or report.conflicts:
        report.blocked = True
        return report

    existing_count = repository.count()
    if existing_count > 10_000:
        report.errors.append(
            "Prévalidation bloquée : plus de 10 000 enregistrements existants; inventaire complet requis."
        )
        report.blocked = True
        return report
    existing = {record.id: record for record in repository.search(limit=10_000)}
    if len(existing) != existing_count:
        report.errors.append("Prévalidation bloquée : inventaire mémoire incomplet.")
        report.blocked = True
        return report
    # Complete conflict preflight before the first write: a known conflict must
    # never leave a partially imported batch.
    for record in report.records:
        current = existing.get(record.id)
        if current is not None and current != record:
            report.conflicts.append(record.id)
    if report.conflicts:
        report.conflicts = sorted(set(report.conflicts))
        report.blocked = True
        return report

    pending: dict[str, MemoryRecord] = {}
    for record in report.records:
        current = existing.get(record.id) or pending.get(record.id)
        if current == record:
            report.duplicates += 1
        elif current is not None:
            report.conflicts.append(record.id)
        else:
            pending[record.id] = record

    if report.conflicts:
        report.blocked = True
        return report

    # Each record is atomically committed by the repository. A storage failure
    # can still interrupt the batch; already committed records remain safe and
    # the next run is idempotent rather than deleting or rolling back sources.
    for record in pending.values():
        if not repository.upsert(record):
            report.errors.append(f"Échec d'import pour {record.id}; les sources legacy restent intactes.")
            report.blocked = True
            break
        report.applied += 1
    return report
