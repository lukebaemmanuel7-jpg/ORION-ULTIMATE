"""Crash-persistent replay guard for signed ORION sync sessions.

The database stores only session IDs and highest accepted sequence numbers.
Updates are serialized with BEGIN IMMEDIATE so concurrent receiver threads
cannot both accept the same sequence.
"""
from __future__ import annotations

import os
from pathlib import Path
import re
import sqlite3
from threading import RLock

from orion_federation import ReplayGuard


class SQLiteReplayGuard(ReplayGuard):
    MAX_SESSIONS = 4096
    SESSION_RE = re.compile(r"[A-Za-z0-9-]{16,64}")

    def __init__(self, database_path, *, max_future_gap: int = 64,
                 max_sessions: int = 2048):
        super().__init__(max_future_gap=max_future_gap)
        if type(max_sessions) is not int or not 1 <= max_sessions <= self.MAX_SESSIONS:
            raise ValueError("Limite de sessions anti-rejeu invalide.")
        self.path = Path(database_path).expanduser().absolute()
        cursor = self.path
        while cursor != cursor.parent:
            if cursor.is_symlink():
                raise ValueError("Chemin anti-rejeu contenant un lien symbolique.")
            cursor = cursor.parent
        self.path.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
        cursor = self.path
        while cursor != cursor.parent:
            if cursor.is_symlink():
                raise ValueError("Chemin anti-rejeu contenant un lien symbolique.")
            cursor = cursor.parent
        if self.path.exists() and not self.path.is_file():
            raise ValueError("Base anti-rejeu non régulière.")
        self.max_sessions = max_sessions
        self._lock = RLock()
        self._db = sqlite3.connect(str(self.path), timeout=10,
                                   isolation_level=None, check_same_thread=False)
        try:
            os.chmod(self.path, 0o600)
            self._db.execute("PRAGMA journal_mode=WAL")
            self._db.execute("PRAGMA synchronous=FULL")
            self._db.execute("PRAGMA secure_delete=ON")
            self._db.execute("CREATE TABLE IF NOT EXISTS replay_sessions ("
                             "session_id TEXT PRIMARY KEY NOT NULL,"
                             "highest_sequence INTEGER NOT NULL CHECK(highest_sequence>=0))")
            rows = self._db.execute("SELECT session_id,highest_sequence FROM replay_sessions").fetchall()
            if len(rows) > max_sessions:
                raise ValueError("Registre anti-rejeu supérieur à la capacité.")
            for session, sequence in rows:
                if (not isinstance(session, str) or not self.SESSION_RE.fullmatch(session)
                        or type(sequence) is not int or sequence < 0):
                    raise ValueError("Registre anti-rejeu corrompu.")
                self._highest[session] = sequence
        except Exception:
            self._db.close()
            raise

    def accept(self, session_id: str, sequence: int) -> bool:
        if (not isinstance(session_id, str) or not self.SESSION_RE.fullmatch(session_id)
                or isinstance(sequence, bool) or not isinstance(sequence, int)
                or not 0 <= sequence <= 2**63 - 1):
            return False
        with self._lock:
            self._db.execute("BEGIN IMMEDIATE")
            try:
                row = self._db.execute(
                    "SELECT highest_sequence FROM replay_sessions WHERE session_id=?",
                    (session_id,)).fetchone()
                previous = -1 if row is None else row[0]
                if type(previous) is not int or sequence <= previous:
                    self._db.execute("ROLLBACK")
                    return False
                if (sequence >= self.max_future_gap if previous < 0
                        else sequence - previous > self.max_future_gap):
                    self._db.execute("ROLLBACK")
                    return False
                if row is None:
                    count = self._db.execute("SELECT COUNT(*) FROM replay_sessions").fetchone()[0]
                    if count >= self.max_sessions:
                        self._db.execute("ROLLBACK")
                        return False
                    self._db.execute("INSERT INTO replay_sessions VALUES(?,?)",
                                     (session_id, sequence))
                else:
                    self._db.execute("UPDATE replay_sessions SET highest_sequence=? WHERE session_id=?",
                                     (sequence, session_id))
                self._db.execute("COMMIT")
                self._highest[session_id] = sequence
                return True
            except Exception:
                self._db.execute("ROLLBACK")
                raise

    def forget(self, session_id: str) -> None:
        # Session deletion is intentionally unavailable: deleting replay state
        # could make previously accepted signed traffic valid again.
        return None

    def close(self):
        with self._lock:
            self._db.close()
