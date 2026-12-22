"""Explicit, bounded lifecycle management for the local llama.cpp server.

No shell is used. The model and executable must be supplied explicitly through
environment variables; this module never downloads or guesses a model.
"""
from __future__ import annotations

import os
import hashlib
import hmac
import re
from pathlib import Path
import subprocess
import time
import urllib.error
import urllib.request
from urllib.request import HTTPRedirectHandler


class _NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


class OrionQwenSupervisor:
    def __init__(self, executable: str, model_path: str, *, host: str = "127.0.0.1",
                 port: int = 8080, context: int = 2048, threads: int = 3,
                 startup_timeout: float = 90.0, expected_model_sha256: str | None = None,
                 api_key_file: str | os.PathLike[str] | None = None):
        if host not in ("127.0.0.1", "localhost"):
            raise ValueError("Qwen doit écouter uniquement sur localhost.")
        if not 1 <= int(port) <= 65535 or not 512 <= int(context) <= 8192:
            raise ValueError("Configuration Qwen hors limites.")
        if not 1 <= int(threads) <= 8 or not 5 <= float(startup_timeout) <= 180:
            raise ValueError("Ressources ou délai de démarrage hors limites.")
        self.executable = Path(executable).expanduser()
        self.model_path = Path(model_path).expanduser()
        self.host, self.port = host, int(port)
        self.context, self.threads = int(context), int(threads)
        self.startup_timeout = float(startup_timeout)
        if expected_model_sha256 is not None and not re.fullmatch(r"[a-fA-F0-9]{64}", expected_model_sha256):
            raise ValueError("Empreinte SHA-256 du modèle invalide.")
        self.expected_model_sha256 = expected_model_sha256.lower() if expected_model_sha256 else None
        self.api_key_file = Path(api_key_file).expanduser() if api_key_file else None
        self.process = None
        self.log_path = Path.home() / ".orion" / "logs" / "llama-server.log"
        self._log_stream = None
        self._opener = urllib.request.build_opener(_NoRedirect())

    def _close_log(self):
        stream, self._log_stream = self._log_stream, None
        if stream is not None:
            stream.close()

    @classmethod
    def from_environment(cls):
        executable = os.environ.get("ORION_LLAMA_SERVER", "").strip()
        model = os.environ.get("ORION_GGUF_MODEL", "").strip()
        expected_hash = os.environ.get("ORION_GGUF_SHA256", "").strip()
        if not executable or not model or not expected_hash:
            raise RuntimeError(
                "Définissez ORION_LLAMA_SERVER, ORION_GGUF_MODEL et ORION_GGUF_SHA256 (SHA-256 vérifié) dans ~/.orion-env."
            )
        return cls(
            executable, model,
            port=int(os.environ.get("ORION_QWEN_PORT", "8080")),
            context=int(os.environ.get("ORION_QWEN_CONTEXT", "2048")),
            threads=int(os.environ.get("ORION_QWEN_THREADS", "3")),
            expected_model_sha256=expected_hash,
            api_key_file=os.environ.get("ORION_QWEN_API_KEY_FILE") or None,
        )

    def health(self) -> bool:
        request = urllib.request.Request(
            f"http://127.0.0.1:{self.port}/health", method="GET"
        )
        if self.api_key_file is not None:
            try:
                request.add_header("Authorization", "Bearer " + self._read_api_key())
            except (OSError, ValueError, PermissionError):
                return False
        try:
            with self._opener.open(request, timeout=2) as response:
                return 200 <= response.status < 300
        except (OSError, urllib.error.URLError, TimeoutError):
            return False

    def _read_api_key(self) -> str:
        if self.api_key_file is None or self.api_key_file.is_symlink() or not self.api_key_file.is_file():
            raise ValueError("Fichier de clé API Qwen absent ou non sûr.")
        metadata = self.api_key_file.stat()
        if metadata.st_mode & 0o077:
            raise PermissionError("Le fichier de clé API Qwen doit être privé (0600).")
        if hasattr(os, "getuid") and metadata.st_uid != os.getuid():
            raise PermissionError("Le fichier de clé API Qwen appartient à un autre utilisateur.")
        value = self.api_key_file.read_text(encoding="ascii").strip()
        if not re.fullmatch(r"[A-Za-z0-9_-]{40,128}", value):
            raise ValueError("Clé API Qwen invalide.")
        return value

    def start(self):
        if self.process is not None and self.process.poll() is None:
            raise RuntimeError("Le processus Qwen existe mais son endpoint ne répond pas.")
        if self.executable.is_symlink() or not self.executable.is_file():
            raise FileNotFoundError("Binaire llama-server absent ou non régulier.")
        if not os.access(self.executable, os.X_OK):
            raise PermissionError("Le binaire llama-server n'est pas exécutable.")
        if self.model_path.is_symlink() or not self.model_path.is_file():
            raise FileNotFoundError("Modèle GGUF absent ou non régulier.")
        if self.model_path.stat().st_size < 1024 * 1024:
            raise ValueError("Fichier GGUF trop petit pour être valide.")
        if self.expected_model_sha256 is None:
            raise ValueError("SHA-256 du modèle obligatoire avant chargement.")
        digest = hashlib.sha256()
        with self.model_path.open("rb") as model_stream:
            for chunk in iter(lambda: model_stream.read(1024 * 1024), b""):
                digest.update(chunk)
        if not hmac.compare_digest(digest.hexdigest(), self.expected_model_sha256):
            raise ValueError("Empreinte SHA-256 du modèle incorrecte; chargement refusé.")
        # Never trust an unmanaged local service on the inference port: it could
        # receive private prompts while impersonating the configured local model.
        if self.health():
            raise RuntimeError("Le port Qwen est déjà occupé par un service non géré. Arrêtez-le avant de lancer ORION.")
        if self.api_key_file is not None:
            self._read_api_key()
        command = [
            str(self.executable), "--model", str(self.model_path),
            "--host", "127.0.0.1", "--port", str(self.port),
            "--ctx-size", str(self.context), "--threads", str(self.threads),
            "--parallel", "1", "--batch-size", "128", "--ubatch-size", "64",
            "--n-gpu-layers", "0",
        ]
        if self.api_key_file is not None:
            command.extend(["--api-key-file", str(self.api_key_file)])
        self.log_path.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
        os.chmod(self.log_path.parent, 0o700)

        if self.log_path.exists() and self.log_path.stat().st_size > 2 * 1024 * 1024:
            previous = self.log_path.with_suffix(".log.1")
            if previous.exists():
                previous.unlink()
            self.log_path.replace(previous)

        self._log_stream = self.log_path.open("a", encoding="utf-8")
        os.chmod(self.log_path, 0o600)
        try:
            self.process = subprocess.Popen(
                command, stdin=subprocess.DEVNULL,
                stdout=self._log_stream, stderr=subprocess.STDOUT,
                close_fds=True, start_new_session=True,
            )
        except Exception:
            self._close_log()
            raise
        deadline = time.monotonic() + self.startup_timeout
        try:
            while time.monotonic() < deadline:
                if self.process.poll() is not None:
                    code = self.process.returncode
                    raise RuntimeError(
                        f"llama-server s'est arrêté au démarrage (code {code})."
                    )
                if self.health():
                    return True
                time.sleep(1)
            raise TimeoutError("Qwen n'est pas devenu disponible dans le délai prévu.")
        except BaseException:
            self.stop()
            raise

    def stop(self):
        process, self.process = self.process, None
        try:
            if process is not None and process.poll() is None:
                process.terminate()
                try:
                    process.wait(timeout=8)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait(timeout=3)
        finally:
            self._close_log()

    def status(self):
        return {
            "healthy": self.health(),
            "managed_by_this_process": self.process is not None and self.process.poll() is None,
            "port": self.port,
            "context": self.context,
            "threads": self.threads,
        }
