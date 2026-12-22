#!/usr/bin/env python3
"""ORION adaptive Qwen gateway: one GGUF model at a time, verified before use.

The gateway exposes an OpenAI-compatible loopback endpoint for the Termux bridge.
It never downloads models, never binds to a public interface, and never accepts a
model whose configured SHA-256 does not match the file on disk.
"""
from __future__ import annotations

import argparse
import hashlib
import hmac
import json
import os
import re
import signal
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.request
from dataclasses import dataclass
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any

from orion_qwen_supervisor import OrionQwenSupervisor
from orion_resource_monitor import OrionResourceMonitor

MAX_REQUEST_BYTES = 262_144
MAX_RESPONSE_BYTES = 1_048_576
TOKEN_RE = re.compile(r"^[A-Za-z0-9_-]{43}$")
LOOPBACK_HOSTS = {"127.0.0.1", "localhost", "::1"}


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


@dataclass(frozen=True)
class ModelConfig:
    name: str
    path: Path
    sha256: str
    context: int
    threads: int
    minimum_available_mib: int


def _regular_private_config(path: Path) -> dict[str, Any]:
    if path.is_symlink() or not path.is_file():
        raise FileNotFoundError("Configuration Qwen absente ou non régulière.")
    metadata = path.stat()
    if metadata.st_mode & 0o077:
        raise PermissionError("Le fichier qwen-models.json doit être privé (0600).")
    if hasattr(os, "getuid") and metadata.st_uid != os.getuid():
        raise PermissionError("La configuration Qwen appartient à un autre utilisateur.")
    data = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(data, dict) or data.get("schema") != "ORION-QWEN-MODELS-V1":
        raise ValueError("Schéma de configuration Qwen invalide.")
    return data


def _model_from_config(raw: Any, *, name: str, default_context: int,
                       default_threads: int, default_minimum: int) -> ModelConfig:
    if not isinstance(raw, dict):
        raise ValueError(f"Configuration du modèle {name} absente.")
    path_value = raw.get("path")
    digest = raw.get("sha256")
    context = raw.get("context_tokens", default_context)
    threads = raw.get("threads", default_threads)
    minimum = raw.get("minimum_available_ram_mib", default_minimum)
    if not isinstance(path_value, str) or not path_value.strip():
        raise ValueError(f"Chemin GGUF {name} absent.")
    if not isinstance(digest, str) or not re.fullmatch(r"[a-fA-F0-9]{64}", digest):
        raise ValueError(f"SHA-256 GGUF {name} absent ou invalide.")
    if any(isinstance(v, bool) or not isinstance(v, int) for v in (context, threads, minimum)):
        raise ValueError(f"Paramètres numériques du modèle {name} invalides.")
    if not 512 <= context <= 8192 or not 1 <= threads <= 8 or not 1 <= minimum <= 65536:
        raise ValueError(f"Paramètres du modèle {name} hors limites.")
    return ModelConfig(
        name=name,
        path=Path(path_value).expanduser(),
        sha256=digest.lower(),
        context=context,
        threads=threads,
        minimum_available_mib=minimum,
    )


