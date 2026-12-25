"""Lazy adapter for ORION's existing single-model adaptive Qwen manager."""
from __future__ import annotations

import sys
from pathlib import Path

from adapters.model_gateway import ModelUnavailable


class AdaptiveModelGateway:
    """Use the preserved adaptive manager without creating a second scheduler."""

    def __init__(self, manager):
        self._manager = manager
        self._closed = False

    @classmethod
    def from_environment(cls, source_runtime: Path):
        runtime = str(source_runtime.resolve())
        if runtime not in sys.path:
            sys.path.insert(0, runtime)
        try:
            from orion_adaptive_qwen import AdaptiveQwenManager
            manager = AdaptiveQwenManager.from_environment()
        except Exception as exc:
            raise ValueError(
                "Configuration du moteur Qwen adaptatif invalide; vérifiez binaire, modèles et empreintes."
            ) from None
        return cls(manager)

    @property
    def available(self) -> bool:
        return not self._closed

    def generate(self, prompt: str) -> str:
        if self._closed:
            raise ModelUnavailable("Le moteur local adaptatif est arrêté.")
        try:
            answer = self._manager.generate(prompt)
        except Exception:
            raise ModelUnavailable("Le moteur local adaptatif est indisponible après contrôle des ressources.") from None
        if not isinstance(answer, str) or not answer.strip() or len(answer) > 24000:
            raise ModelUnavailable("Le moteur local adaptatif a retourné une réponse invalide.")
        return answer.strip()

    def status(self) -> dict:
        if self._closed:
            return {"configured": False, "closed": True}
        try:
            state = self._manager.status()
            memory = state.get("memory")
            safe_memory = None
            if isinstance(memory, dict):
                safe_memory = {
                    key: memory[key] for key in ("total_mib", "available_mib")
                    if isinstance(memory.get(key), int) and not isinstance(memory.get(key), bool)
                }
            return {
                "configured": True,
                "active_model": state.get("active_model"),
                "healthy": state.get("healthy") is True,
                "managed_by_this_process": state.get("managed_by_this_process") is True,
                "memory": safe_memory,
                "closed": state.get("closed") is True,
            }
        except Exception:
            return {"configured": True, "healthy": False, "status": "unavailable"}

    def close(self) -> None:
        if self._closed:
            return
        self._closed = True
        self._manager.close()
