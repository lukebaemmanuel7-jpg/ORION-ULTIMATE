"""Encrypted durable sync outbox for the Termux host.

Encryption is deliberately injected: callers must supply a real AEAD adapter
backed by their protected key store. This module never invents a software key
or silently stores plaintext when encryption is unavailable.
"""
from __future__ import annotations

from dataclasses import dataclass, replace
from enum import Enum
import json
import os
from pathlib import Path
import re
import sqlite3
from threading import RLock
from typing import Callable


class SyncState(str, Enum):
    PENDING = "PENDING"
    IN_FLIGHT = "IN_FLIGHT"
    ACKNOWLEDGED = "ACKNOWLEDGED"
    FAILED = "FAILED"


@dataclass(frozen=True)
class SyncJournalEntry:
    entry_id: str
    peer_device_id: str
    batch_index: int
    batch_digest: str
    item_ids: tuple[str, ...]
    state: SyncState
    attempts: int
    created_at: int
    updated_at: int
    next_attempt_at: int
    last_error_code: str | None = None


class SQLiteSyncJournalStore:
    """SQLite outbox whose row bodies are encrypted by a required host AEAD.

    encrypt(plaintext, associated_data) -> (key_version: int, ciphertext: bytes)
    decrypt(ciphertext, associated_data, key_version) -> plaintext: bytes

    The database exposes only entry IDs and key versions. SQLite durability is
    configured explicitly; key custody and AEAD correctness remain the injected
    provider's responsibility.
    """

    MAX_CAPACITY = 16_384
    MAX_ITEMS = 256
    MAX_ENTRY_BYTES = 64 * 1024
    _ID = re.compile(r"[A-Za-z0-9_.:-]{8,120}")
    _DEVICE = re.compile(r"[A-Za-z0-9._-]{8,80}")
    _HASH = re.compile(r"[a-f0-9]{64}")
    _ITEM = re.compile(r"[A-Za-z0-9_.:-]{1,128}")
    _ERROR = re.compile(r"[A-Z][A-Z0-9_]{1,63}")

    def __init__(self, database_path, *,
                 encrypt: Callable[[bytes, bytes], tuple[int, bytes]],
                 decrypt: Callable[[bytes, bytes, int], bytes],
                 capacity: int = 2048):
        if not callable(encrypt) or not callable(decrypt):
            raise ValueError("Un fournisseur AEAD explicite est obligatoire.")
        if type(capacity) is not int or not 1 <= capacity <= self.MAX_CAPACITY:
            raise ValueError("Capacité du journal invalide.")
        self.path = Path(database_path).expanduser().absolute()
        # Inspect the caller-selected path before mkdir/open; creating through a
        # symlinked ancestor would otherwise silently redirect the database.
        cursor = self.path
        while cursor != cursor.parent:
            if cursor.is_symlink():
                raise ValueError("Chemin du journal contenant un lien symbolique.")
            cursor = cursor.parent
        if self.path.exists() and not self.path.is_file():
            raise ValueError("Fichier de journal non sûr.")
        self.path.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
        cursor = self.path
        while cursor != cursor.parent:
            if cursor.is_symlink():
                raise ValueError("Chemin du journal contenant un lien symbolique.")
            cursor = cursor.parent
        if self.path.exists() and not self.path.is_file():
            raise ValueError("Fichier de journal non sûr.")
        self._encrypt = encrypt
        self._decrypt = decrypt
        self.capacity = capacity
        self._lock = RLock()
        self._db = sqlite3.connect(str(self.path), timeout=10, isolation_level=None,
                                   check_same_thread=False)
        try:
            os.chmod(self.path, 0o600)
            self._db.execute("PRAGMA journal_mode=WAL")
            self._db.execute("PRAGMA synchronous=FULL")
            self._db.execute("PRAGMA secure_delete=ON")
            self._db.execute(
                "CREATE TABLE IF NOT EXISTS sync_journal ("
                "entry_id TEXT PRIMARY KEY NOT NULL, key_version INTEGER NOT NULL, "
                "payload_cipher BLOB NOT NULL)"
            )
            count = self._db.execute("SELECT COUNT(*) FROM sync_journal").fetchone()[0]
            if count > capacity:
                raise ValueError("Journal existant supérieur à la capacité configurée.")
        except Exception:
            self._db.close()
            raise

    @classmethod
    def _valid(cls, e: SyncJournalEntry) -> bool:
        return bool(
            isinstance(e, SyncJournalEntry)
            and isinstance(e.entry_id, str) and cls._ID.fullmatch(e.entry_id)
            and isinstance(e.peer_device_id, str) and cls._DEVICE.fullmatch(e.peer_device_id)
            and type(e.batch_index) is int and 0 <= e.batch_index <= 1_000_000
            and isinstance(e.batch_digest, str) and cls._HASH.fullmatch(e.batch_digest)
            and isinstance(e.item_ids, tuple) and 1 <= len(e.item_ids) <= cls.MAX_ITEMS
            and all(isinstance(x, str) and cls._ITEM.fullmatch(x) for x in e.item_ids)
            and len(set(e.item_ids)) == len(e.item_ids)
            and isinstance(e.state, SyncState)
            and type(e.attempts) is int and 0 <= e.attempts <= 32
            and type(e.created_at) is int and e.created_at > 0
            and type(e.updated_at) is int and e.updated_at >= e.created_at
            and type(e.next_attempt_at) is int and e.next_attempt_at >= e.created_at
            and (e.last_error_code is None or
                 (isinstance(e.last_error_code, str) and cls._ERROR.fullmatch(e.last_error_code)))
        )

    @staticmethod
    def _aad(entry_id: str) -> bytes:
        return ("ORION-SYNC-JOURNAL-V1\n" + entry_id).encode("ascii")

    @classmethod
    def _encode(cls, entry: SyncJournalEntry) -> bytes:
        payload = {
            "peer_device_id": entry.peer_device_id,
            "batch_index": entry.batch_index,
            "batch_digest": entry.batch_digest,
            "item_ids": list(entry.item_ids),
            "state": entry.state.value,
            "attempts": entry.attempts,
            "created_at": entry.created_at,
            "updated_at": entry.updated_at,
            "next_attempt_at": entry.next_attempt_at,
            "last_error_code": entry.last_error_code,
        }
        raw = json.dumps(payload, sort_keys=True, separators=(",", ":")).encode("utf-8")
        if len(raw) > cls.MAX_ENTRY_BYTES:
            raise ValueError("Entrée de journal trop volumineuse.")
        return raw

    @classmethod
    def _decode(cls, entry_id: str, raw: bytes) -> SyncJournalEntry:
        if not isinstance(raw, bytes) or not 1 <= len(raw) <= cls.MAX_ENTRY_BYTES:
            raise ValueError("Charge du journal invalide.")
        data = json.loads(raw.decode("utf-8"))
        expected = {
            "peer_device_id", "batch_index", "batch_digest", "item_ids", "state",
            "attempts", "created_at", "updated_at", "next_attempt_at", "last_error_code",
        }
        if not isinstance(data, dict) or set(data) != expected or not isinstance(data["item_ids"], list):
            raise ValueError("Schéma de journal invalide.")
        entry = SyncJournalEntry(
            entry_id, data["peer_device_id"], data["batch_index"], data["batch_digest"],
            tuple(data["item_ids"]), SyncState(data["state"]), data["attempts"],
            data["created_at"], data["updated_at"], data["next_attempt_at"],
            data["last_error_code"],
        )
        if not cls._valid(entry):
            raise ValueError("Entrée de journal invalide.")
        return entry

    def load_all(self) -> list[SyncJournalEntry]:
        with self._lock:
            rows = self._db.execute(
                "SELECT entry_id,key_version,payload_cipher FROM sync_journal ORDER BY entry_id"
            ).fetchall()
            result = []
            for entry_id, key_version, ciphertext in rows:
                if (not isinstance(entry_id, str) or not self._ID.fullmatch(entry_id)
                    or type(key_version) is not int or key_version <= 0
                    or not isinstance(ciphertext, bytes) or not ciphertext):
                    raise ValueError("Ligne de journal corrompue.")
                clear = self._decrypt(ciphertext, self._aad(entry_id), key_version)
                entry = self._decode(entry_id, clear)
                result.append(entry)
            if len(result) > self.capacity or len({e.entry_id for e in result}) != len(result):
                raise ValueError("Journal incohérent ou hors capacité.")
            return result

    def put(self, entry: SyncJournalEntry) -> bool:
        if not self._valid(entry):
            return False
        try:
            clear = self._encode(entry)
            key_version, ciphertext = self._encrypt(clear, self._aad(entry.entry_id))
            if type(key_version) is not int or key_version <= 0 or not isinstance(ciphertext, bytes) or not ciphertext:
                return False
            with self._lock:
                self._db.execute("BEGIN IMMEDIATE")
                try:
                    count = self._db.execute(
                        "SELECT COUNT(*) FROM sync_journal WHERE entry_id != ?",
                        (entry.entry_id,)
                    ).fetchone()[0]
                    if count >= self.capacity:
                        self._db.execute("ROLLBACK")
                        return False
                    self._db.execute(
                        "INSERT OR REPLACE INTO sync_journal(entry_id,key_version,payload_cipher) VALUES(?,?,?)",
                        (entry.entry_id, key_version, ciphertext)
                    )
                    self._db.execute("COMMIT")
                    return True
                except Exception:
                    self._db.execute("ROLLBACK")
                    raise
        except Exception:
            return False

    def remove(self, entry_id: str) -> bool:
        if not isinstance(entry_id, str) or not self._ID.fullmatch(entry_id):
            return False
        with self._lock:
            self._db.execute("BEGIN IMMEDIATE")
            try:
                cursor = self._db.execute("DELETE FROM sync_journal WHERE entry_id = ?", (entry_id,))
                self._db.execute("COMMIT")
                return cursor.rowcount == 1
            except Exception:
                self._db.execute("ROLLBACK")
                return False


    def transition(self, entry_id: str, *, expected_states: tuple[SyncState, ...],
                   new_state: SyncState, now: int, error_code: str | None = None) -> bool:
        """Atomically advance one outbox row under SQLite's cross-process write lock."""
        allowed = {
            SyncState.IN_FLIGHT: {SyncState.PENDING, SyncState.FAILED},
            SyncState.FAILED: {SyncState.IN_FLIGHT},
            SyncState.ACKNOWLEDGED: {SyncState.IN_FLIGHT},
        }
        if (not isinstance(entry_id, str) or not self._ID.fullmatch(entry_id)
            or not isinstance(expected_states, tuple) or not expected_states
            or any(not isinstance(state, SyncState) for state in expected_states)
            or not isinstance(new_state, SyncState)
            or new_state not in allowed or any(state not in allowed[new_state] for state in expected_states)
            or type(now) is not int or now <= 0
            or (error_code is not None and
                (not isinstance(error_code, str) or not self._ERROR.fullmatch(error_code)))):
            return False
        with self._lock:
            try:
                self._db.execute("BEGIN IMMEDIATE")
                row = self._db.execute(
                    "SELECT key_version,payload_cipher FROM sync_journal WHERE entry_id = ?",
                    (entry_id,),
                ).fetchone()
                if row is None:
                    self._db.execute("ROLLBACK")
                    return False
                key_version, ciphertext = row
                clear = self._decrypt(ciphertext, self._aad(entry_id), key_version)
                current = self._decode(entry_id, clear)
                if (current.state not in expected_states or now < current.updated_at
                    or (new_state == SyncState.IN_FLIGHT and now < current.next_attempt_at)):
                    self._db.execute("ROLLBACK")
                    return False
                attempts = current.attempts + 1 if new_state == SyncState.IN_FLIGHT else current.attempts
                if attempts > 32:
                    self._db.execute("ROLLBACK")
                    return False
                next_attempt = now
                if new_state == SyncState.FAILED:
                    next_attempt = now + min(30 * (2 ** min(attempts, 7)), 3_600)
                    if error_code is None:
                        self._db.execute("ROLLBACK")
                        return False
                elif error_code is not None:
                    self._db.execute("ROLLBACK")
                    return False
                updated = replace(
                    current, state=new_state, attempts=attempts,
                    updated_at=now, next_attempt_at=next_attempt,
                    last_error_code=error_code,
                )
                encoded = self._encode(updated)
                new_key_version, new_cipher = self._encrypt(encoded, self._aad(entry_id))
                if (type(new_key_version) is not int or new_key_version <= 0
                    or not isinstance(new_cipher, bytes) or not new_cipher):
                    self._db.execute("ROLLBACK")
                    return False
                self._db.execute(
                    "UPDATE sync_journal SET key_version = ?, payload_cipher = ? WHERE entry_id = ?",
                    (new_key_version, new_cipher, entry_id),
                )
                self._db.execute("COMMIT")
                return True
            except Exception:
                try:
                    self._db.execute("ROLLBACK")
                except Exception:
                    pass
                return False

    def recover_interrupted(self, *, now: int, stale_after_seconds: int = 120,
                            limit: int = 256) -> tuple[str, ...]:
        """Move abandoned IN_FLIGHT rows to FAILED so safe retry can resume.

        Only rows whose last durable state update is older than the lease are
        eligible. The ordinary transition path enforces retry backoff/attempt
        limits and serializes each update with BEGIN IMMEDIATE.
        """
        if (type(now) is not int or now <= 0
            or type(stale_after_seconds) is not int or not 30 <= stale_after_seconds <= 86_400
            or type(limit) is not int or not 1 <= limit <= 1024):
            raise ValueError("Paramètres de reprise invalides.")
        cutoff = now - stale_after_seconds
        if cutoff <= 0:
            return ()
        candidates = [
            entry for entry in self.load_all()
            if entry.state == SyncState.IN_FLIGHT and entry.updated_at <= cutoff
        ][:limit]
        recovered = []
        for entry in candidates:
            if self.transition(
                entry.entry_id, expected_states=(SyncState.IN_FLIGHT,),
                new_state=SyncState.FAILED, now=now,
                error_code="INTERRUPTED_RECOVERED",
            ):
                recovered.append(entry.entry_id)
        return tuple(recovered)

    def list_retryable(self, *, now: int, limit: int = 256) -> tuple[SyncJournalEntry, ...]:
        """List eligible queued/retryable entries without changing their state."""
        if type(now) is not int or now <= 0 or type(limit) is not int or not 1 <= limit <= 1024:
            raise ValueError("Paramètres de consultation invalides.")
        entries = self.load_all()
        eligible = [
            entry for entry in entries
            if entry.state in {SyncState.PENDING, SyncState.FAILED}
            and entry.next_attempt_at <= now and entry.attempts < 32
        ]
        eligible.sort(key=lambda entry: (entry.next_attempt_at, entry.created_at, entry.entry_id))
        return tuple(eligible[:limit])

    def count(self) -> int:
        with self._lock:
            row = self._db.execute("SELECT COUNT(*) FROM sync_journal").fetchone()
            return int(row[0]) if row else 0

    def close(self) -> None:
        with self._lock:
            self._db.close()