class OrionAdaptiveQwenGateway:
    """Supervises one local model and falls back from 1.5B to 0.5B on failure."""

    def __init__(self, config_path: str, *, upstream_port: int = 8082,
                 monitor: OrionResourceMonitor | None = None,
                 supervisor_factory=OrionQwenSupervisor):
        self.config_path = Path(config_path).expanduser()
        raw = _regular_private_config(self.config_path)
        executable = raw.get("llama_server")
        if not isinstance(executable, str) or not executable.strip():
            raise ValueError("Chemin explicite llama-server obligatoire.")
        self.executable = Path(executable).expanduser()
        if self.executable.is_symlink() or not self.executable.is_file():
            raise FileNotFoundError("Binaire llama-server absent ou non régulier.")
        if not os.access(self.executable, os.X_OK):
            raise PermissionError("Binaire llama-server non exécutable.")
        if not 1 <= upstream_port <= 65535:
            raise ValueError("Port amont Qwen invalide.")
        self.upstream_port = upstream_port
        self.primary = _model_from_config(
            raw.get("primary"), name="qwen-1.5b", default_context=1024,
            default_threads=2, default_minimum=1536,
        )
        self.fallback = _model_from_config(
            raw.get("fallback"), name="qwen-0.5b", default_context=2048,
            default_threads=3, default_minimum=900,
        )
        if self.primary.path == self.fallback.path:
            raise ValueError("Les modèles principal et fallback doivent être distincts.")
        self.downgrade_mib = int(raw.get("downgrade_below_mib", 900))
        self.upgrade_mib = int(raw.get("upgrade_at_mib", 1792))
        self.fallback_minimum_mib = int(raw.get("fallback_minimum_available_mib", 512))
        self.startup_timeout = float(raw.get("startup_timeout_seconds", 90))
        if not (0 < self.fallback_minimum_mib <= self.downgrade_mib < self.primary.minimum_available_mib < self.upgrade_mib):
            raise ValueError("Seuils adaptatifs Qwen incohérents.")
        if not 5 <= self.startup_timeout <= 180:
            raise ValueError("Délai de démarrage Qwen hors limites.")
        self.api_key_file = raw.get("api_key_file")
        if self.api_key_file is not None:
            if not isinstance(self.api_key_file, str) or not self.api_key_file.strip():
                raise ValueError("Chemin de clé API Qwen invalide.")
            self.api_key_file = Path(self.api_key_file).expanduser()
        self.monitor = monitor or OrionResourceMonitor()
        self.supervisor_factory = supervisor_factory
        self._supervisor = None
        self._active: ModelConfig | None = None
        self._lock = threading.RLock()
        self._opener = urllib.request.build_opener(_NoRedirect())

    def _available_mib(self) -> int:
        return self.monitor.snapshot().available_mib

    def _read_api_key(self) -> str | None:
        if self.api_key_file is None:
            return None
        path = self.api_key_file
        if path.is_symlink() or not path.is_file():
            raise ValueError("Fichier de clé API Qwen absent ou non sûr.")
        info = path.stat()
        if info.st_mode & 0o077:
            raise PermissionError("Le fichier de clé API Qwen doit être privé (0600).")
        if hasattr(os, "getuid") and info.st_uid != os.getuid():
            raise PermissionError("Le fichier de clé API Qwen appartient à un autre utilisateur.")
        value = path.read_text(encoding="ascii").strip()
        if not re.fullmatch(r"[A-Za-z0-9_-]{40,128}", value):
            raise ValueError("Clé API Qwen invalide.")
        return value

    def _stop_active(self) -> None:
        supervisor, self._supervisor = self._supervisor, None
        self._active = None
        if supervisor is not None:
            supervisor.stop()

    def _start(self, model: ModelConfig) -> bool:
        if self._supervisor is not None:
            self._stop_active()
        supervisor = self.supervisor_factory(
            str(self.executable), str(model.path), host="127.0.0.1",
            port=self.upstream_port, context=model.context, threads=model.threads,
            startup_timeout=self.startup_timeout,
            expected_model_sha256=model.sha256,
            api_key_file=str(self.api_key_file) if self.api_key_file else None,
        )
        self._supervisor = supervisor
        try:
            supervisor.start()
            if not supervisor.health():
                raise RuntimeError("Le moteur Qwen n'a pas confirmé son état sain.")
            self._active = model
            return True
        except Exception:
            try:
                supervisor.stop()
            finally:
                if self._supervisor is supervisor:
                    self._supervisor = None
                self._active = None
            return False

    def _desired_model(self, available: int) -> ModelConfig | None:
        if available < self.fallback_minimum_mib:
            return None
        if self._active and self._active.name == self.primary.name:
            return self.fallback if available < self.downgrade_mib else self.primary
        if self._active and self._active.name == self.fallback.name:
            return self.primary if available >= self.upgrade_mib else self.fallback
        return self.primary if available >= self.primary.minimum_available_mib else self.fallback

    def _ensure_model(self) -> ModelConfig | None:
        available = self._available_mib()
        desired = self._desired_model(available)
        if desired is None:
            self._stop_active()
            return None
        if self._active and self._active.name == desired.name:
            if self._supervisor is not None and self._supervisor.health():
                return self._active
            self._stop_active()
        if self._start(desired):
            return desired
        if desired.name == self.primary.name and available >= self.fallback_minimum_mib:
            if self._start(self.fallback):
                return self.fallback
        return None

    def _forward(self, payload: dict[str, Any]) -> dict[str, Any]:
        if self._supervisor is None or self._active is None:
            raise RuntimeError("Aucun modèle Qwen actif.")
        headers = {"Content-Type": "application/json"}
        key = self._read_api_key()
        if key:
            headers["Authorization"] = "Bearer " + key
        request = urllib.request.Request(
            f"http://127.0.0.1:{self.upstream_port}/v1/chat/completions",
            data=json.dumps(payload).encode("utf-8"), headers=headers, method="POST",
        )
        with self._opener.open(request, timeout=90) as response:
            raw = response.read(MAX_RESPONSE_BYTES + 1)
        if len(raw) > MAX_RESPONSE_BYTES:
            raise ValueError("Réponse Qwen supérieure à la limite autorisée.")
        result = json.loads(raw.decode("utf-8"))
        if not isinstance(result, dict) or not isinstance(result.get("choices"), list):
            raise ValueError("Réponse Qwen incompatible avec le contrat OpenAI.")
        return result

    def complete(self, payload: dict[str, Any]) -> dict[str, Any]:
        with self._lock:
            active = self._ensure_model()
            if active is None:
                raise RuntimeError("RAM insuffisante ou modèles GGUF indisponibles; CORE autonome.")
            try:
                return self._forward(payload)
            except (OSError, urllib.error.URLError, TimeoutError, ValueError, json.JSONDecodeError):
                failed = self._active
                self._stop_active()
                if failed is None or failed.name != self.primary.name:
                    raise RuntimeError("Le modèle Qwen fallback est indisponible.")
                if self._available_mib() < self.fallback_minimum_mib:
                    raise RuntimeError("RAM insuffisante pour le modèle Qwen fallback.")
                if not self._start(self.fallback):
                    raise RuntimeError("Le démarrage du modèle Qwen fallback a échoué.")
                try:
                    return self._forward(payload)
                except Exception as exc:
                    self._stop_active()
                    raise RuntimeError("Le modèle Qwen fallback n'a pas pu traiter la demande.") from exc

    def health(self) -> dict[str, Any]:
        with self._lock:
            healthy = bool(self._supervisor and self._active and self._supervisor.health())
            return {
                "status": "ok",
                "modelReady": healthy,
                "activeModel": self._active.name if healthy and self._active else None,
                "availableRamMiB": self._available_mib(),
                "fallbackAvailable": self.fallback.path.is_file() and not self.fallback.path.is_symlink(),
            }

    def close(self) -> None:
        with self._lock:
            self._stop_active()


