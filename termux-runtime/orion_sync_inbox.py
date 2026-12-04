"""Durable encrypted staging inbox for incoming ORION sync envelopes."""
from __future__ import annotations

import hashlib
import sqlite3
import threading
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Callable

from orion_federation import ReplayGuard
from orion_sync_protocol import MAX_WIRE_BYTES


@dataclass(frozen=True)
class PendingSyncEnvelope:
    pending_id: str
    sender_device_id: str
    sender_key_id: str
    wire_message: bytes
    created_at: int


class SQLiteSyncInboxStore:
    """SQLite staging with encryption/decryption supplied by a real AEAD codec.

    No plaintext fallback exists. The caller must unlock and inject a protected
    AEAD codec before this store can be constructed.
    """

    def __init__(self, database_path: str | Path, *,
                 encrypt: Callable[[bytes], bytes],
                 decrypt: Callable[[bytes], bytes]):
        if not callable(encrypt) or not callable(decrypt):
            raise TypeError("Codec AEAD obligatoire.")
        self.path = str(database_path)
        self.encrypt = encrypt
        self.decrypt = decrypt
        self._lock = threading.RLock()
        self._db = sqlite3.connect(self.path, check_same_thread=False)
        self._db.execute("PRAGMA journal_mode=WAL")
        self._db.execute("PRAGMA synchronous=FULL")
        self._db.execute("""
            CREATE TABLE IF NOT EXISTS pending_sync (
                pending_id TEXT PRIMARY KEY,
                sender_device_id TEXT NOT NULL,
                sender_key_id TEXT NOT NULL,
                encrypted_wire BLOB NOT NULL,
                created_at INTEGER NOT NULL
            )
        """)
        self._db.commit()
        self._db.execute("""
            CREATE TABLE IF NOT EXISTS replay_sequences (
                sender_device_id TEXT NOT NULL,
                session_id TEXT NOT NULL,
                highest_sequence INTEGER NOT NULL,
                PRIMARY KEY (sender_device_id, session_id)
            )
        """)

        self._db.commit()

    def accept_sequence(self, sender_device_id: str, session_id: str, sequence: int) -> bool:
        """Persist anti-replay state atomically across process restarts."""
        if (
            not isinstance(sender_device_id, str) or not sender_device_id
            or not isinstance(session_id, str) or not 16 <= len(session_id) <= 128
            or not isinstance(sequence, int) or isinstance(sequence, bool) or sequence < 0
        ):
            return False
        with self._lock:
            self._db.execute("BEGIN IMMEDIATE")
            try:
                row = self._db.execute(
                    "SELECT highest_sequence FROM replay_sequences "
                    "WHERE sender_device_id = ? AND session_id = ?",
                    (sender_device_id, session_id),
                ).fetchone()
                previous = row[0] if row is not None else -1
                if sequence <= previous:
                    self._db.rollback()
                    return False
                if row is None:
                    self._db.execute(
                        "INSERT INTO replay_sequences VALUES (?, ?, ?)",
                        (sender_device_id, session_id, sequence),
                    )
                else:
                    self._db.execute(
                        "UPDATE replay_sequences SET highest_sequence = ? "
                        "WHERE sender_device_id = ? AND session_id = ?",
                        (sequence, sender_device_id, session_id),
                    )
                self._db.commit()
                return True
            except Exception:
                self._db.rollback()
                raise

    def stage(self, raw: bytes, *, sender_device_id: str,
              sender_key_id: str) -> str:
        if not isinstance(raw, bytes) or not 1 <= len(raw) <= MAX_WIRE_BYTES:
            raise ValueError("Message hors limites.")
        if not sender_device_id or not sender_key_id:
            raise ValueError("Identité d'émetteur obligatoire.")
        pending_id = hashlib.sha256(raw).hexdigest()
        sealed = self.encrypt(raw)
        if not isinstance(sealed, bytes) or not sealed or sealed == raw:
            raise ValueError("Le codec n'a pas produit de contenu chiffré distinct.")
        with self._lock:
            self._db.execute(
                "INSERT OR IGNORE INTO pending_sync VALUES (?, ?, ?, ?, ?)",
                (pending_id, sender_device_id, sender_key_id, sealed, int(time.time())),
            )
            self._db.commit()
        return pending_id

    def list_pending(self, limit: int = 100) -> tuple[PendingSyncEnvelope, ...]:
        if not 1 <= limit <= 1000:
            raise ValueError("Limite de lecture invalide.")
        with self._lock:
            rows = self._db.execute(
                "SELECT pending_id, sender_device_id, sender_key_id, encrypted_wire, created_at "
                "FROM pending_sync ORDER BY created_at, pending_id LIMIT ?", (limit,)
            ).fetchall()
        results = []
        for pending_id, sender_id, key_id, sealed, created_at in rows:
            raw = self.decrypt(bytes(sealed))
            if not isinstance(raw, bytes) or hashlib.sha256(raw).hexdigest() != pending_id:
                raise ValueError("Intégrité du message en attente invalide.")
            results.append(PendingSyncEnvelope(pending_id, sender_id, key_id, raw, created_at))
        return tuple(results)

    def remove(self, pending_id: str) -> bool:
        if not isinstance(pending_id, str) or len(pending_id) != 64:
            return False
        with self._lock:
            cursor = self._db.execute("DELETE FROM pending_sync WHERE pending_id = ?", (pending_id,))
            self._db.commit()
            return cursor.rowcount == 1

    def close(self) -> None:
        with self._lock:
            self._db.close()


class SQLiteReplayGuard(ReplayGuard):
    """Replay guard backed by the same durable SQLite database as the inbox."""

    def __init__(self, inbox: SQLiteSyncInboxStore):
        if not isinstance(inbox, SQLiteSyncInboxStore):
            raise TypeError("Boîte SQLite durable obligatoire.")
        super().__init__()
        self.inbox = inbox

    def accept(self, device_id: str, session_id: str, sequence: int) -> bool:
        return self.inbox.accept_sequence(device_id, session_id, sequence)
