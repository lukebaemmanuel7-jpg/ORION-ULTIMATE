"""Termux software key provider with explicit key-purpose separation.

Keys live only in the Termux app-private home with owner-only permissions.
This is filesystem protection, NOT hardware-backed protection and NOT
application-level encryption at rest. Signing private keys are deliberately
not provided by this class; use a platform signing provider with an explicit
security classification. Existing files are never repaired or regenerated.
"""
from __future__ import annotations

import errno
import os
import secrets
import stat
from pathlib import Path
from typing import Literal

KEY_BYTES = 32
_FILE_MODE = 0o600
_DIR_MODE_MASK = 0o077
KeyPurpose = Literal["integrity", "encryption"]


class TermuxSoftwareKeyProvider:
    """Persistent 256-bit software keys, isolated by purpose and key version.

    The caller must keep the directory inside Termux's private HOME. Encryption
    keys are returned to the caller and therefore are exportable in process
    memory; this provider makes no non-exportability claim.
    """

    def __init__(self, private_directory: str | Path):
        self.directory = Path(private_directory).expanduser()

    def get_key(
        self,
        purpose: KeyPurpose,
        *,
        key_id: str = "default",
        version: int = 1,
    ) -> bytes:
        if purpose not in ("integrity", "encryption"):
            raise ValueError("Termux software provider does not support signing keys.")
        if not isinstance(key_id, str) or not key_id or len(key_id) > 64:
            raise ValueError("Identifiant de clé invalide.")
        if any(ch not in "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789._-" for ch in key_id):
            raise ValueError("Identifiant de clé invalide.")
        if isinstance(version, bool) or not isinstance(version, int) or version < 1:
            raise ValueError("Version de clé invalide.")
        self._validate_directory()
        path = self.directory / f"{purpose}-{key_id}-v{version}.key"
        return self._load_or_create(path)

    def _validate_directory(self) -> None:
        try:
            info = self.directory.lstat()
        except FileNotFoundError as exc:
            raise RuntimeError("Répertoire privé Termux absent.") from exc
        if stat.S_ISLNK(info.st_mode) or not stat.S_ISDIR(info.st_mode):
            raise RuntimeError("Le répertoire de clés doit être un dossier réel, sans lien symbolique.")
        if hasattr(os, "getuid") and info.st_uid != os.getuid():
            raise RuntimeError("Le répertoire de clés n'appartient pas à l'utilisateur courant.")
        if stat.S_IMODE(info.st_mode) & _DIR_MODE_MASK:
            raise RuntimeError("Le répertoire de clés doit être privé (mode 0700 recommandé).")

    def _load_or_create(self, path: Path) -> bytes:
        try:
            return self._read_existing(path)
        except FileNotFoundError:
            return self._create_or_read_race_winner(path)

    def _read_existing(self, path: Path) -> bytes:
        flags = os.O_RDONLY
        flags |= getattr(os, "O_NOFOLLOW", 0)
        flags |= getattr(os, "O_CLOEXEC", 0)
        try:
            fd = os.open(path, flags)
        except OSError as exc:
            if exc.errno == errno.ELOOP:
                raise RuntimeError("Un fichier de clé ne peut pas être un lien symbolique.") from exc
            raise
        try:
            info = os.fstat(fd)
            if not stat.S_ISREG(info.st_mode):
                raise RuntimeError("Le fichier de clé doit être régulier.")
            if hasattr(os, "getuid") and info.st_uid != os.getuid():
                raise RuntimeError("Le fichier de clé appartient à un autre utilisateur.")
            if stat.S_IMODE(info.st_mode) != _FILE_MODE:
                raise RuntimeError("Le fichier de clé doit avoir le mode 0600.")
            value = os.read(fd, KEY_BYTES + 1)
            if len(value) != KEY_BYTES:
                raise RuntimeError("Le fichier de clé doit contenir exactement 32 octets.")
            return value
        finally:
            os.close(fd)

    def _create_or_read_race_winner(self, path: Path) -> bytes:
        flags = os.O_WRONLY | os.O_CREAT | os.O_EXCL
        flags |= getattr(os, "O_NOFOLLOW", 0)
        flags |= getattr(os, "O_CLOEXEC", 0)
        value = secrets.token_bytes(KEY_BYTES)
        try:
            fd = os.open(path, flags, _FILE_MODE)
        except FileExistsError:
            return self._read_existing(path)
        try:
            view = memoryview(value)
            while view:
                written = os.write(fd, view)
                if written <= 0:
                    raise OSError("Écriture incomplète du fichier de clé.")
                view = view[written:]
            os.fsync(fd)
        except Exception:
            os.close(fd)
            # Remove only the file we created; the private directory is
            # required to be owner-controlled and non-shared.
            try:
                path.unlink()
            except OSError:
                pass
            raise
        else:
            os.close(fd)
        return self._read_existing(path)


class TermuxIntegrityKeyProvider:
    """Backward-compatible callable adapter for the trust registry."""

    def __init__(self, key_path: str | Path):
        self.path = Path(key_path).expanduser()
        self._provider = TermuxSoftwareKeyProvider(self.path.parent)
        self._filename = self.path.name

    def __call__(self) -> bytes:
        # Preserve the historical path contract while applying the same
        # strict checks and race-safe exclusive creation.
        if self._filename != "trust-integrity.key":
            return self._load_legacy_path()
        return self._provider.get_key("integrity")

    def _load_legacy_path(self) -> bytes:
        directory = self.path.parent
        self._provider.directory = directory
        self._provider._validate_directory()
        return self._provider._load_or_create(self.path)
