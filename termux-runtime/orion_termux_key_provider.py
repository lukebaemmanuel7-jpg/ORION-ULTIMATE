"""Private-file integrity-key provider for the Termux runtime.

This provider protects the registry MAC key with Termux's app-private filesystem
permissions. It is NOT hardware-backed and must not be described as equivalent
to Android Keystore. Device signing keys remain a separate provider concern.
"""
from __future__ import annotations

import os
import secrets
import stat
from pathlib import Path


KEY_BYTES = 32
_FILE_MODE = 0o600
_DIR_MODE_MASK = 0o077


class TermuxIntegrityKeyProvider:
    """Callable 256-bit key source stored in a private Termux home directory.

    Creation is exclusive and race-safe. Existing files are never repaired,
    truncated, replaced, or silently regenerated: unsafe state fails closed.
    """

    def __init__(self, key_path: str | Path):
        self.path = Path(key_path).expanduser()

    def __call__(self) -> bytes:
        self._validate_parent()
        try:
            return self._read_existing()
        except FileNotFoundError:
            return self._create_or_read_race_winner()

    def _validate_parent(self) -> None:
        parent = self.path.parent
        try:
            info = parent.stat()
        except FileNotFoundError as exc:
            raise RuntimeError("Répertoire privé Termux absent.") from exc
        if not stat.S_ISDIR(info.st_mode):
            raise RuntimeError("Le répertoire de clé n'est pas un dossier.")
        if hasattr(os, "getuid") and info.st_uid != os.getuid():
            raise RuntimeError("Le répertoire de clé n'appartient pas à l'utilisateur courant.")
        if stat.S_IMODE(info.st_mode) & _DIR_MODE_MASK:
            raise RuntimeError("Le répertoire de clé doit être privé (mode 0700 recommandé).")
        if self.path.is_symlink():
            raise RuntimeError("Les liens symboliques sont interdits pour la clé Termux.")

    def _read_existing(self) -> bytes:
        flags = os.O_RDONLY
        if hasattr(os, "O_NOFOLLOW"):
            flags |= os.O_NOFOLLOW
        try:
            fd = os.open(self.path, flags)
        except OSError as exc:
            if exc.errno in (getattr(os, "ELOOP", 40),):
                raise RuntimeError("La clé Termux ne peut pas être un lien symbolique.") from exc
            raise
        try:
            info = os.fstat(fd)
            if not stat.S_ISREG(info.st_mode):
                raise RuntimeError("Le fichier de clé Termux doit être régulier.")
            if hasattr(os, "getuid") and info.st_uid != os.getuid():
                raise RuntimeError("Le fichier de clé Termux appartient à un autre utilisateur.")
            if stat.S_IMODE(info.st_mode) != _FILE_MODE:
                raise RuntimeError("Le fichier de clé Termux doit avoir le mode 0600.")
            value = os.read(fd, KEY_BYTES + 1)
            if len(value) != KEY_BYTES:
                raise RuntimeError("Le fichier de clé Termux doit contenir exactement 32 octets.")
            return value
        finally:
            os.close(fd)

    def _create_or_read_race_winner(self) -> bytes:
        flags = os.O_WRONLY | os.O_CREAT | os.O_EXCL
        if hasattr(os, "O_NOFOLLOW"):
            flags |= os.O_NOFOLLOW
        value = secrets.token_bytes(KEY_BYTES)
        try:
            fd = os.open(self.path, flags, _FILE_MODE)
        except FileExistsError:
            return self._read_existing()
        try:
            written = 0
            while written < len(value):
                written += os.write(fd, value[written:])
            os.fsync(fd)
        except Exception:
            os.close(fd)
            try:
                self.path.unlink()
            except OSError:
                pass
            raise
        else:
            os.close(fd)
        return self._read_existing()
