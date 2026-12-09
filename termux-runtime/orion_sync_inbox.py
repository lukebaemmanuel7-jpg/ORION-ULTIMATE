"""Encrypted, approval-gated inbox for signed ORION sync envelopes.

The store persists only AEAD ciphertext plus bounded routing metadata. It never
imports memory records. Key custody and signature verification are injected.
"""
from __future__ import annotations

import hashlib
import json
import os
import re
import sqlite3
import time
from dataclasses import dataclass
from pathlib import Path
from threading import RLock
from typing import Callable

from orion_sync_protocol import MAX_WIRE_BYTES, VerifiedSyncMessage

MAX_PENDING = 256
MAX_ACK_CACHE = 8192
DEVICE_ID_RE = re.compile(r"[A-Za-z0-9._-]{8,80}")


@dataclass(frozen=True)
class PendingSyncApproval:
    pending_id: str
    sender_device_id: str
    sender_key_id: str
    received_at: int
    wire_message: bytes


class SQLiteSyncInboxStore:
    """Durable inbox. encrypt/decrypt use (bytes, AAD) and versioned AEAD."""

    def __init__(self, database_path, *, encrypt: Callable, decrypt: Callable,
                 capacity: int = MAX_PENDING):
        if not callable(encrypt) or not callable(decrypt) or type(capacity) is not int or not 1 <= capacity <= 4096:
            raise ValueError("Configuration de boîte de réception invalide.")
        self.path = Path(database_path).expanduser()
        self.path.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
        if self.path.parent.is_symlink() or self.path.is_symlink():
            raise ValueError("Chemin de boîte de réception symbolique refusé.")
        self.encrypt, self.decrypt, self.capacity = encrypt, decrypt, capacity
        self._lock = RLock()
        self.db = sqlite3.connect(str(self.path), timeout=5, isolation_level=None,
                                  check_same_thread=False)
        self.db.execute("PRAGMA journal_mode=WAL")
        self.db.execute("PRAGMA synchronous=FULL")
        self.db.execute("PRAGMA secure_delete=ON")
        self.db.execute("""CREATE TABLE IF NOT EXISTS sync_inbox (
            pending_id TEXT PRIMARY KEY,
            sender_device_id TEXT NOT NULL,
            sender_key_id TEXT NOT NULL,
            received_at INTEGER NOT NULL,
            key_version INTEGER NOT NULL,
            ciphertext BLOB NOT NULL,
            state TEXT NOT NULL CHECK(state IN ('PENDING','REJECTED','APPLIED'))
        )""")
        # Backward-compatible schema migration. Semantic identity is routing
        # metadata only; the full signed envelope remains AEAD-encrypted.
        columns = {row[1] for row in self.db.execute("PRAGMA table_info(sync_inbox)")}
        if "batch_id" not in columns:
            self.db.execute("ALTER TABLE sync_inbox ADD COLUMN batch_id TEXT")
        if "batch_digest" not in columns:
            self.db.execute("ALTER TABLE sync_inbox ADD COLUMN batch_digest TEXT")
        self.db.execute("""CREATE UNIQUE INDEX IF NOT EXISTS
            ux_sync_inbox_semantic_batch
            ON sync_inbox(sender_device_id,sender_key_id,batch_id)
            WHERE batch_id IS NOT NULL""")
        self.db.execute("""CREATE TABLE IF NOT EXISTS sync_acknowledgements (
            sender_device_id TEXT NOT NULL,
            sender_key_id TEXT NOT NULL,
            session_id TEXT NOT NULL,
            sequence INTEGER NOT NULL,
            batch_id TEXT NOT NULL,
            batch_digest TEXT NOT NULL,
            key_version INTEGER NOT NULL,
            ciphertext BLOB NOT NULL,
            PRIMARY KEY(sender_device_id,sender_key_id,session_id,sequence)
        )""")
        # Durable, content-free decision audit. The original signed wire stays
        # encrypted in sync_inbox; this table stores only the decision metadata.
        self.db.execute("""CREATE TABLE IF NOT EXISTS sync_conflict_resolutions (
            pending_id TEXT PRIMARY KEY,
            action TEXT NOT NULL CHECK(action IN ('KEEP_LOCAL')),
            resolved_at INTEGER NOT NULL,
            FOREIGN KEY(pending_id) REFERENCES sync_inbox(pending_id)
        )""")
        try:
            os.chmod(self.path, 0o600)
        except OSError:
            pass

    def stage(self, raw: bytes, *, sender_device_id: str, sender_key_id: str,
              received_at: int | None = None, batch_id: str | None = None,
              batch_digest: str | None = None) -> str:
        if (not isinstance(raw, bytes) or not 1 <= len(raw) <= MAX_WIRE_BYTES
            or not isinstance(sender_device_id, str) or not DEVICE_ID_RE.fullmatch(sender_device_id)
            or not isinstance(sender_key_id, str) or not re.fullmatch(r"[a-f0-9]{64}", sender_key_id)
            or ((batch_id is None) != (batch_digest is None))
            or (batch_id is not None and (not isinstance(batch_id, str)
                or not re.fullmatch(r"batch-[a-f0-9]{32}", batch_id)))
            or (batch_digest is not None and (not isinstance(batch_digest, str)
                or not re.fullmatch(r"[a-f0-9]{64}", batch_digest)))):
            raise ValueError("Enveloppe ou identité de pair invalide.")
        timestamp = int(time.time()) if received_at is None else received_at
        if type(timestamp) is not int or timestamp <= 0:
            raise ValueError("Horodatage invalide.")
        pending_id = hashlib.sha256(raw).hexdigest()
        aad = ("ORION-SYNC-INBOX-V1:" + pending_id).encode("ascii")
        version, ciphertext = self.encrypt(raw, aad)
        if type(version) is not int or version <= 0 or not isinstance(ciphertext, bytes) or not ciphertext:
            raise ValueError("Le fournisseur AEAD a retourné une enveloppe invalide.")
        with self._lock:
            self.db.execute("BEGIN IMMEDIATE")
            try:
                existing = self.db.execute(
                    "SELECT sender_device_id,sender_key_id FROM sync_inbox WHERE pending_id=?",
                    (pending_id,)).fetchone()
                if existing:
                    if existing != (sender_device_id, sender_key_id):
                        raise ValueError("Collision d'identité dans la boîte.")
                    self.db.execute("COMMIT")
                    return pending_id
                if batch_id is not None:
                    semantic = self.db.execute(
                        """SELECT pending_id,batch_digest FROM sync_inbox
                           WHERE sender_device_id=? AND sender_key_id=? AND batch_id=?""",
                        (sender_device_id, sender_key_id, batch_id)).fetchone()
                    if semantic:
                        if semantic[1] != batch_digest:
                            raise ValueError("Conflit d'intégrité: identifiant de lot réutilisé avec un autre contenu.")
                        self.db.execute("COMMIT")
                        return semantic[0]
                count = self.db.execute(
                    "SELECT COUNT(*) FROM sync_inbox WHERE state='PENDING'").fetchone()[0]
                if count >= self.capacity:
                    raise OverflowError("Boîte d'approbation pleine.")
                self.db.execute("""INSERT INTO sync_inbox
                    (pending_id,sender_device_id,sender_key_id,received_at,key_version,ciphertext,state,
                     batch_id,batch_digest)
                    VALUES(?,?,?,?,?,?, 'PENDING',?,?)""",
                    (pending_id, sender_device_id, sender_key_id, timestamp, version, ciphertext,
                     batch_id, batch_digest))
                self.db.execute("COMMIT")
                return pending_id
            except Exception:
                self.db.execute("ROLLBACK")
                raise

    def get_or_create_ack(
        self, *, sender_device_id: str, sender_key_id: str,
        session_id: str, sequence: int, batch_id: str, batch_digest: str,
        create_ack: Callable[[], bytes],
    ) -> bytes:
        """Return the same durable signed ACK for every exact transfer retry.

        ACK JSON is encrypted at rest. The unique peer/session/sequence key
        prevents a different batch from reusing an acknowledged sequence.
        """
        if (not isinstance(sender_device_id, str) or not DEVICE_ID_RE.fullmatch(sender_device_id)
            or not isinstance(sender_key_id, str) or not re.fullmatch(r"[a-f0-9]{64}", sender_key_id)
            or not isinstance(session_id, str) or not re.fullmatch(r"[A-Za-z0-9-]{16,64}", session_id)
            or type(sequence) is not int or not 0 <= sequence <= 2**63 - 1
            or not isinstance(batch_id, str) or not re.fullmatch(r"batch-[a-f0-9]{32}", batch_id)
            or not isinstance(batch_digest, str) or not re.fullmatch(r"[a-f0-9]{64}", batch_digest)
            or not callable(create_ack)):
            raise ValueError("Contexte de cache ACK invalide.")
        aad = (
            "ORION-SYNC-ACK-CACHE-V1:" + sender_device_id + ":" + sender_key_id + ":"
            + session_id + ":" + str(sequence) + ":" + batch_id + ":" + batch_digest
        ).encode("ascii")

        def load_existing(row):
            if row[0] != batch_id or row[1] != batch_digest:
                raise ValueError("Séquence ACK réutilisée pour un autre lot.")
            raw = self.decrypt(bytes(row[3]), aad, row[2])
            if not isinstance(raw, bytes) or not 1 <= len(raw) <= 16 * 1024:
                raise ValueError("ACK persistant invalide.")
            return raw

        with self._lock:
            row = self.db.execute(
                """SELECT batch_id,batch_digest,key_version,ciphertext
                   FROM sync_acknowledgements
                   WHERE sender_device_id=? AND sender_key_id=? AND session_id=? AND sequence=?""",
                (sender_device_id, sender_key_id, session_id, sequence),
            ).fetchone()
            if row is not None:
                return load_existing(row)

        candidate = create_ack()
        if not isinstance(candidate, bytes) or not 1 <= len(candidate) <= 16 * 1024:
            raise ValueError("Le signataire a retourné un ACK invalide.")
        version, ciphertext = self.encrypt(candidate, aad)
        if type(version) is not int or version <= 0 or not isinstance(ciphertext, bytes) or not ciphertext:
            raise ValueError("Le fournisseur AEAD a retourné un ACK chiffré invalide.")

        with self._lock:
            self.db.execute("BEGIN IMMEDIATE")
            try:
                row = self.db.execute(
                    """SELECT batch_id,batch_digest,key_version,ciphertext
                       FROM sync_acknowledgements
                       WHERE sender_device_id=? AND sender_key_id=? AND session_id=? AND sequence=?""",
                    (sender_device_id, sender_key_id, session_id, sequence),
                ).fetchone()
                if row is not None:
                    existing_ack = load_existing(row)
                    self.db.execute("COMMIT")
                    return existing_ack
                count = self.db.execute(
                    "SELECT COUNT(*) FROM sync_acknowledgements"
                ).fetchone()[0]
                if count >= MAX_ACK_CACHE:
                    raise OverflowError("Cache durable des ACK pleine.")
                self.db.execute(
                    """INSERT INTO sync_acknowledgements
                       (sender_device_id,sender_key_id,session_id,sequence,batch_id,batch_digest,key_version,ciphertext)
                       VALUES(?,?,?,?,?,?,?,?)""",
                    (sender_device_id, sender_key_id, session_id, sequence,
                     batch_id, batch_digest, version, ciphertext),
                )
                self.db.execute("COMMIT")
                return candidate
            except Exception:
                self.db.execute("ROLLBACK")
                raise

    def list_pending(self, limit: int = 100) -> tuple[PendingSyncApproval, ...]:
        if type(limit) is not int or not 1 <= limit <= 256:
            raise ValueError("Limite de consultation invalide.")
        with self._lock:
            rows = self.db.execute("""SELECT pending_id,sender_device_id,sender_key_id,
                received_at,key_version,ciphertext FROM sync_inbox
                WHERE state='PENDING' ORDER BY received_at,pending_id LIMIT ?""",
                (limit,)).fetchall()
        result = []
        for pending_id, sender, key_id, received, version, ciphertext in rows:
            aad = ("ORION-SYNC-INBOX-V1:" + pending_id).encode("ascii")
            raw = self.decrypt(bytes(ciphertext), aad, version)
            if (not isinstance(raw, bytes) or hashlib.sha256(raw).hexdigest() != pending_id):
                raise ValueError("Intégrité de l'entrée de boîte invalide.")
            result.append(PendingSyncApproval(pending_id, sender, key_id, received, raw))
        return tuple(result)

    def mark(self, pending_id: str, *, state: str, explicitly_approved: bool = False) -> bool:
        if (not isinstance(pending_id, str) or not re.fullmatch(r"[a-f0-9]{64}", pending_id)
            or state not in {"REJECTED", "APPLIED"}
            or (state == "APPLIED" and explicitly_approved is not True)):
            raise PermissionError("Transition d'approbation invalide.")
        with self._lock:
            cursor = self.db.execute("""UPDATE sync_inbox SET state=?
                WHERE pending_id=? AND state='PENDING'""", (state, pending_id))
            return cursor.rowcount == 1

    def resolve_conflict_keep_local(
        self, pending_id: str, *, explicitly_confirmed: bool,
        resolved_at: int | None = None,
    ) -> bool:
        """Keep the local version and close this pending conflict atomically.

        The encrypted remote wire is retained for audit/recovery; this method
        never writes to the memory repository or exposes remote plaintext.
        """
        if (explicitly_confirmed is not True
            or not isinstance(pending_id, str)
            or not re.fullmatch(r"[a-f0-9]{64}", pending_id)):
            raise PermissionError("Une confirmation explicite et un identifiant valide sont requis.")
        timestamp = int(time.time()) if resolved_at is None else resolved_at
        if type(timestamp) is not int or timestamp <= 0:
            raise ValueError("Horodatage de résolution invalide.")
        with self._lock:
            self.db.execute("BEGIN IMMEDIATE")
            try:
                row = self.db.execute(
                    "SELECT state FROM sync_inbox WHERE pending_id=?",
                    (pending_id,),
                ).fetchone()
                if row is None:
                    raise KeyError("Lot de synchronisation introuvable.")
                if row[0] != "PENDING":
                    self.db.execute("COMMIT")
                    return False
                self.db.execute(
                    """INSERT INTO sync_conflict_resolutions
                       (pending_id,action,resolved_at) VALUES(?,?,?)""",
                    (pending_id, "KEEP_LOCAL", timestamp),
                )
                changed = self.db.execute(
                    "UPDATE sync_inbox SET state='REJECTED' WHERE pending_id=? AND state='PENDING'",
                    (pending_id,),
                ).rowcount
                if changed != 1:
                    raise RuntimeError("La résolution concurrente n'a pas pu être finalisée.")
                self.db.execute("COMMIT")
                return True
            except Exception:
                self.db.execute("ROLLBACK")
                raise

    def get_conflict_resolution(self, pending_id: str):
        if not isinstance(pending_id, str) or not re.fullmatch(r"[a-f0-9]{64}", pending_id):
            raise ValueError("Identifiant de lot invalide.")
        with self._lock:
            row = self.db.execute(
                "SELECT action,resolved_at FROM sync_conflict_resolutions WHERE pending_id=?",
                (pending_id,),
            ).fetchone()
        return None if row is None else {"action": row[0], "resolved_at": row[1]}

    def close(self):
        with self._lock:
            self.db.close()


