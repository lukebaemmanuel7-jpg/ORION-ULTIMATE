"""Portable server configuration; no platform-specific paths are hard-coded."""
from __future__ import annotations
import os
from dataclasses import dataclass
from pathlib import Path


def _path_env(name: str, default: Path) -> Path:
    value = os.environ.get(name)
    return Path(value).expanduser().absolute() if value else default.expanduser().absolute()


@dataclass(frozen=True)
class ServerConfig:
    home: Path
    data_dir: Path
    models_dir: Path
    cache_dir: Path
    log_dir: Path
    host: str
    port: int
    profile: str
    model_url: str | None
    model_mode: str = "static"
    bridge_secrets_dir: Path | None = None
    model_api_key_file: Path | None = None

    @classmethod
    def from_environment(cls) -> "ServerConfig":
        home = _path_env("ORION_HOME", Path.home() / ".orion-server")
        host = os.environ.get("ORION_HOST", "127.0.0.1").strip()
        if host != "127.0.0.1":
            raise ValueError("Le serveur reste limité à loopback dans cette version.")
        try:
            port = int(os.environ.get("ORION_PORT", "8004"))
        except ValueError:
            raise ValueError("ORION_PORT invalide.") from None
        if not 1 <= port <= 65535:
            raise ValueError("ORION_PORT hors limites.")
        profile = os.environ.get("ORION_PROFILE", "auto").strip().lower()
        if profile not in {"auto", "termux", "linux-pc"}:
            raise ValueError("ORION_PROFILE doit être auto, termux ou linux-pc.")
        if os.environ.get("ORION_BRIDGE_DATA_ROOT"):
            raise ValueError("ORION_BRIDGE_DATA_ROOT est ambigu ; utilisez ORION_BRIDGE_SECRETS_DIR hors du dossier DATA.")
        model_url = os.environ.get("ORION_MODEL_URL", "").strip() or None
        model_mode = os.environ.get("ORION_MODEL_MODE", "static").strip().lower()
        if model_mode not in {"static", "adaptive"}:
            raise ValueError("ORION_MODEL_MODE doit être static ou adaptive.")
        if model_mode == "adaptive" and model_url:
            raise ValueError("Choisissez soit ORION_MODEL_URL, soit ORION_MODEL_MODE=adaptive.")
        return cls(
            home=home,
            data_dir=_path_env("ORION_DATA_DIR", home / "data"),
            models_dir=_path_env("ORION_MODELS_DIR", home / "models"),
            cache_dir=_path_env("ORION_CACHE_DIR", home / "cache"),
            log_dir=_path_env("ORION_LOG_DIR", home / "logs"),
            host=host, port=port, profile=profile,
            model_url=model_url, model_mode=model_mode,
            bridge_secrets_dir=_path_env("ORION_BRIDGE_SECRETS_DIR", home / "secrets"),
            model_api_key_file=(
                _path_env("ORION_QWEN_API_KEY_FILE", home / "secrets" / "qwen-api.token")
                if os.environ.get("ORION_QWEN_API_KEY_FILE") else None
            ),
        )

    def prepare(self) -> None:
        if self.bridge_secrets_dir is not None:
            data_root = self.data_dir.resolve(strict=False)
            secrets_root = self.bridge_secrets_dir.resolve(strict=False)
            if (data_root == secrets_root or data_root in secrets_root.parents or
                    secrets_root in data_root.parents):
                raise ValueError("Les secrets bridge doivent rester hors du répertoire DATA.")
        paths = [self.home, self.data_dir, self.models_dir, self.cache_dir, self.log_dir]
        if self.bridge_secrets_dir is not None:
            paths.append(self.bridge_secrets_dir)
        for path in paths:
            if path.exists() and path.is_symlink():
                raise ValueError(f"Chemin ORION non sûr : {path}")
            path.mkdir(parents=True, exist_ok=True)
        try:
            os.chmod(self.home, 0o700)
            os.chmod(self.data_dir, 0o700)
            os.chmod(self.log_dir, 0o700)
            if self.bridge_secrets_dir is not None:
                os.chmod(self.bridge_secrets_dir, 0o700)
        except OSError:
            if os.name != "nt":
                raise