def _send_json(handler: BaseHTTPRequestHandler, status: int, payload: dict[str, Any]) -> None:
    body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
    handler.send_response(status)
    handler.send_header("Content-Type", "application/json; charset=utf-8")
    handler.send_header("Content-Length", str(len(body)))
    handler.send_header("Cache-Control", "no-store")
    handler.send_header("X-Content-Type-Options", "nosniff")
    handler.end_headers()
    handler.wfile.write(body)


def create_handler(gateway: OrionAdaptiveQwenGateway, token: str):
    class Handler(BaseHTTPRequestHandler):
        server_version = "ORION-QwenGateway/0.4.1"

        def log_message(self, fmt: str, *args: Any) -> None:
            sys.stderr.write("[ORION-QWEN] " + (fmt % args) + "\n")

        def _authorized(self) -> bool:
            header = self.headers.get("Authorization", "")
            parts = header.split(" ", 1)
            if len(parts) != 2 or parts[0].lower() != "bearer":
                return False
            return hmac.compare_digest(parts[1].strip().encode("utf-8"), token.encode("utf-8"))

        def do_GET(self) -> None:
            if not self._authorized():
                _send_json(self, 401, {"error": "UNAUTHORIZED"})
                return
            if self.path == "/health":
                snapshot = gateway.health()
                _send_json(self, 200, snapshot)
                return
            if self.path == "/v1/models":
                snapshot = gateway.health()
                if not snapshot["modelReady"]:
                    _send_json(self, 503, {"error": "MODEL_NOT_READY", **snapshot})
                else:
                    _send_json(self, 200, {"data": [{"id": snapshot["activeModel"], "object": "model"}]})
                return
            _send_json(self, 404, {"error": "NOT_FOUND"})

        def do_POST(self) -> None:
            if not self._authorized():
                _send_json(self, 401, {"error": "UNAUTHORIZED"})
                return
            if self.path != "/v1/chat/completions":
                _send_json(self, 404, {"error": "NOT_FOUND"})
                return
            try:
                length = int(self.headers.get("Content-Length", "0"))
            except ValueError:
                _send_json(self, 400, {"error": "BAD_LENGTH"})
                return
            if length < 1 or length > MAX_REQUEST_BYTES:
                _send_json(self, 413, {"error": "PAYLOAD_TOO_LARGE"})
                return
            try:
                payload = json.loads(self.rfile.read(length).decode("utf-8"))
            except (UnicodeDecodeError, json.JSONDecodeError):
                _send_json(self, 400, {"error": "INVALID_JSON"})
                return
            if not isinstance(payload, dict) or not isinstance(payload.get("messages"), list):
                _send_json(self, 400, {"error": "INVALID_CONTRACT"})
                return
            messages = payload["messages"]
            if not messages or len(messages) > 64:
                _send_json(self, 400, {"error": "INVALID_MESSAGES"})
                return
            allowed = {"system", "user", "assistant"}
            for index, message in enumerate(messages):
                if not isinstance(message, dict) or message.get("role") not in allowed or not isinstance(message.get("content"), str):
                    _send_json(self, 400, {"error": "INVALID_MESSAGE"})
                    return
                if message.get("role") == "system" and index != 0:
                    _send_json(self, 400, {"error": "INVALID_SYSTEM_ROLE"})
                    return
            try:
                result = gateway.complete(payload)
                _send_json(self, 200, result)
            except Exception as exc:
                _send_json(self, 503, {
                    "error": "QWEN_UNAVAILABLE",
                    "message": str(exc)[:240],
                    "fallback": "CORE_AUTONOMOUS",
                })

    return Handler


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Passerelle adaptative Qwen locale ORION")
    parser.add_argument("--config", required=True)
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=8081)
    parser.add_argument("--upstream-port", type=int, default=8082)
    parser.add_argument("--token-file", required=True)
    args = parser.parse_args(argv)
    if args.host not in LOOPBACK_HOSTS:
        raise SystemExit("Qwen Gateway doit écouter uniquement sur loopback.")
    token_path = Path(args.token_file).expanduser()
    if token_path.is_symlink() or not token_path.is_file():
        raise SystemExit("Jeton Qwen absent ou non sûr.")
    token_info = token_path.stat()
    if token_info.st_mode & 0o077:
        raise SystemExit("Le jeton Qwen doit être privé (0600).")
    token = token_path.read_text(encoding="ascii").strip()
    if not TOKEN_RE.fullmatch(token):
        raise SystemExit("Jeton Qwen invalide.")
    gateway = OrionAdaptiveQwenGateway(args.config, upstream_port=args.upstream_port)
    server = ThreadingHTTPServer((args.host, args.port), create_handler(gateway, token))
    server.daemon_threads = True
    stopped = threading.Event()

    def stop(_signum, _frame):
        if not stopped.is_set():
            stopped.set()
            threading.Thread(target=server.shutdown, daemon=True).start()

    signal.signal(signal.SIGTERM, stop)
    signal.signal(signal.SIGINT, stop)
    try:
        server.serve_forever()
    finally:
        server.server_close()
        gateway.close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
