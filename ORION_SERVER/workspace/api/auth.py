"""Local API token creation and constant-time authentication."""
from __future__ import annotations
import hmac, os, secrets, stat
from pathlib import Path

def load_or_create_token(home: Path) -> str:
    directory = home / "secrets"
    if directory.exists() and directory.is_symlink():
        raise PermissionError("Répertoire secrets non sûr.")
    directory.mkdir(parents=True, exist_ok=True, mode=0o700)
    try:
        os.chmod(directory, 0o700)
    except OSError:
        if os.name != "nt":
            raise
    path = directory / "api.token"
    if path.is_symlink():
        raise PermissionError("Fichier de jeton non sûr.")
    if path.exists():
        flags = os.O_RDONLY | getattr(os, "O_NOFOLLOW", 0) | getattr(os, "O_CLOEXEC", 0)
        fd = os.open(path, flags)
        try:
            info = os.fstat(fd)
            if not stat.S_ISREG(info.st_mode):
                raise PermissionError("Fichier de jeton invalide.")
            if os.name != "nt":
                os.fchmod(fd, 0o600)
            raw = os.read(fd, 512)
            if os.read(fd, 1):
                raise PermissionError("Fichier de jeton trop volumineux.")
        finally:
            os.close(fd)
        token = raw.decode("ascii").strip()
        if len(token) < 32:
            raise PermissionError("Jeton API invalide.")
        return token
    token = secrets.token_urlsafe(32)
    flags = os.O_WRONLY | os.O_CREAT | os.O_EXCL | getattr(os, "O_NOFOLLOW", 0)
    try:
        fd = os.open(path, flags, 0o600)
    except FileExistsError:
        return load_or_create_token(home)
    try:
        payload = (token + "\n").encode("ascii")
        offset = 0
        while offset < len(payload):
            offset += os.write(fd, payload[offset:])
        os.fsync(fd)
    finally:
        os.close(fd)
    return token

def valid_bearer(header: str | None, token: str) -> bool:
    if not isinstance(header, str) or not header.startswith("Bearer "):
        return False
    supplied = header[7:].strip()
    return bool(supplied) and hmac.compare_digest(supplied, token)
