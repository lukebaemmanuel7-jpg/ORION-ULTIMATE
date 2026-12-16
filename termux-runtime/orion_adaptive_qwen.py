"""Adaptive, single-model Qwen lifecycle manager for ORION."""
from __future__ import annotations
import os
import threading
from dataclasses import dataclass
from typing import Callable
from orion_qwen_supervisor import OrionQwenSupervisor
from orion_resource_monitor import OrionResourceMonitor

MIB = 1024 * 1024

@dataclass(frozen=True)
class QwenModelConfig:
    name: str
    executable: str
    model_path: str
    sha256: str
    context: int
    threads: int

class AdaptiveQwenManager:
    """Manage exactly one locally supervised Qwen model at a time."""
    def __init__(self, primary: QwenModelConfig, fallback: QwenModelConfig, *,
                 port: int = 8080, monitor=None,
                 supervisor_factory: Callable = OrionQwenSupervisor,
                 client_factory=None, primary_min_available_mib: int = 1536,
                 primary_downgrade_mib: int = 900, primary_upgrade_mib: int = 1792):
        if primary.name == fallback.name:
            raise ValueError("Les deux modèles doivent avoir des identités distinctes.")
        if not 1 <= port <= 65535:
            raise ValueError("Port Qwen invalide.")
        if not (0 < primary_downgrade_mib < primary_min_available_mib < primary_upgrade_mib):
            raise ValueError("Seuils mémoire adaptatifs incohérents.")
        for config in (primary, fallback):
            if not config.executable or not config.model_path:
                raise ValueError("Configuration explicite du modèle obligatoire.")
            digest = config.sha256
            if not isinstance(digest, str) or len(digest) != 64 or any(
                char not in "0123456789abcdefABCDEF" for char in digest
            ):
                raise ValueError("Empreinte SHA-256 invalide.")
        self.primary, self.fallback, self.port = primary, fallback, port
        self.monitor = monitor or OrionResourceMonitor()
        self.supervisor_factory, self.client_factory = supervisor_factory, client_factory
        self.primary_min_available_mib = primary_min_available_mib
        self.primary_downgrade_mib = primary_downgrade_mib
        self.primary_upgrade_mib = primary_upgrade_mib
        self._lock = threading.RLock()
        self._active_name = self._supervisor = self._client = None
        self._closed = False
        self._last_error = None

    @classmethod
    def from_environment(cls):
        executable = os.environ.get("ORION_LLAMA_SERVER", "").strip()
        if not executable:
            raise RuntimeError("ORION_LLAMA_SERVER est obligatoire.")
        def read_model(name, default_context, default_threads):
            path = os.environ.get(f"ORION_GGUF_MODEL_{name}", "").strip()
            digest = os.environ.get(f"ORION_GGUF_SHA256_{name}", "").strip()
            if not path or not digest:
                raise RuntimeError(
                    f"Configuration ORION_GGUF_MODEL_{name} et ORION_GGUF_SHA256_{name} obligatoire."
                )
            return QwenModelConfig(
                name, executable, path, digest,
                int(os.environ.get(f"ORION_QWEN_CONTEXT_{name}", str(default_context))),
                int(os.environ.get(f"ORION_QWEN_THREADS_{name}", str(default_threads))),
            )
        return cls(
            read_model("1_5B", 1024, 2), read_model("0_5B", 2048, 3),
            port=int(os.environ.get("ORION_QWEN_PORT", "8080")),
            primary_min_available_mib=int(os.environ.get("ORION_1_5B_MIN_AVAILABLE_MB", "1536")),
            primary_downgrade_mib=int(os.environ.get("ORION_1_5B_DOWNGRADE_MB", "900")),
            primary_upgrade_mib=int(os.environ.get("ORION_1_5B_UPGRADE_MB", "1792")),
        )

    def _desired_model(self, available_mib):
        if self._active_name == self.primary.name:
            return self.fallback if available_mib < self.primary_downgrade_mib else self.primary
        if self._active_name == self.fallback.name:
            return self.primary if available_mib >= self.primary_upgrade_mib else self.fallback
        return self.primary if available_mib >= self.primary_min_available_mib else self.fallback

    def _stop_active(self):
        supervisor = self._supervisor
        if supervisor is not None:
            supervisor.stop()
        self._supervisor = self._client = self._active_name = None

    def _start_model(self, config):
        if self._supervisor is not None:
            raise RuntimeError("Un superviseur précédent doit être arrêté avant tout démarrage.")
        supervisor = self.supervisor_factory(
            config.executable, config.model_path, port=self.port,
            context=config.context, threads=config.threads,
            expected_model_sha256=config.sha256,
            api_key_file=os.environ.get("ORION_QWEN_API_KEY_FILE") or None,
        )
        self._supervisor, self._client, self._active_name = supervisor, None, None
        try:
            supervisor.start()
            if self.client_factory is None:
                from orion_termux_runtime import LocalQwenClient
                client = LocalQwenClient(f"http://127.0.0.1:{self.port}", timeout=60)
            else:
                client = self.client_factory(f"http://127.0.0.1:{self.port}")
            if not client.health():
                raise RuntimeError("Le client ne confirme pas la disponibilité de Qwen.")
        except Exception as startup_error:
            # Retain ownership if cleanup fails: the process may still be alive,
            # and starting a fallback before confirming shutdown could create a
            # competing llama-server on the same port.
            try:
                supervisor.stop()
            except Exception as cleanup_error:
                self._last_error = (
                    f"Démarrage: {type(startup_error).__name__}; "
                    f"nettoyage: {type(cleanup_error).__name__}"
                )
                raise RuntimeError(
                    "Échec du démarrage Qwen et du nettoyage; arrêt à retenter avant tout secours."
                ) from cleanup_error
            else:
                if self._supervisor is supervisor:
                    self._supervisor = self._client = self._active_name = None
            raise
        self._client, self._active_name = client, config.name

    def _activate(self, config):
        if self._supervisor is not None and self._active_name is None:
            self._stop_active()
        if self._active_name == config.name:
            if self._client is not None and self._client.health():
                return
            self._stop_active()
        elif self._active_name is not None:
            self._stop_active()
        self._start_model(config)

    def _ensure_active(self):
        desired = self._desired_model(self.monitor.snapshot().available_mib)
        try:
            self._activate(desired)
            self._last_error = None
        except Exception as primary_error:
            self._last_error = f"{type(primary_error).__name__}: {primary_error}"
            if desired.name == self.fallback.name:
                raise
            self._stop_active()
            try:
                self._activate(self.fallback)
                self._last_error = None
            except Exception as fallback_error:
                self._last_error = (
                    f"Principal: {type(primary_error).__name__}; secours: {type(fallback_error).__name__}"
                )
                self._stop_active()
                raise RuntimeError("Démarrage des deux moteurs impossible.") from fallback_error

    def start(self) -> dict:
        with self._lock:
            if self._closed:
                raise RuntimeError("Le gestionnaire Qwen est fermé.")
            self._ensure_active()
            return self.status()

    def generate(self, prompt: str) -> str:
        with self._lock:
            if self._closed:
                raise RuntimeError("Le gestionnaire Qwen est fermé.")
            self._ensure_active()
            try:
                return self._client.generate(prompt)
            except Exception as generation_error:
                if self._active_name != self.primary.name:
                    self._last_error = f"{type(generation_error).__name__}: {generation_error}"
                    # A failed fallback must not remain advertised as the active
                    # model. Keep ownership until shutdown is confirmed so close()
                    # can retry safely if process termination itself fails.
                    self._stop_active()
                    raise
                self._last_error = f"Inférence principale: {type(generation_error).__name__}: {generation_error}"
                try:
                    self._stop_active()
                except Exception as cleanup_error:
                    self._last_error += f"; arrêt du moteur principal: {type(cleanup_error).__name__}"
                    raise RuntimeError(
                        "Le moteur principal a échoué et son arrêt n'est pas confirmé; "
                        "le moteur de secours ne sera pas démarré."
                    ) from cleanup_error
                try:
                    self._activate(self.fallback)
                    return self._client.generate(prompt)
                except Exception as fallback_error:
                    self._last_error = (
                        f"Principal: {type(generation_error).__name__}; secours: {type(fallback_error).__name__}"
                    )
                    self._stop_active()
                    raise RuntimeError("Génération impossible avec les deux modèles.") from fallback_error

    def health(self) -> bool:
        with self._lock:
            if self._closed or self._client is None:
                return False
            try:
                return bool(self._client.health())
            except Exception:
                return False

    def status(self) -> dict:
        with self._lock:
            try:
                snapshot = self.monitor.snapshot()
                memory = {"total_mib": snapshot.total_bytes // MIB, "available_mib": snapshot.available_mib}
            except Exception as exc:
                memory = {"error": str(exc)}
            return {
                "active_model": self._active_name,
                "healthy": self.health(),
                "managed_by_this_process": self._supervisor is not None,
                "memory": memory,
                "last_error": self._last_error,
                "closed": self._closed,
            }

    def close(self):
        with self._lock:
            if self._closed:
                return
            self._stop_active()
            self._closed = True
