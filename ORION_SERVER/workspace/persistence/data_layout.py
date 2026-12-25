"""Versioned, non-destructive persistent DATA root for ORION SERVER."""
from __future__ import annotations

import fcntl
import json
import os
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
        self.root = Path(os.path.abspath(Path(root).expanduser()))
        self.metadata = self.root / "metadata"
        self.manifest = self.metadata / MANIFEST_NAME
        self.lock_path = self.metadata / ".layout.lock"

    @staticmethod
    def _reject_symlink_components(path: Path) -> None:
        absolute = Path(os.path.abspath(path))
        current = Path(absolute.anchor)
        for part in absolute.parts[1:]:
            current = current / part
            if current.is_symlink():
                raise DataLayoutError(f"Composant DATA symbolique refusé : {current}")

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

    def _lock(self) -> int:
        self._reject_link_or_wrong_type(self.metadata, directory=True)
        flags = os.O_CREAT | os.O_RDWR | getattr(os, "O_NOFOLLOW", 0)
        fd = os.open(self.lock_path, flags, 0o600)
        info = os.fstat(fd)
        if not stat.S_ISREG(info.st_mode):
            os.close(fd)
            raise DataLayoutError("Verrou DATA non régulier.")
        if hasattr(os, "getuid") and info.st_uid != os.getuid():
            os.close(fd)
            raise DataLayoutError("Verrou DATA appartenant à un autre utilisateur.")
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

    def _read_existing_manifest(self) -> dict | None:
        self._reject_link_or_wrong_type(self.manifest, directory=False)
        if not self.manifest.exists():
            return None
        if self.manifest.stat().st_size > MAX_MANIFEST_BYTES:
            raise DataLayoutError("Manifeste DATA trop volumineux.")
        try:
            current = json.loads(self.manifest.read_text(encoding="utf-8"))
        except (OSError, UnicodeDecodeError, json.JSONDecodeError):
            raise DataLayoutError("Manifeste DATA illisible; aucune modification effectuée.") from None
        if not isinstance(current, dict) or current.get("format") != "ORION-SERVER-DATA":
            raise DataLayoutError("Format du manifeste DATA invalide.")
        version = current.get("schema_version")
        if isinstance(version, bool) or not isinstance(version, int):
            raise DataLayoutError("Version de schéma DATA invalide.")
        if version > SCHEMA_VERSION:
            raise DataLayoutError("Le schéma DATA provient d'une version plus récente.")
        if version < SCHEMA_VERSION:
            raise DataLayoutError("Migration DATA requise; aucune migration automatique destructive.")
        if current.get("directories") != list(DATA_DIRECTORIES):
            raise DataLayoutError("Structure DATA différente du schéma déclaré.")
        created_at_ms = current.get("created_at_ms")
        if isinstance(created_at_ms, bool) or not isinstance(created_at_ms, int) or created_at_ms <= 0:
            raise DataLayoutError("Horodatage du manifeste DATA invalide.")
        return current

    def initialize(self) -> dict:
        self._reject_symlink_components(self.root)
        self._reject_link_or_wrong_type(self.root, directory=True)
        self.root.mkdir(parents=True, exist_ok=True, mode=0o700)
        self._private_directory(self.root)

        # metadata is the lock location. No other DATA area is created before
        # an existing manifest has been validated, so rejected migrations do
        # not partially mutate an older layout.
        self._reject_link_or_wrong_type(self.metadata, directory=True)
        self._private_directory(self.metadata)
        lock_fd = self._lock()
        try:
            current = self._read_existing_manifest()
            for name in DATA_DIRECTORIES:
                path = self.root / name
                self._reject_link_or_wrong_type(path, directory=True)
                self._private_directory(path)
            if current is None:
                manifest = {
                    "format": "ORION-SERVER-DATA",
                    "schema_version": SCHEMA_VERSION,
                    "created_at_ms": int(time.time() * 1000),
                    "directories": list(DATA_DIRECTORIES),
                }
                payload = json.dumps(
                    manifest, ensure_ascii=False, sort_keys=True, separators=(",", ":")
                ).encode("utf-8")
                self._atomic_write(self.manifest, payload)
        finally:
            fcntl.flock(lock_fd, fcntl.LOCK_UN)
            os.close(lock_fd)

        result = self.status()
        if result["status"] != "ready":
            raise DataLayoutError("Le DATA root n'a pas passé la vérification après initialisation.")
        return result

    def status(self) -> dict:
        observed_version = None
        try:
            self._reject_symlink_components(self.root)
            if not self.root.exists():
                state = "not_initialized"
            elif self.root.is_symlink() or not self.root.is_dir():
                state = "degraded"
            else:
                self._reject_symlink_components(self.metadata)
                self._reject_link_or_wrong_type(self.metadata, directory=True)
                if not self.metadata.is_dir():
                    state = "not_initialized"
                else:
                    self._reject_link_or_wrong_type(self.manifest, directory=False)
                    if not self.manifest.exists():
                        state = "not_initialized"
                    else:
                        if self.manifest.stat().st_size > MAX_MANIFEST_BYTES:
                            raise DataLayoutError("Manifeste DATA trop volumineux.")
                        current = json.loads(self.manifest.read_text(encoding="utf-8"))
                        if not isinstance(current, dict):
                            raise DataLayoutError("Manifeste DATA invalide.")
                        observed_version = current.get("schema_version")
                        if (
                            isinstance(observed_version, bool)
                            or not isinstance(observed_version, int)
                            or current.get("format") != "ORION-SERVER-DATA"
                            or observed_version != SCHEMA_VERSION
                            or current.get("directories") != list(DATA_DIRECTORIES)
                        ):
                            raise DataLayoutError("Manifeste DATA incompatible.")
                        created_at_ms = current.get("created_at_ms")
                        if (
                            isinstance(created_at_ms, bool)
                            or not isinstance(created_at_ms, int)
                            or created_at_ms <= 0
                        ):
                            raise DataLayoutError("Horodatage du manifeste DATA invalide.")
                        if os.name == "posix" and self.manifest.stat().st_mode & 0o077:
                            raise DataLayoutError("Permissions du manifeste DATA trop ouvertes.")
                        for name in DATA_DIRECTORIES:
                            area = self.root / name
                            self._reject_link_or_wrong_type(area, directory=True)
                            if not area.is_dir():
                                raise DataLayoutError(f"Répertoire DATA absent : {name}")
                            if os.name == "posix" and area.stat().st_mode & 0o077:
                                raise DataLayoutError(f"Permissions DATA trop ouvertes : {name}")
                        state = "ready"
        except (OSError, ValueError, TypeError, json.JSONDecodeError):
            state = "degraded"

        return {
            "id": "data.fabric",
            "status": state,
            "schema_version": observed_version if state == "ready" else None,
            "areas": list(DATA_DIRECTORIES),
            "destructive_migrations": False,
        }
