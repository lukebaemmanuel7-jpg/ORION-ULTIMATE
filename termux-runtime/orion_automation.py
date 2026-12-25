"""Persistent, read-only automation rules for ORION's Termux runtime.

The host application decides when to call run_due(). This module does not create
background processes, cron entries, or Termux jobs by itself.
"""
from __future__ import annotations

from dataclasses import dataclass
from contextlib import contextmanager
from pathlib import Path
from threading import RLock
from typing import Callable
import os
import re
import sqlite3
import time

from orion_skills import SkillCapability, SkillDefinition, SkillRegistry, SkillRisk


@dataclass(frozen=True)
class AutomationRule:
    rule_id: str
    skill_id: str
    interval_minutes: int
    enabled: bool
    created_at_ms: int
    last_run_ms: int | None
    last_result: str


@dataclass(frozen=True)
class AutomationRun:
    rule_id: str
    status: str
    message: str


@dataclass(frozen=True)
class AutomationAuditEvent:
    timestamp_ms: int
    rule_id: str
    skill_id: str
    status: str
    message: str


class TermuxAutomationStore:
    ALLOWED_SKILLS = frozenset({"device.status", "model.status"})
    MAX_RULES = 32
    MIN_INTERVAL = 15
    MAX_INTERVAL = 365 * 24 * 60

    def __init__(self, data_root: str | os.PathLike[str]):
        root = Path(data_root)
        if root.exists() and root.is_symlink():
            raise ValueError("Automation data root cannot be a symlink")
        root.mkdir(parents=True, exist_ok=True, mode=0o700)
        self.directory = root.resolve(strict=True) / "automation"
        if self.directory.exists() and (self.directory.is_symlink() or not self.directory.is_dir()):
            raise ValueError("Unsafe automation directory")
        self.directory.mkdir(mode=0o700, exist_ok=True)
        os.chmod(self.directory, 0o700)
        self.database = self.directory / "orion_automation.sqlite3"
        if self.database.exists() and (self.database.is_symlink() or not self.database.is_file()):
            raise ValueError("Unsafe automation database")
        self._lock = RLock()
        self._initialize()

    def _connect(self):
        if self.database.exists() and self.database.is_symlink():
            raise ValueError("Automation database became a symlink")
        connection = sqlite3.connect(self.database, timeout=5.0)
        connection.execute("PRAGMA journal_mode=DELETE")
        connection.execute("PRAGMA synchronous=FULL")
        os.chmod(self.database, 0o600)
        return connection

    @contextmanager
    def _database(self):
        db = self._connect()
        try:
            yield db
            db.commit()
        except Exception:
            db.rollback()
            raise
        finally:
            db.close()

    def _initialize(self):
        with self._lock, self._database() as db:
            db.execute("""
                CREATE TABLE IF NOT EXISTS routines (
                    id TEXT PRIMARY KEY,
                    skill_id TEXT NOT NULL,
                    interval_minutes INTEGER NOT NULL,
                    enabled INTEGER NOT NULL,
                    created_at_ms INTEGER NOT NULL,
                    last_run_ms INTEGER,
                    last_result TEXT NOT NULL DEFAULT ''
                )
            """)
            db.execute("""
                CREATE TABLE IF NOT EXISTS run_events (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    timestamp_ms INTEGER NOT NULL,
                    rule_id TEXT NOT NULL,
                    skill_id TEXT NOT NULL,
                    status TEXT NOT NULL,
                    message TEXT NOT NULL
                )
            """)

    def create(self, skill_id: str, interval_minutes: int, now_ms: int | None = None) -> AutomationRule:
        if skill_id not in self.ALLOWED_SKILLS:
            raise ValueError("Only read-only status skills may be scheduled")
        if not isinstance(interval_minutes, int) or not self.MIN_INTERVAL <= interval_minutes <= self.MAX_INTERVAL:
            raise ValueError("Interval must be between 15 minutes and one year")
        if now_ms is not None and (
            isinstance(now_ms, bool) or not isinstance(now_ms, int) or now_ms <= 0
        ):
            raise ValueError("Invalid creation time")
        now = int(time.time() * 1000) if now_ms is None else now_ms
        rule_id = os.urandom(16).hex()
        with self._lock, self._database() as db:
            count = db.execute("SELECT COUNT(*) FROM routines").fetchone()[0]
            if count >= self.MAX_RULES:
                raise ValueError("Maximum routine count reached")
            db.execute(
                "INSERT INTO routines(id,skill_id,interval_minutes,enabled,created_at_ms) VALUES(?,?,?,?,?)",
                (rule_id, skill_id, interval_minutes, 1, now),
            )
        return self.get(rule_id)

    def get(self, rule_id: str) -> AutomationRule | None:
        with self._lock, self._database() as db:
            row = db.execute(
                "SELECT id,skill_id,interval_minutes,enabled,created_at_ms,last_run_ms,last_result FROM routines WHERE id=?",
                (rule_id,),
            ).fetchone()
        return self._from_row(row) if row else None

    def all(self) -> tuple[AutomationRule, ...]:
        with self._lock, self._database() as db:
            rows = db.execute(
                "SELECT id,skill_id,interval_minutes,enabled,created_at_ms,last_run_ms,last_result FROM routines ORDER BY created_at_ms"
            ).fetchall()
        return tuple(self._from_row(row) for row in rows)

    def set_enabled(self, rule_id: str, enabled: bool) -> bool:
        if not isinstance(enabled, bool):
            raise ValueError("Enabled must be a boolean")
        with self._lock, self._database() as db:
            cursor = db.execute("UPDATE routines SET enabled=? WHERE id=?", (1 if enabled else 0, rule_id))
            return cursor.rowcount == 1

    def delete(self, rule_id: str) -> bool:
        with self._lock, self._database() as db:
            cursor = db.execute("DELETE FROM routines WHERE id=?", (rule_id,))
            return cursor.rowcount == 1

    def history(self, limit: int = 100) -> tuple[AutomationAuditEvent, ...]:
        if not 1 <= limit <= 500:
            raise ValueError("History limit out of range")
        with self._lock, self._database() as db:
            rows = db.execute(
                "SELECT timestamp_ms,rule_id,skill_id,status,message FROM run_events ORDER BY id DESC LIMIT ?",
                (limit,),
            ).fetchall()
        events = []
        for row in rows:
            event = AutomationAuditEvent(int(row[0]), str(row[1]), str(row[2]), str(row[3]), str(row[4])[:500])
            if (event.timestamp_ms <= 0 or not re.fullmatch(r"[a-f0-9]{32}", event.rule_id)
                    or event.skill_id not in self.ALLOWED_SKILLS
                    or event.status not in {"completed", "failed", "blocked", "skipped"}):
                raise ValueError("Invalid persisted automation history event")
            events.append(event)
        return tuple(events)

    def export_history_jsonl(self, limit: int = 500) -> str:
        import json
        return "".join(json.dumps({
            "timestamp_ms": event.timestamp_ms, "rule_id": event.rule_id,
            "skill_id": event.skill_id, "status": event.status, "message": event.message,
        }, ensure_ascii=False, sort_keys=True) + "\n" for event in self.history(limit))

    def run_due(
        self,
        registry: SkillRegistry,
        executor: Callable[[SkillDefinition, dict[str, str]], str],
        permission_check: Callable[[object], bool],
        now_ms: int | None = None,
        limit: int = 8,
    ) -> tuple[AutomationRun, ...]:
        if now_ms is not None and (
            isinstance(now_ms, bool) or not isinstance(now_ms, int) or now_ms <= 0
        ):
            raise ValueError("Invalid run timestamp")
        now = int(time.time() * 1000) if now_ms is None else now_ms
        if isinstance(limit, bool) or not isinstance(limit, int) or limit < 1 or limit > 8:
            raise ValueError("Run limit must be between 1 and 8")
        claimed: list[AutomationRule] = []
        # Claim due rules transactionally before execution: process crashes cannot replay a run.
        with self._lock, self._database() as db:
            db.execute("BEGIN IMMEDIATE")
            rows = db.execute(
                "SELECT id,skill_id,interval_minutes,enabled,created_at_ms,last_run_ms,last_result FROM routines WHERE enabled=1 ORDER BY created_at_ms LIMIT ?",
                (self.MAX_RULES,),
            ).fetchall()
            for row in rows:
                rule = self._from_row(row)
                anchor = max(rule.created_at_ms, rule.last_run_ms or rule.created_at_ms)
                due = (
                    rule.skill_id in self.ALLOWED_SKILLS
                    and self.MIN_INTERVAL <= rule.interval_minutes <= self.MAX_INTERVAL
                    and rule.created_at_ms <= now
                    and now - anchor >= rule.interval_minutes * 60_000
                )
                if not due or len(claimed) >= limit:
                    continue
                db.execute(
                    "UPDATE routines SET last_run_ms=?,last_result=? WHERE id=?",
                    (now, "Exécution démarrée", rule.rule_id),
                )
                claimed.append(rule)

        results: list[AutomationRun] = []
        for rule in claimed:
            skill = registry.get(rule.skill_id)
            expected_capability = {
                "device.status": SkillCapability.DEVICE_STATUS,
                "model.status": SkillCapability.MODEL_STATUS,
            }.get(rule.skill_id)
            if (skill is None or skill.risk != SkillRisk.READ_ONLY or
                    expected_capability is None or skill.capability != expected_capability):
                status, message = "skipped", "Skill unavailable or capability mismatch"
            else:
                try:
                    granted = permission_check(skill.capability) is True
                except Exception:
                    granted = False
                if not granted:
                    status, message = "blocked", "Permission unavailable"
                else:
                    try:
                        status, message = "completed", str(executor(skill, {}))[:500]
                    except Exception:
                        status, message = "failed", "Automation execution failed"
            with self._lock, self._database() as db:
                db.execute(
                    "UPDATE routines SET last_result=? WHERE id=?",
                    (f"{status}: {message}"[:500], rule.rule_id),
                )
                db.execute(
                    "INSERT INTO run_events(timestamp_ms,rule_id,skill_id,status,message) VALUES(?,?,?,?,?)",
                    (now, rule.rule_id, rule.skill_id, status, str(message)[:500]),
                )
                db.execute("DELETE FROM run_events WHERE timestamp_ms < ?", (now - 180 * 24 * 60 * 60 * 1000,))
                db.execute("DELETE FROM run_events WHERE id NOT IN (SELECT id FROM run_events ORDER BY id DESC LIMIT 5000)")
            results.append(AutomationRun(rule.rule_id, status, message))
        return tuple(results)

    @staticmethod
    def _from_row(row) -> AutomationRule:
        rule = AutomationRule(
            rule_id=str(row[0]), skill_id=str(row[1]), interval_minutes=int(row[2]),
            enabled=bool(row[3]), created_at_ms=int(row[4]),
            last_run_ms=None if row[5] is None else int(row[5]),
            last_result=str(row[6] or "")[:500],
        )
        if (not re.fullmatch(r"[a-f0-9]{32}", rule.rule_id)
                or rule.skill_id not in TermuxAutomationStore.ALLOWED_SKILLS
                or not TermuxAutomationStore.MIN_INTERVAL <= rule.interval_minutes <= TermuxAutomationStore.MAX_INTERVAL
                or rule.created_at_ms <= 0
                or (rule.last_run_ms is not None and rule.last_run_ms < rule.created_at_ms)):
            raise ValueError("Invalid persisted automation rule")
        return rule
