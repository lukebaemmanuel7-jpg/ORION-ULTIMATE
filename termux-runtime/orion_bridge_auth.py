"""Local Android-Termux bridge authentication and runtime identity proof."""
from __future__ import annotations

import base64
import hashlib
import hmac
import json
import os
from pathlib import Path
import re
import secrets
import tempfile
import time
import uuid


class OrionBridgeAuthenticator:
    FORMAT = "ORION-TERMUX-BRIDGE-AUTH"
    VERSION = 1
    TOKEN_BYTES = 32
    MAX_CLOCK_SKEW_SECONDS = 60

    def __init__(self, secrets_directory: str | Path):
        requested = Path(secrets_directory).expanduser()
        self.secrets_directory = Path(os.path.abspath(requested))
        if self.secrets_directory.resolve(strict=False) != self.secrets_directory:
            raise ValueError("Répertoire secrets bridge avec parent symbolique refusé.")
        if self.secrets_directory.exists() and (self.secrets_directory.is_symlink() or not self.secrets_directory.is_dir()):
            raise ValueError("Répertoire secrets bridge non sûr.")
        self.secrets_directory.mkdir(parents=True, exist_ok=True, mode=0o700)
        if self.secrets_directory.is_symlink() or not self.secrets_directory.is_dir():
            raise ValueError("Répertoire secrets bridge non sûr.")
        os.chmod(self.secrets_directory, 0o700)
        self.path = self.secrets_directory / "bridge-auth.json"
        self._metadata = self._load_or_create()

    @staticmethod
    def _atomic_write(path: Path, raw: bytes) -> None:
        fd, temporary = tempfile.mkstemp(prefix=".bridge-auth-", dir=path.parent)
        try:
            os.fchmod(fd, 0o600)
            with os.fdopen(fd, "wb") as stream:
                stream.write(raw)
                stream.flush()
                os.fsync(stream.fileno())
            os.replace(temporary, path)
            directory_fd = os.open(path.parent, os.O_RDONLY)
            try:
                os.fsync(directory_fd)
            finally:
                os.close(directory_fd)
        finally:
            if os.path.exists(temporary):
                os.unlink(temporary)

    def _load_or_create(self) -> dict:
        if self.path.exists():
            if self.path.is_symlink() or not self.path.is_file():
                raise ValueError("Fichier d'identité bridge non sûr.")
            metadata = self.path.stat()
            if metadata.st_mode & 0o077:
                raise PermissionError("Le fichier d'identité bridge doit être en mode 0600.")
            if hasattr(os, "getuid") and metadata.st_uid != os.getuid():
                raise PermissionError("Le fichier d'identité bridge appartient à un autre utilisateur.")
            if self.path.stat().st_size > 4096:
                raise ValueError("Fichier d'identité bridge hors limites.")
            data = json.loads(self.path.read_text(encoding="utf-8"))
            if (not isinstance(data, dict) or set(data) != {"format", "version", "runtime_id", "token"}
                or data["format"] != self.FORMAT or data["version"] != self.VERSION
                or not isinstance(data["runtime_id"], str)
                or not re.fullmatch(r"[a-f0-9]{32}", data["runtime_id"])
                or not isinstance(data["token"], str)
                or not re.fullmatch(r"[A-Za-z0-9_-]{43}", data["token"])):
                raise ValueError("Métadonnées d'identité bridge invalides.")
            token = base64.urlsafe_b64decode(data["token"] + "=" * (-len(data["token"]) % 4))
            if len(token) != self.TOKEN_BYTES:
                raise ValueError("Jeton bridge invalide.")
            return data
        token = secrets.token_bytes(self.TOKEN_BYTES)
        data = {
            "format": self.FORMAT,
            "version": self.VERSION,
            "runtime_id": uuid.uuid4().hex,
            "token": base64.urlsafe_b64encode(token).decode("ascii").rstrip("="),
        }
        self._atomic_write(
            self.path,
            json.dumps(data, sort_keys=True, separators=(",", ":")).encode("utf-8"),
        )
        return data

    @property
    def runtime_id(self) -> str:
        return self._metadata["runtime_id"]

    @property
    def pairing_token(self) -> str:
        """Return only to an explicit pairing workflow; never log automatically."""
        return self._metadata["token"]

    def authenticate_token(self, supplied: str | None) -> bool:
        if not isinstance(supplied, str) or not re.fullmatch(r"[A-Za-z0-9_-]{43}", supplied):
            return False
        try:
            expected = self._token_bytes()
            candidate = base64.urlsafe_b64decode(supplied + "=" * (-len(supplied) % 4))
        except Exception:
            return False
        return hmac.compare_digest(expected, candidate)

    def _token_bytes(self) -> bytes:
        value = self._metadata["token"]
        return base64.urlsafe_b64decode(value + "=" * (-len(value) % 4))

    def rotate_pairing_token(self) -> str:
        """Rotate the shared bridge/Qwen bearer secret without changing runtime identity."""
        token = secrets.token_bytes(self.TOKEN_BYTES)
        updated = dict(self._metadata)
        updated["token"] = base64.urlsafe_b64encode(token).decode("ascii").rstrip("=")
        self._atomic_write(
            self.path,
            json.dumps(updated, sort_keys=True, separators=(",", ":")).encode("utf-8"),
        )
        self._metadata = updated
        return self.pairing_token

    def challenge(self, nonce: str, *, now: int | None = None) -> dict:
        if not isinstance(nonce, str) or not re.fullmatch(r"[A-Za-z0-9_-]{22,128}", nonce):
            raise ValueError("Nonce de challenge invalide.")
        timestamp = int(time.time()) if now is None else int(now)
        message = f"ORION-BRIDGE-IDENTITY-V1\n{nonce}\n{self.runtime_id}\n{timestamp}".encode("utf-8")
        proof = hmac.new(self._token_bytes(), message, hashlib.sha256).hexdigest()
        return {
            "protocol": "ORION-BRIDGE-IDENTITY-V1",
            "runtime_id": self.runtime_id,
            "nonce": nonce,
            "timestamp": timestamp,
            "proof": proof,
        }

    @classmethod
    def verify_challenge(
        cls, response: dict, token: str, expected_nonce: str,
        *, pinned_runtime_id: str | None = None, now: int | None = None,
    ) -> bool:
        try:
            if not isinstance(response, dict) or response.get("protocol") != "ORION-BRIDGE-IDENTITY-V1":
                return False
            runtime_id = response["runtime_id"]
            nonce = response["nonce"]
            timestamp = response["timestamp"]
            proof = response["proof"]
            if not isinstance(runtime_id, str) or not re.fullmatch(r"[a-f0-9]{32}", runtime_id):
                return False
            if pinned_runtime_id is not None and not hmac.compare_digest(runtime_id, pinned_runtime_id):
                return False
            if nonce != expected_nonce or type(timestamp) is not int or not isinstance(proof, str):
                return False
            current = int(time.time()) if now is None else int(now)
            if abs(current - timestamp) > cls.MAX_CLOCK_SKEW_SECONDS:
                return False
            key = base64.urlsafe_b64decode(token + "=" * (-len(token) % 4))
            if len(key) != cls.TOKEN_BYTES:
                return False
            message = f"ORION-BRIDGE-IDENTITY-V1\n{nonce}\n{runtime_id}\n{timestamp}".encode("utf-8")
            expected = hmac.new(key, message, hashlib.sha256).hexdigest()
            return hmac.compare_digest(expected, proof)
        except (KeyError, TypeError, ValueError):
            return False
