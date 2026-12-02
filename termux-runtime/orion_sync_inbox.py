"""Encrypted SQLite staging inbox; incoming batches are never auto-applied."""
from __future__ import annotations
import hashlib, sqlite3, time
from dataclasses import dataclass
from pathlib import Path
from threading import RLock

MAX_PENDING_ITEMS = 1000
MAX_PENDING_BYTES = 100 * 1024 * 1024

@dataclass(frozen=True)
class PendingSyncItem:
    pending_id: str
    sender_device_id: str
    sender_key_id: str
    wire_message: bytes
    received_at: int

class SQLiteSyncInboxStore:
    def __init__(self, path, *, encrypt, decrypt):
        if not callable(encrypt) or not callable(decrypt):
            raise TypeError("Un chiffrement authentifié est obligatoire.")
        self.path = str(path)
        Path(self.path).parent.mkdir(parents=True, exist_ok=True)
        self.encrypt, self.decrypt = encrypt, decrypt
        self._lock = RLock()
        self.db = sqlite3.connect(self.path, isolation_level=None, check_same_thread=False)
        self.db.execute("PRAGMA journal_mode=WAL")
        self.db.execute("PRAGMA foreign_keys=ON")
        self.db.execute("""CREATE TABLE IF NOT EXISTS pending_sync(
            pending_id TEXT PRIMARY KEY, sender_device_id TEXT NOT NULL,
            sender_key_id TEXT NOT NULL, encrypted_wire BLOB NOT NULL,
            received_at INTEGER NOT NULL)""")

    def stage(self, wire_message: bytes, *, sender_device_id: str, sender_key_id: str) -> str:
        if not isinstance(wire_message, bytes) or not wire_message or len(wire_message) > 2 * 1024 * 1024:
            raise ValueError("Message à mettre en attente invalide.")
        if not sender_device_id or not sender_key_id:
            raise ValueError("Identité du pair absente.")
        pending_id = hashlib.sha256(wire_message).hexdigest()
        encrypted = self.encrypt(wire_message)
        if not isinstance(encrypted, bytes) or not 1 <= len(encrypted) <= 2 * 1024 * 1024 + 16 * 1024:
            raise ValueError("Le chiffrement de la boîte a échoué ou a produit un résultat excessif.")
        with self._lock:
            self.db.execute("BEGIN IMMEDIATE")
            try:
                if self.db.execute("SELECT 1 FROM pending_sync WHERE pending_id=?", (pending_id,)).fetchone():
                    self.db.execute("COMMIT")
                    return pending_id
                count, total = self.db.execute(
                    "SELECT COUNT(*),COALESCE(SUM(length(encrypted_wire)),0) FROM pending_sync"
                ).fetchone()
                if count >= MAX_PENDING_ITEMS or total + len(encrypted) > MAX_PENDING_BYTES:
                    raise ValueError("Quota de boîte de réception ORION atteinte.")
                self.db.execute(
                    "INSERT INTO pending_sync VALUES(?,?,?,?,?)",
                    (pending_id, sender_device_id, sender_key_id, encrypted, int(time.time() * 1000))
                )
                self.db.execute("COMMIT")
            except Exception:
                if self.db.in_transaction:
                    self.db.execute("ROLLBACK")
                raise
        return pending_id

    def list_pending(self, limit: int = 100):
        if type(limit) is not int or not 1 <= limit <= 1000:
            raise ValueError("Limite de lecture invalide.")
        with self._lock:
            rows = self.db.execute(
                "SELECT pending_id,sender_device_id,sender_key_id,encrypted_wire,received_at "
                "FROM pending_sync ORDER BY received_at LIMIT ?", (limit,)
            ).fetchall()
        result = []
        for pending_id, sender, key_id, encrypted, received in rows:
            if not 1 <= len(encrypted) <= 2 * 1024 * 1024 + 16 * 1024:
                raise ValueError("Bloc chiffré de boîte hors limites.")
            wire = self.decrypt(bytes(encrypted))
            if not isinstance(wire, bytes) or hashlib.sha256(wire).hexdigest() != pending_id:
                raise ValueError("Intégrité de l'élément en attente invalide.")
            result.append(PendingSyncItem(pending_id, sender, key_id, wire, received))
        return tuple(result)

    def remove(self, pending_id: str) -> bool:
        with self._lock:
            cursor = self.db.execute("DELETE FROM pending_sync WHERE pending_id=?", (pending_id,))
            return cursor.rowcount == 1

    def close(self):
        with self._lock:
            self.db.close()


