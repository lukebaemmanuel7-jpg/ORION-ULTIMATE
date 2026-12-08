"""Persistent local reminders for the foreground Termux runtime.

Delivery is attempted only while ORION is running. No background daemon or
Android alarm is installed by this module.
"""
from __future__ import annotations

from contextlib import contextmanager
from dataclasses import dataclass
from pathlib import Path
import os
import re
import shutil
import sqlite3
import subprocess
import threading
import time


@dataclass(frozen=True)
class TermuxReminder:
    reminder_id: int
    title: str
    created_at_ms: int
    due_at_ms: int
    status: str


class TermuxReminderStore:
    MAX_REMINDERS = 500
    MAX_DELAY_MINUTES = 365 * 24 * 60

    def __init__(self, data_root: str | os.PathLike[str]):
        root = Path(data_root).expanduser()
        if root.is_symlink():
            raise ValueError("Reminder data root cannot be a symlink.")
        root.mkdir(parents=True, exist_ok=True, mode=0o700)
        if root.is_symlink() or not root.is_dir():
            raise ValueError("Invalid reminder data root.")
        os.chmod(root, 0o700)
        self.directory = root / "reminders"
        if self.directory.is_symlink():
            raise ValueError("Reminder directory cannot be a symlink.")
        self.directory.mkdir(mode=0o700, exist_ok=True)
        if self.directory.is_symlink() or not self.directory.is_dir():
            raise ValueError("Invalid reminder directory.")
        os.chmod(self.directory, 0o700)
        self.database = self.directory / "orion_reminders.sqlite3"
        self._delivery_lock = threading.Lock()
        if self.database.is_symlink():
            raise ValueError("Reminder database cannot be a symlink.")
        self._initialize()

    def _connect(self):
        if self.database.is_symlink():
            raise ValueError("Reminder database became a symlink.")
        db = sqlite3.connect(self.database, timeout=5.0)
        db.execute("PRAGMA journal_mode=DELETE")
        db.execute("PRAGMA synchronous=FULL")
        os.chmod(self.database, 0o600)
        return db

    @contextmanager
    def _connection(self):
        """Yield a transactional SQLite connection and always close it."""
        db = self._connect()
        try:
            with db:
                yield db
        finally:
            db.close()

    def _initialize(self):
        with self._connection() as db:
            db.execute("""
                CREATE TABLE IF NOT EXISTS reminders (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    title TEXT NOT NULL,
                    created_at_ms INTEGER NOT NULL,
                    due_at_ms INTEGER NOT NULL,
                    status TEXT NOT NULL CHECK(status IN ('active','notified','cancelled'))
                )
            """)
            db.execute("CREATE INDEX IF NOT EXISTS idx_reminders_due ON reminders(status,due_at_ms)")

    def create(self, title: str, delay_minutes: int, now_ms: int | None = None) -> TermuxReminder:
        clean = " ".join(str(title).split())
        if not clean or len(clean) > 180:
            raise ValueError("Reminder title must contain 1 to 180 characters.")
        if not isinstance(delay_minutes, int) or isinstance(delay_minutes, bool) or not 1 <= delay_minutes <= self.MAX_DELAY_MINUTES:
            raise ValueError("Reminder delay is outside the supported range.")
        now = int(time.time() * 1000) if now_ms is None else int(now_ms)
        if now <= 0:
            raise ValueError("Invalid reminder timestamp.")
        with self._connection() as db:
            count = db.execute("SELECT COUNT(*) FROM reminders WHERE status='active'").fetchone()[0]
            if count >= self.MAX_REMINDERS:
                raise ValueError("Maximum active reminder count reached.")
            cursor = db.execute(
                "INSERT INTO reminders(title,created_at_ms,due_at_ms,status) VALUES(?,?,?,'active')",
                (clean, now, now + delay_minutes * 60_000),
            )
            reminder_id = int(cursor.lastrowid)
        return TermuxReminder(reminder_id, clean, now, now + delay_minutes * 60_000, "active")

    def cancel(self, reminder_id: int) -> bool:
        if not isinstance(reminder_id, int) or isinstance(reminder_id, bool) or reminder_id < 1:
            return False
        with self._connection() as db:
            cursor = db.execute(
                "UPDATE reminders SET status='cancelled' WHERE id=? AND status='active'",
                (reminder_id,),
            )
            return cursor.rowcount == 1

    def list_active(self, limit: int = 100) -> tuple[TermuxReminder, ...]:
        if not 1 <= limit <= 200:
            raise ValueError("Reminder limit out of range.")
        with self._connection() as db:
            rows = db.execute(
                "SELECT id,title,created_at_ms,due_at_ms,status FROM reminders "
                "WHERE status='active' ORDER BY due_at_ms LIMIT ?",
                (limit,),
            ).fetchall()
        return tuple(TermuxReminder(int(a), str(b), int(c), int(d), str(e)) for a,b,c,d,e in rows)

    def due(self, now_ms: int | None = None, limit: int = 10) -> tuple[TermuxReminder, ...]:
        now = int(time.time() * 1000) if now_ms is None else int(now_ms)
        if not 1 <= limit <= 20:
            raise ValueError("Due reminder limit out of range.")
        with self._connection() as db:
            rows = db.execute(
                "SELECT id,title,created_at_ms,due_at_ms,status FROM reminders "
                "WHERE status='active' AND due_at_ms<=? ORDER BY due_at_ms LIMIT ?",
                (now, limit),
            ).fetchall()
        return tuple(TermuxReminder(int(a), str(b), int(c), int(d), str(e)) for a,b,c,d,e in rows)

    def mark_notified(self, reminder_id: int) -> bool:
        with self._connection() as db:
            cursor = db.execute(
                "UPDATE reminders SET status='notified' WHERE id=? AND status='active'",
                (reminder_id,),
            )
            return cursor.rowcount == 1

    def deliver_due(self, now_ms: int | None = None, *, executable_finder=shutil.which,
                    command_runner=subprocess.run) -> tuple[TermuxReminder, ...]:
        with self._delivery_lock:
            return self._deliver_due_locked(now_ms, executable_finder=executable_finder,
                                            command_runner=command_runner)

    def _deliver_due_locked(self, now_ms: int | None, *, executable_finder,
                            command_runner) -> tuple[TermuxReminder, ...]:
        executable = executable_finder("termux-notification")
        if not executable:
            return ()
        delivered = []
        for reminder in self.due(now_ms):
            try:
                command_runner(
                    [executable, "--id", str(reminder.reminder_id), "--title", "ORION",
                     "--content", reminder.title[:180]],
                    capture_output=True, text=True, timeout=5, check=True,
                )
            except Exception:
                continue
            if self.mark_notified(reminder.reminder_id):
                delivered.append(reminder)
        return tuple(delivered)
