"""Versioned, non-destructive persistent DATA root for ORION SERVER."""
from __future__ import annotations

import fcntl
import json
import os
import secrets
import stat
import tempfile
import time
from pathlib import Path

SCHEMA_VERSION = 1
DATA_DIRECTORIES = (
    "memory",
    "conversations",
    "knowledge",
    "documents",
    "backups",
    "vault",
    "indexes",
    "metadata",
)
MANIFEST_NAME = "data_schema.json"
MAX_MANIFEST_BYTES = 16 * 1024


class DataLayoutError(ValueError):
    """The persistent DATA root is unsafe or requires an unsupported migration."""


class DataLayout:
    """Creates only ORION-owned directories and a version manifest; never clears data."""

    def __init__(self, root: str | Path):
        self.root = Path(root).expanduser().absolute()
        self.metadata = self.root / "metadata"
        self.manifest = self.metadata / MANIFEST_NAME
        self.lock_path = self.metadata / ".layout.lock"

    @staticmethod
    def _reject_link_or_wrong_type(path: Path, *, directory: bool) -> None:
        if path.is_symlink():
            raise DataLayoutError(f"Chemin DATA symbolique refusé : {path.name}")
        if path.exists() and (not path.is_dir() if directory else not path.is_file()):
            raise DataLayoutError(f"Type de chemin DATA invalide : {path.name}")

    @staticmethod
    def _private_directory(path: Path) -> None:
        path.mkdir(mode=0o700, parents=False, exist_ok=True)
        if path.is_symlink() or not path.is_dir():
            raise DataLayoutError(f"Répertoire DATA non sûr : {path.name}")
        if os.name == "posix":
            os.chmod(path, 0o700)

    def _lock(self):
        flags = os.O_CREAT | os.O_RDWR | getattr(os, "O_NOFOLLOW", 0)
        fd = os.open(self.lock_path, flags, 0o600)
        info = os.fstat(fd)
        if not stat.S_ISREG(info.st_mode):
            os.close(fd)
            raise DataLayoutError("Verrou DATA non régulier.")
        if os.name == "posix":
            os.fchmod(fd, 0o600)
        fcntl.flock(fd, fcntl.LOCK_EX)
        return fd

    @staticmethod
    def _atomic_write(path: Path, payload: bytes) -> None:
        fd, temporary = tempfile.mkstemp(prefix=".orion-schema-", suffix=".tmp", dir=path.parent)
        try:
            if os.name == "posix":
                os.fchmod(fd, 0o600)
            with os.fdopen(fd, "wb") as stream:
                stream.write(payload)
                stream.flush()
                os.fsync(stream.fileno())
            os.replace(temporary, path)
            if os.name == "posix":
                directory_fd = os.open(path.parent, os.O_RDONLY)
                try:
                    os.fsync(directory_fd)
                finally:
                    os.close(directory_fd)
        finally:
            if os.path.exists(temporary):
                os.unlink(temporary)

    def initialize(self) -> dict:
        self._reject_link_or_wrong_type(self.root, directory=True)
        self.root.mkdir(parents=True, exist_ok=True, mode=0o700)
        self._private_directory(self.root)
        for name in DATA_DIRECTORIES:
            path = self.root / name
            self._reject_link_or_wrong_type(path, directory=True)
            self._private_directory(path)

        lock_fd = self._lock()
        try:
            self._reject_link_or_wrong_type(self.manifest, directory=False)
            if self.manifest.exists():
                if self.manifest.stat().st_size > MAX_MANIFEST_BYTES:
                    raise DataLayoutError("Manifeste DATA trop volumineux.")
                try:
                    current = json.loads(self.manifest.read_text(encoding="utf-8"))
                except (OSError, UnicodeDecodeError, json.JSONDecodeError):
                    raise DataLayoutError("Manifeste DATA illisible; aucune modification effectuée.") from None
                version = current.get("schema_version") if isinstance(current, dict) else None
                if isinstance(version, bool) or not isinstance(version, int):
                    raise DataLayoutError("Version de schéma DATA invalide.")
                if version > SCHEMA_VERSION:
                    raise DataLayoutError("Le schéma DATA provient d'une version plus récente.")
                if version < SCHEMA_VERSION:
                    raise DataLayoutError("Migration DATA requise; aucune migration automatique destructive.")
                if current.get("directories") != list(DATA_DIRECTORIES):
                    raise DataLayoutError("Structure DATA différente du schéma déclaré.")
            else:
                manifest = {
                    "format": "ORION-SERVER-DATA",
                    "schema_version": SCHEMA_VERSION,
                    "created_at_ms": int(time.time() * 1000),
                    "directories": list(DATA_DIRECTORIES),
                }
                payload = json.dumps(manifest, ensure_ascii=False, sort_keys=True, separators=(",", ":")).encode("utf-8")
                self._atomic_write(self.manifest, payload)
        finally:
            fcntl.flock(lock_fd, fcntl.LOCK_UN)
            os.close(lock_fd)

        return self.status()

    def status(self) -> dict:
        ready = (
            self.root.is_dir()
            and not self.root.is_symlink()
            and self.manifest.is_file()
            and not self.manifest.is_symlink()
        )
        return {
            "id": "data.fabric",
            "status": "ready" if ready else "not_initialized",
            "schema_version": SCHEMA_VERSION if ready else None,
            "areas": list(DATA_DIRECTORIES),
            "destructive_migrations": False,
        }
