"""Persistent, signed configuration and privacy-minimized audit for built-in ORION skills."""
from __future__ import annotations

from dataclasses import dataclass
from contextlib import contextmanager
from pathlib import Path
from threading import RLock
from typing import Mapping
import base64
import hashlib
import hmac
import json
import os
import re
import secrets
import sqlite3
import time

from orion_skills import SkillCapability, SkillDefinition, SkillRegistry, builtin_skills
from orion_voice import normalize
from orion_voice import normalize


@dataclass(frozen=True)
class SkillAuditEvent:
    event_id: int
    timestamp_ms: int
    skill_id: str
    capability: str
    risk: str
    status: str
    duration_ms: int
    argument_names: tuple[str, ...]


class SkillConfigurationStore:
    """Stores only built-in skill toggles/triggers and explicit grants; never stores code."""

    VERSION = 1
    MAX_FILE_BYTES = 128 * 1024
    MAX_AUDIT_ROWS = 5000
    AUDIT_RETENTION_MS = 180 * 24 * 60 * 60 * 1000
    PBKDF2_ROUNDS = 310_000

    def __init__(self, data_root: str | os.PathLike[str]):
        root = Path(data_root)
        if root.exists() and root.is_symlink():
            raise ValueError("Skill data root cannot be a symlink")
        root.mkdir(parents=True, exist_ok=True, mode=0o700)
        self.directory = root.resolve(strict=True) / "skills"
        if self.directory.exists() and (self.directory.is_symlink() or not self.directory.is_dir()):
            raise ValueError("Unsafe skills directory")
        self.directory.mkdir(mode=0o700, exist_ok=True)
        os.chmod(self.directory, 0o700)
        self.config_file = self.directory / "skill-settings.json"
        self.audit_file = self.directory / "skill-audit.sqlite3"
        for path in (self.config_file, self.audit_file):
            if path.exists() and (path.is_symlink() or not path.is_file()):
                raise ValueError("Unsafe skill data file")
        self._lock = RLock()
        self._ensure_config()
        self._ensure_audit()

    @staticmethod
    def _canonical(value: object) -> bytes:
        return json.dumps(value, ensure_ascii=False, sort_keys=True, separators=(",", ":")).encode("utf-8")

    def _ensure_config(self) -> None:
        if not self.config_file.exists():
            self._write({"version": self.VERSION, "skills": {}, "grants": {}})
        else:
            self._read()

    def _read(self) -> dict:
        if self.config_file.is_symlink() or not self.config_file.is_file():
            raise ValueError("Unsafe skill configuration")
        if self.config_file.stat().st_size > self.MAX_FILE_BYTES:
            raise ValueError("Skill configuration too large")
        raw = self.config_file.read_bytes()
        value = json.loads(raw.decode("utf-8"))
        self._validate(value)
        return value

    def _validate(self, value: object) -> None:
        if not isinstance(value, dict) or set(value) != {"version", "skills", "grants"}:
            raise ValueError("Invalid skill configuration schema")
        if value["version"] != self.VERSION or not isinstance(value["skills"], dict) or not isinstance(value["grants"], dict):
            raise ValueError("Unsupported skill configuration")
        builtin = builtin_skills()
        if len(value["skills"]) > len(builtin._skills) or len(value["grants"]) > len(builtin._skills):
            raise ValueError("Too many configured skills")
        for skill_id, settings in value["skills"].items():
            if skill_id not in builtin._skills or not isinstance(settings, dict) or set(settings) != {"enabled", "triggers"}:
                raise ValueError("Unknown or malformed skill settings")
            triggers = settings["triggers"]
            if not isinstance(settings["enabled"], bool) or not isinstance(triggers, list) or not 1 <= len(triggers) <= 24:
                raise ValueError("Invalid skill settings")
            if any(not isinstance(t, str) or not t.strip() or len(t) > 100 for t in triggers):
                raise ValueError("Invalid skill trigger")
            if len({normalize(t) for t in triggers}) != len(triggers):
                raise ValueError("Duplicate normalized skill triggers")
            normalized = [normalize(" ".join(t.strip().split())) for t in triggers]
            if len(normalized) != len(set(normalized)):
                raise ValueError("Duplicate normalized skill triggers")
        for skill_id, granted in value["grants"].items():
            if skill_id not in builtin._skills or not isinstance(granted, bool):
                raise ValueError("Invalid skill permission grant")

    def _write(self, value: dict) -> None:
        self._validate(value)
        raw = self._canonical(value)
        if len(raw) > self.MAX_FILE_BYTES:
            raise ValueError("Skill configuration too large")
        temp = self.config_file.with_name(self.config_file.name + "." + secrets.token_hex(6) + ".tmp")
        fd = os.open(temp, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
        try:
            with os.fdopen(fd, "wb") as stream:
                stream.write(raw)
                stream.flush()
                os.fsync(stream.fileno())
            os.replace(temp, self.config_file)
            os.chmod(self.config_file, 0o600)
            dir_fd = os.open(self.directory, os.O_RDONLY)
            try:
                os.fsync(dir_fd)
            finally:
                os.close(dir_fd)
        finally:
            if temp.exists():
                temp.unlink()

    def settings(self) -> dict:
        with self._lock:
            return json.loads(json.dumps(self._read()))

    def set_enabled(self, skill_id: str, enabled: bool) -> None:
        if skill_id not in builtin_skills()._skills or not isinstance(enabled, bool):
            raise ValueError("Unknown skill or invalid enabled state")
        with self._lock:
            value = self._read()
            entry = value["skills"].get(skill_id, {"enabled": True, "triggers": list(builtin_skills()._skills[skill_id].triggers)})
            entry["enabled"] = enabled
            value["skills"][skill_id] = entry
            self._write(value)

    def set_triggers(self, skill_id: str, triggers: list[str]) -> None:
        if skill_id not in builtin_skills()._skills or not isinstance(triggers, list) or not 1 <= len(triggers) <= 24:
            raise ValueError("Unknown skill or invalid trigger list")
        cleaned = []
        for trigger in triggers:
            if not isinstance(trigger, str):
                raise ValueError("Triggers must be text")
            item = " ".join(trigger.strip().split())
            if not item or len(item) > 100:
                raise ValueError("Trigger length out of range")
            cleaned.append(item)
        if len({normalize(item) for item in cleaned}) != len(cleaned):
            raise ValueError("Duplicate triggers")
        with self._lock:
            value = self._read()
            entry = value["skills"].get(skill_id, {"enabled": True, "triggers": list(builtin_skills()._skills[skill_id].triggers)})
            entry["triggers"] = cleaned
            value["skills"][skill_id] = entry
            self._write(value)

    def grant(self, skill_id: str) -> None:
        if skill_id not in builtin_skills()._skills:
            raise ValueError("Unknown skill")
        with self._lock:
            value = self._read()
            value["grants"][skill_id] = True
            self._write(value)

    def revoke(self, skill_id: str) -> None:
        if skill_id not in builtin_skills()._skills:
            raise ValueError("Unknown skill")
        with self._lock:
            value = self._read()
            value["grants"][skill_id] = False
            self._write(value)

    def is_granted(self, skill_id: str) -> bool:
        with self._lock:
            return self._read()["grants"].get(skill_id, False) is True

    def registry(self) -> SkillRegistry:
        value = self.settings()
        definitions = []
        for base in builtin_skills()._skills.values():
            settings = value["skills"].get(base.skill_id, {})
            definitions.append(SkillDefinition(
                skill_id=base.skill_id,
                name=base.name,
                triggers=tuple(settings.get("triggers", base.triggers)),
                capability=base.capability,
                risk=base.risk,
                enabled=settings.get("enabled", True) and base.enabled,
            ))
        return SkillRegistry(definitions)

    def export_signed(self, passphrase: str) -> str:
        if not isinstance(passphrase, str) or len(passphrase) < 12 or len(passphrase) > 256:
            raise ValueError("Use a passphrase between 12 and 256 characters")
        payload = self.settings()
        salt = secrets.token_bytes(16)
        canonical_payload = self._canonical(payload)
        key = bytearray(hashlib.pbkdf2_hmac("sha256", passphrase.encode("utf-8"), salt, self.PBKDF2_ROUNDS, dklen=32))
        try:
            signature = hmac.new(key, canonical_payload, hashlib.sha256).digest()
        finally:
            key[:] = b"\x00" * len(key)
        bundle = {
            "format": "orion-skill-config",
            "version": self.VERSION,
            "kdf": "PBKDF2-HMAC-SHA256",
            "rounds": self.PBKDF2_ROUNDS,
            "salt": base64.b64encode(salt).decode("ascii"),
            "payload": base64.b64encode(canonical_payload).decode("ascii"),
            "signature": base64.b64encode(signature).decode("ascii"),
        }
        return json.dumps(bundle, sort_keys=True, separators=(",", ":"))

    def import_signed(self, bundle_text: str, passphrase: str) -> None:
        if not isinstance(bundle_text, str) or len(bundle_text) > 256 * 1024:
            raise ValueError("Invalid bundle size")
        if not isinstance(passphrase, str) or len(passphrase) < 12 or len(passphrase) > 256:
            raise ValueError("Invalid passphrase")
        bundle = json.loads(bundle_text)
        if not isinstance(bundle, dict) or set(bundle) != {"format", "version", "kdf", "rounds", "salt", "payload", "signature"}:
            raise ValueError("Invalid signed bundle")
        if (bundle["format"] != "orion-skill-config" or bundle["version"] != self.VERSION
                or bundle["kdf"] != "PBKDF2-HMAC-SHA256" or bundle["rounds"] != self.PBKDF2_ROUNDS):
            raise ValueError("Unsupported signed bundle")
        salt = base64.b64decode(bundle["salt"], validate=True)
        payload_bytes = base64.b64decode(bundle["payload"], validate=True)
        signature = base64.b64decode(bundle["signature"], validate=True)
        if len(salt) != 16 or len(payload_bytes) > self.MAX_FILE_BYTES or len(signature) != 32:
            raise ValueError("Invalid signed bundle fields")
        key = bytearray(hashlib.pbkdf2_hmac("sha256", passphrase.encode("utf-8"), salt, self.PBKDF2_ROUNDS, dklen=32))
        try:
            expected = hmac.new(key, payload_bytes, hashlib.sha256).digest()
        finally:
            key[:] = b"\x00" * len(key)
        if not hmac.compare_digest(expected, signature):
            raise ValueError("Signature verification failed")
        payload = json.loads(payload_bytes.decode("utf-8"))
        self._validate(payload)
        if not hmac.compare_digest(self._canonical(payload), payload_bytes):
            raise ValueError("Non-canonical configuration payload")
        with self._lock:
            self._write(payload)

    def _connect_audit(self):
        if self.audit_file.is_symlink():
            raise ValueError("Audit database cannot be a symlink")
        db = sqlite3.connect(self.audit_file, timeout=5.0)
        db.execute("PRAGMA journal_mode=DELETE")
        db.execute("PRAGMA synchronous=FULL")
        os.chmod(self.audit_file, 0o600)
        return db

    @contextmanager
    def _audit_db(self):
        db = self._connect_audit()
        try:
            with db:
                yield db
        finally:
            db.close()

    def _ensure_audit(self):
        with self._audit_db() as db:
            db.execute("""CREATE TABLE IF NOT EXISTS events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp_ms INTEGER NOT NULL,
                skill_id TEXT NOT NULL,
                capability TEXT NOT NULL,
                risk TEXT NOT NULL,
                status TEXT NOT NULL,
                duration_ms INTEGER NOT NULL,
                argument_names TEXT NOT NULL
            )""")

    def record(self, skill: SkillDefinition, status: str, duration_ms: int, arguments: Mapping[str, str] | None = None) -> None:
        if status not in {"completed", "failed", "rejected", "confirmation_required", "cancelled", "expired"}:
            status = "failed"
        names = sorted(k for k in (arguments or {}) if isinstance(k, str) and re.fullmatch(r"[a-z][a-z0-9_]{0,39}", k))
        with self._lock, self._audit_db() as db:
            db.execute(
                "INSERT INTO events(timestamp_ms,skill_id,capability,risk,status,duration_ms,argument_names) VALUES(?,?,?,?,?,?,?)",
                (int(time.time() * 1000), skill.skill_id, skill.capability.value, skill.risk.value,
                 status, max(0, min(int(duration_ms), 86_400_000)), json.dumps(names)),
            )
            cutoff = int(time.time() * 1000) - self.AUDIT_RETENTION_MS
            db.execute("DELETE FROM events WHERE timestamp_ms < ?", (cutoff,))
            db.execute("DELETE FROM events WHERE id NOT IN (SELECT id FROM events ORDER BY id DESC LIMIT ?)", (self.MAX_AUDIT_ROWS,))

    def history(self, limit: int = 100) -> tuple[SkillAuditEvent, ...]:
        if not 1 <= limit <= 500:
            raise ValueError("History limit out of range")
        with self._lock, self._audit_db() as db:
            rows = db.execute(
                "SELECT id,timestamp_ms,skill_id,capability,risk,status,duration_ms,argument_names FROM events ORDER BY id DESC LIMIT ?",
                (limit,),
            ).fetchall()
        return tuple(SkillAuditEvent(int(r[0]), int(r[1]), str(r[2]), str(r[3]), str(r[4]), str(r[5]),
                                     int(r[6]), tuple(json.loads(r[7]))) for r in rows)

    def export_history_jsonl(self, limit: int = 500) -> str:
        return "".join(json.dumps({
            "id": e.event_id, "timestamp_ms": e.timestamp_ms, "skill_id": e.skill_id,
            "capability": e.capability, "risk": e.risk, "status": e.status,
            "duration_ms": e.duration_ms, "argument_names": list(e.argument_names),
        }, ensure_ascii=False, sort_keys=True) + "\n" for e in self.history(limit))