class SQLiteSyncOutboxStore:
    """Durable encrypted outbox; records are deleted only after verified signed ACK."""
    def __init__(self, path, *, encrypt, decrypt):
        import sqlite3
        self.path = str(path)
        Path(self.path).parent.mkdir(parents=True, exist_ok=True)
        if not callable(encrypt) or not callable(decrypt):
            raise TypeError("Un chiffrement authentifié est obligatoire.")
        self.encrypt, self.decrypt = encrypt, decrypt
        self._lock = RLock()
        self.db = sqlite3.connect(self.path, isolation_level=None, check_same_thread=False)
        self.db.execute("PRAGMA journal_mode=WAL")
        self.db.execute("""CREATE TABLE IF NOT EXISTS pending_outbox(
            batch_id TEXT PRIMARY KEY, peer_device_id TEXT NOT NULL,
            encrypted_wire BLOB NOT NULL, created_at INTEGER NOT NULL)""")

    def enqueue(self, batch_id: str, peer_device_id: str, wire_message: bytes) -> None:
        import time
        if not isinstance(batch_id, str) or not batch_id or len(batch_id) > 128:
            raise ValueError("Identifiant de lot invalide.")
        if not isinstance(peer_device_id, str) or not peer_device_id:
            raise ValueError("Pair destinataire absent.")
        if not isinstance(wire_message, bytes) or not 1 <= len(wire_message) <= 2 * 1024 * 1024:
            raise ValueError("Enveloppe sortante hors limites.")
        encrypted = self.encrypt(wire_message)
        if not isinstance(encrypted, bytes) or not 1 <= len(encrypted) <= 2 * 1024 * 1024 + 16 * 1024:
            raise ValueError("Le chiffrement de la boîte sortante a échoué.")
        with self._lock:
            self.db.execute("BEGIN IMMEDIATE")
            try:
                old = self.db.execute(
                    "SELECT length(encrypted_wire) FROM pending_outbox WHERE batch_id=?", (batch_id,)
                ).fetchone()
                count, total = self.db.execute(
                    "SELECT COUNT(*),COALESCE(SUM(length(encrypted_wire)),0) FROM pending_outbox"
                ).fetchone()
                projected = total - (old[0] if old else 0) + len(encrypted)
                if (old is None and count >= MAX_PENDING_ITEMS) or projected > MAX_PENDING_BYTES:
                    raise ValueError("Quota de boîte de sortie ORION atteinte.")
                self.db.execute("INSERT OR REPLACE INTO pending_outbox VALUES(?,?,?,?)",
                    (batch_id, peer_device_id, encrypted, int(time.time() * 1000)))
                self.db.execute("COMMIT")
            except Exception:
                if self.db.in_transaction:
                    self.db.execute("ROLLBACK")
                raise

    def next_pending(self, peer_device_id: str):
        with self._lock:
            row = self.db.execute(
                "SELECT batch_id,encrypted_wire FROM pending_outbox WHERE peer_device_id=? ORDER BY created_at LIMIT 1",
                (peer_device_id,)
            ).fetchone()
        if row is None:
            return None
        batch_id, encrypted = row
        if not 1 <= len(encrypted) <= 2 * 1024 * 1024 + 16 * 1024:
            raise ValueError("Bloc sortant chiffré hors limites.")
        wire = self.decrypt(bytes(encrypted))
        if not isinstance(wire, bytes) or not wire:
            raise ValueError("Enveloppe sortante corrompue.")
        return batch_id, wire

    def acknowledge(self, batch_id: str) -> bool:
        with self._lock:
            cursor = self.db.execute("DELETE FROM pending_outbox WHERE batch_id=?", (batch_id,))
            return cursor.rowcount == 1

    def close(self):
        with self._lock:
            self.db.close()