class OrionSyncReceiver:
    """Verify a signed envelope, then durably stage it for human approval.

    expected_sender must come from the local pinned-peer registry, not from the
    untrusted wire fields. The receiver deliberately never applies the payload.
    """

    def __init__(self, inbox: SQLiteSyncInboxStore, *, trust_store,
                 verifier: Callable, replay_guard, local_device_id: str):
        if inbox is None or not callable(verifier) or not isinstance(local_device_id, str):
            raise ValueError("Configuration du récepteur invalide.")
        self.inbox, self.trust_store = inbox, trust_store
        self.verifier, self.replay_guard = verifier, replay_guard
        self.local_device_id = local_device_id

    def receive(self, raw: bytes, *, expected_sender) -> str:
        from orion_sync_protocol import verify_signed_sync_message
        if expected_sender is None:
            raise PermissionError("Un pair épinglé est obligatoire.")
        # Verification checks exact device/key trust, signature, recipient,
        # schema, payload digest and replay sequence before persistence.
        verified = verify_signed_sync_message(
            raw, expected_sender=expected_sender,
            expected_recipient_device_id=self.local_device_id,
            trust_store=self.trust_store, verifier=self.verifier,
            replay_guard=self.replay_guard,
        )
        if not isinstance(verified, VerifiedSyncMessage):
            raise PermissionError("Message non vérifié.")
        # The protocol verifier has already validated the complete batch
        # schema and exact payload digest. Derive a stable semantic key so a
        # retransmission in a new session cannot create another approval row.
        batch = json.loads(verified.payload.decode("utf-8"))
        batch_id = batch["batch_id"]
        batch_digest = hashlib.sha256(verified.payload).hexdigest()
        return self.inbox.stage(
            raw, sender_device_id=verified.sender.device_id,
            sender_key_id=verified.sender.signing_key_id,
            batch_id=batch_id, batch_digest=batch_digest,
        )
