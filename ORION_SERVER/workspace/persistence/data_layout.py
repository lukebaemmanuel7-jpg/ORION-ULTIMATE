"""Versioned, non-destructive persistent DATA root for ORION SERVER."""
from __future__ import annotations

import fcntl
import json
import os
import stat
import tempfile
import time
from pathlib import Path

SCHEMA_VERSION = 2
LEGACY_V1_DATA_DIRECTORIES = (
    "memory", "conversations", "knowledge", "documents",
    "backups", "vault", "indexes", "metadata",
)
DATA_DIRECTORIES = (
    "memory", "conversations", "knowledge", "documents",
    "backups", "vault", "indexes", "metadata",
    "tasks", "security", "models", "settings",
)
MANIFEST_NAME = "data_schema.json"
MAX_MANIFEST_BYTES = 16 * 1024


class DataLayoutError(ValueError):
    """The persistent DATA root is unsafe or requires an explicitly approved migration."""


class DataLayout:
    """Creates ORION-owned directories and a version manifest; never clears user data."""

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
            info = path.stat()
            if hasattr(os, "getuid") and info.st_uid != os.getuid():
                raise DataLayoutError(f"Répertoire DATA appartenant à un autre utilisateur : {path.name}")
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

    def _read_manifest(self) -> dict:
        self._reject_link_or_wrong_type(self.manifest, directory=False)
        if not self.manifest.is_file():
            raise DataLayoutError("Manifeste DATA absent.")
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
        created_at_ms = current.get("created_at_ms")
        if isinstance(created_at_ms, bool) or not isinstance(created_at_ms, int) or created_at_ms <= 0:
            raise DataLayoutError("Horodatage du manifeste DATA invalide.")
        return current

    def _read_existing_manifest(self) -> dict | None:
        if not self.manifest.exists() and not self.manifest.is_symlink():
            return None
        current = self._read_manifest()
        version = current["schema_version"]
        if version > SCHEMA_VERSION:
            raise DataLayoutError("Le schéma DATA provient d'une version plus récente.")
        if version < SCHEMA_VERSION:
            raise DataLayoutError("Migration DATA requise; aucune migration automatique.")
        if current.get("directories") != list(DATA_DIRECTORIES):
            raise DataLayoutError("Structure DATA différente du schéma déclaré.")
        return current

    def initialize(self) -> dict:
        self._reject_symlink_components(self.root)
        self._reject_link_or_wrong_type(self.root, directory=True)
        self.root.mkdir(parents=True, exist_ok=True, mode=0o700)
        self._private_directory(self.root)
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

    def migrate_schema(self, *, explicitly_approved: bool = False) -> dict:
        """Explicit additive v1→v2 migration. Never moves, rewrites or deletes user files."""
        if not explicitly_approved:
            raise DataLayoutError("Approbation explicite requise pour la migration DATA.")
        self._reject_symlink_components(self.root)
        self._reject_link_or_wrong_type(self.root, directory=True)
        if not self.root.is_dir():
            raise DataLayoutError("DATA root absent; initialisez-le séparément.")
        self._private_directory(self.root)
        self._reject_link_or_wrong_type(self.metadata, directory=True)
        if not self.metadata.is_dir():
            raise DataLayoutError("Répertoire metadata absent.")
        lock_fd = self._lock()
        try:
            current = self._read_manifest()
            version = current["schema_version"]
            if version == SCHEMA_VERSION:
                if current.get("directories") != list(DATA_DIRECTORIES):
                    raise DataLayoutError("Manifeste DATA v2 incohérent.")
                return self.status()
            if version != 1 or current.get("directories") != list(LEGACY_V1_DATA_DIRECTORIES):
                raise DataLayoutError("Aucune migration DATA explicite prise en charge pour ce schéma.")
            for name in LEGACY_V1_DATA_DIRECTORIES:
                area = self.root / name
                self._reject_link_or_wrong_type(area, directory=True)
                if not area.is_dir():
                    raise DataLayoutError(f"Répertoire DATA v1 absent : {name}")
            for name in DATA_DIRECTORIES:
                area = self.root / name
                self._reject_link_or_wrong_type(area, directory=True)
                self._private_directory(area)
            migrated = dict(current)
            migrated["schema_version"] = SCHEMA_VERSION
            migrated["directories"] = list(DATA_DIRECTORIES)
            migrated["migrated_at_ms"] = int(time.time() * 1000)
            payload = json.dumps(
                migrated, ensure_ascii=False, sort_keys=True, separators=(",", ":")
            ).encode("utf-8")
            self._atomic_write(self.manifest, payload)
        finally:
            fcntl.flock(lock_fd, fcntl.LOCK_UN)
            os.close(lock_fd)

        result = self.status()
        if result["status"] != "ready":
            raise DataLayoutError("La migration DATA approuvée n'a pas passé la vérification.")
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
                if os.name == "posix":
                    root_info = self.root.stat()
                    if (hasattr(os, "getuid") and root_info.st_uid != os.getuid()) or root_info.st_mode & 0o777 != 0o700:
                        raise DataLayoutError("Permissions ou propriétaire du DATA root invalides.")
                self._reject_symlink_components(self.metadata)
                self._reject_link_or_wrong_type(self.metadata, directory=True)
                if not self.metadata.is_dir():
                    state = "not_initialized"
                else:
                    self._reject_link_or_wrong_type(self.manifest, directory=False)
                    if not self.manifest.exists():
                        state = "not_initialized"
                    else:
                        current = self._read_manifest()
                        observed_version = current["schema_version"]
                        if (observed_version != SCHEMA_VERSION or
                                current.get("directories") != list(DATA_DIRECTORIES)):
                            raise DataLayoutError("Manifeste DATA incompatible.")
                        if os.name == "posix":
                            manifest_info = self.manifest.stat()
                            if (hasattr(os, "getuid") and manifest_info.st_uid != os.getuid()) or manifest_info.st_mode & 0o777 != 0o600:
                                raise DataLayoutError("Permissions ou propriétaire du manifeste DATA invalides.")
                        for name in DATA_DIRECTORIES:
                            area = self.root / name
                            self._reject_link_or_wrong_type(area, directory=True)
                            if not area.is_dir():
                                raise DataLayoutError(f"Répertoire DATA absent : {name}")
                            if os.name == "posix":
                                info = area.stat()
                                if (hasattr(os, "getuid") and info.st_uid != os.getuid()) or info.st_mode & 0o777 != 0o700:
                                    raise DataLayoutError(f"Permissions ou propriétaire DATA invalides : {name}")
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
