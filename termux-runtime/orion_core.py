"""Central coordination foundation for ORION.

The CORE serializes heavy operations and all model generations through
one shared reentrant coordinator. Lightweight status inspection remains
available while a heavy operation is running.
"""

from __future__ import annotations

from contextlib import contextmanager
from threading import RLock
from typing import Any, Callable


class HeavyTaskCoordinator:
    """One-at-a-time coordinator shared by ORION heavy operations."""

    def __init__(self):
        self._lock = RLock()
        self._state_lock = RLock()
        self._active_task: str | None = None
        self._waiting = 0
        self._completed = 0
        self._failed = 0

    @contextmanager
    def run(self, task_name: str):
        name = str(task_name or "heavy-task")[:96]

        with self._state_lock:
            self._waiting += 1

        acquired = False
        previous_task = None

        try:
            self._lock.acquire()
            acquired = True

            with self._state_lock:
                self._waiting = max(0, self._waiting - 1)
                previous_task = self._active_task
                self._active_task = name

            try:
                yield
            except BaseException:
                with self._state_lock:
                    self._failed += 1
                raise
            else:
                with self._state_lock:
                    self._completed += 1
            finally:
                with self._state_lock:
                    self._active_task = previous_task
        finally:
            if not acquired:
                with self._state_lock:
                    self._waiting = max(0, self._waiting - 1)
            else:
                self._lock.release()

    def execute(self, task_name: str, operation: Callable, *args, **kwargs):
        with self.run(task_name):
            return operation(*args, **kwargs)

    def status(self) -> dict[str, Any]:
        with self._state_lock:
            return {
                "execution": "single-heavy-task",
                "active": self._active_task is not None,
                "active_task": self._active_task,
                "waiting": self._waiting,
                "completed": self._completed,
                "failed": self._failed,
            }


class SerializedModel:
    """Model adapter routing every generation through the shared CORE."""

    def __init__(self, model: object, coordinator: HeavyTaskCoordinator):
        if model is None:
            raise TypeError("Le moteur ORION ne peut pas être None.")

        self._model = model
        self._coordinator = coordinator

    def generate(self, prompt: str, *args, **kwargs):
        generate = getattr(self._model, "generate", None)
        if not callable(generate):
            raise RuntimeError(
                "Le moteur ORION est indisponible : generate(prompt) inaccessible."
            )
        return self._coordinator.execute(
            "qwen.generate",
            generate,
            prompt,
            *args,
            **kwargs,
        )

    def __getattr__(self, name: str):
        # Preserve health(), status(), start(), stop() and model metadata.
        return getattr(self._model, name)


class OrionCore:
    """Shared orchestration core; routing policies are added incrementally."""

    def __init__(self, model: object):
        self.coordinator = HeavyTaskCoordinator()
        self.model = SerializedModel(model, self.coordinator)

    def run_heavy(self, task_name: str, operation: Callable, *args, **kwargs):
        return self.coordinator.execute(task_name, operation, *args, **kwargs)

    def status(self) -> dict[str, Any]:
        return {
            "identity": "ORION CORE",
            "orchestration": "centralized-foundation",
            "coordination": self.coordinator.status(),
        }
