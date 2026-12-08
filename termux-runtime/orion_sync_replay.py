"""Durable SQLite replay guard for authenticated ORION sync sessions."""
from __future__ import annotations

import hashlib
import os
from pathlib import Path
import re
import sqlite3
from threading import RLock


class SQLiteReplayGuard:
    """Persist highest accepted sequence per session across process restarts.

    Call accept only after AEAD authentication and the pinned device-signature verification.
    Sessions are not silently evicted: a full registry fails closed.
    """
    MAX_SESSIONS = 4096
    SESSION = re.compile(r"[A-Za-z0-9-]{16,64}")

    def __init__(self, database_path, max_future_gap: int = 64):
        if type(max_future_gap) is not int or not 1 <= max_future_gap <= 1024:
            raise ValueError("Fenêtre anti-rejeu invalide.")
        self.max_future_gap = max_future_gap
        self.path = Path(database_path).expanduser().absolute()
        cursor = self.path
        while cursor != cursor.parent:
            if cursor.is_symlink():
                raise ValueError("Chemin anti-rejeu contenant un lien symbolique.")
            cursor = cursor.parent
        self.path.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
        if self.path.exists() and not self.path.is_file():
            raise ValueError("Fichier anti-rejeu non sûr.")
        self._lock = RLock()
        self._db = sqlite3.connect(str(self.path), timeout=10, isolation_level=None,
                                   check_same_thread=False)
        try:
            os.chmod(self.path, 0o600)
            self._db.execute("PRAGMA journal_mode=WAL")
            self._db.execute("PRAGMA synchronous=FULL")
            self._db.execute(
                "CREATE TABLE IF NOT EXISTS replay_sessions ("
                "session_id TEXT PRIMARY KEY NOT NULL, highest_sequence INTEGER NOT NULL)"
            )
            # Retain a bounded fingerprint window so an exact retransmission
            # after a lost ACK can be acknowledged again without accepting a
            # different message at the same sequence number.
            self._db.execute(
                "CREATE TABLE IF NOT EXISTS replay_messages ("
                "session_id TEXT NOT NULL, sequence INTEGER NOT NULL, "
                "fingerprint TEXT NOT NULL, PRIMARY KEY(session_id, sequence))"
            )
            count = self._db.execute("SELECT COUNT(*) FROM replay_sessions").fetchone()[0]
            if count > self.MAX_SESSIONS:
                raise ValueError("Registre anti-rejeu supérieur à la capacité.")
        except Exception:
            self._db.close()
            raise

    def accept(self, session_id: str, sequence: int) -> bool:
        if (not isinstance(session_id, str) or not self.SESSION.fullmatch(session_id)
            or type(sequence) is not int or sequence < 0):
            return False
        with self._lock:
            try:
                self._db.execute("BEGIN IMMEDIATE")
                row = self._db.execute(
                    "SELECT highest_sequence FROM replay_sessions WHERE session_id=?",
                    (session_id,),
                ).fetchone()
                if row is None:
                    count = self._db.execute("SELECT COUNT(*) FROM replay_sessions").fetchone()[0]
                    if count >= self.MAX_SESSIONS or sequence >= self.max_future_gap:
                        self._db.execute("ROLLBACK")
                        return False
                    self._db.execute(
                        "INSERT INTO replay_sessions(session_id,highest_sequence) VALUES(?,?)",
                        (session_id, sequence),
                    )
                else:
                    previous = row[0]
                    if (type(previous) is not int or sequence <= previous
                        or sequence - previous > self.max_future_gap):
                        self._db.execute("ROLLBACK")
                        return False
                    self._db.execute(
                        "UPDATE replay_sessions SET highest_sequence=? WHERE session_id=?",
                        (sequence, session_id),
                    )
                self._db.execute("COMMIT")
                return True
            except Exception:
                if self._db.in_transaction:
                    self._db.execute("ROLLBACK")
                return False

    def accept_authenticated(self, session_id: str, sequence: int, fingerprint: str) -> bool:
        """Accept a fresh authenticated message or its exact retransmission.

        The fingerprint must be SHA-256 of the complete authenticated wire
        message. A different message reusing a sequence is always rejected.
        Only the latest max_future_gap-sized history is retained per session.
        """
        if (not isinstance(session_id, str) or not self.SESSION.fullmatch(session_id)
            or type(sequence) is not int or sequence < 0
            or not isinstance(fingerprint, str)
            or not re.fullmatch(r"[a-f0-9]{64}", fingerprint)):
            return False
        with self._lock:
            try:
                self._db.execute("BEGIN IMMEDIATE")
                row = self._db.execute(
                    "SELECT highest_sequence FROM replay_sessions WHERE session_id=?",
                    (session_id,),
                ).fetchone()
                if row is None:
                    count = self._db.execute("SELECT COUNT(*) FROM replay_sessions").fetchone()[0]
                    if count >= self.MAX_SESSIONS or sequence >= self.max_future_gap:
                        self._db.execute("ROLLBACK")
                        return False
                    self._db.execute(
                        "INSERT INTO replay_sessions(session_id,highest_sequence) VALUES(?,?)",
                        (session_id, sequence),
                    )
                    self._db.execute(
                        "INSERT INTO replay_messages(session_id,sequence,fingerprint) VALUES(?,?,?)",
                        (session_id, sequence, fingerprint),
                    )
                else:
                    previous = row[0]
                    if type(previous) is not int:
                        self._db.execute("ROLLBACK")
                        return False
                    if sequence <= previous:
                        known = self._db.execute(
                            "SELECT fingerprint FROM replay_messages WHERE session_id=? AND sequence=?",
                            (session_id, sequence),
                        ).fetchone()
                        self._db.execute("ROLLBACK")
                        return known is not None and known[0] == fingerprint
                    if sequence - previous > self.max_future_gap:
                        self._db.execute("ROLLBACK")
                        return False
                    self._db.execute(
                        "INSERT INTO replay_messages(session_id,sequence,fingerprint) VALUES(?,?,?)",
                        (session_id, sequence, fingerprint),
                    )
                    self._db.execute(
                        "UPDATE replay_sessions SET highest_sequence=? WHERE session_id=?",
                        (sequence, session_id),
                    )
                    self._db.execute(
                        "DELETE FROM replay_messages WHERE session_id=? AND sequence<?",
                        (session_id, max(0, sequence - self.max_future_gap)),
                    )
                self._db.execute("COMMIT")
                return True
            except Exception:
                if self._db.in_transaction:
                    self._db.execute("ROLLBACK")
                return False

    def forget(self, session_id: str, explicitly_approved: bool = False) -> bool:
        if (explicitly_approved is not True or not isinstance(session_id, str)
            or not self.SESSION.fullmatch(session_id)):
            return False
        with self._lock:
            try:
                self._db.execute("BEGIN IMMEDIATE")
                cursor = self._db.execute(
                    "DELETE FROM replay_sessions WHERE session_id=?", (session_id,)
                )
                self._db.execute("COMMIT")
                return cursor.rowcount == 1
            except Exception:
                if self._db.in_transaction:
                    self._db.execute("ROLLBACK")
                return False

    def close(self):
        with self._lock:
            self._db.close()



class PeerScopedReplayGuard:
    """Namespace durable sequence state by authenticated peer and session."""

    def __init__(self, store, peer_device_id: str):
        if (not callable(getattr(store, "accept", None))
            or not isinstance(peer_device_id, str)
            or not re.fullmatch(r"[A-Za-z0-9._-]{8,80}", peer_device_id)):
            raise ValueError("Garde anti-rejeu ou identité de pair invalide.")
        self._store = store
        self._peer = peer_device_id

    def accept(self, session_id: str, sequence: int) -> bool:
        if not isinstance(session_id, str) or not re.fullmatch(r"[A-Za-z0-9-]{16,64}", session_id):
            return False
        scoped = hashlib.sha256(
            ("ORION-REPLAY-PEER-V1\n" + self._peer + "\n" + session_id).encode("ascii")
        ).hexdigest()
        return self._store.accept(scoped, sequence)

    def accept_authenticated(self, session_id: str, sequence: int, fingerprint: str) -> bool:
        if not isinstance(session_id, str) or not re.fullmatch(r"[A-Za-z0-9-]{16,64}", session_id):
            return False
        accept_authenticated = getattr(self._store, "accept_authenticated", None)
        if not callable(accept_authenticated):
            return False
        scoped = hashlib.sha256(
            ("ORION-REPLAY-PEER-V1\\n" + self._peer + "\\n" + session_id).encode("ascii")
        ).hexdigest()
        return accept_authenticated(scoped, sequence, fingerprint)
