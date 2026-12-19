"""Central routing, authorization boundary and sequential coordination for ORION.

Services retain their domain logic and local security checks. CORE owns the
registered route table and decides which operations enter the heavy-task
coordinator. Model generations share that same coordinator.
"""

from __future__ import annotations

import re
from contextlib import contextmanager
from threading import RLock
from typing import Any, Callable


_ROUTE_NAME = re.compile(r"[a-z][a-z0-9_.-]{1,95}")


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
            "qwen.generate", generate, prompt, *args, **kwargs
        )

    def __getattr__(self, name: str):
        return getattr(self._model, name)


class OrionCore:
    """Single authority for registered task routing and heavy-task coordination."""

    def __init__(self, model: object):
        self.coordinator = HeavyTaskCoordinator()
        self.model = SerializedModel(model, self.coordinator)
        self._routes: dict[str, tuple[Callable, bool]] = {}
        self._route_lock = RLock()
        self._route_calls: dict[str, int] = {}
        self._route_failures: dict[str, int] = {}
        self._intent_routes: dict[str, str] = {}

    def register_route(self, route_name: str, handler: Callable, *, heavy: bool = True) -> None:
        name = str(route_name or "")
        if not _ROUTE_NAME.fullmatch(name) or not callable(handler):
            raise ValueError("Route CORE invalide.")
        with self._route_lock:
            if name in self._routes:
                raise ValueError("Route CORE déjà enregistrée : " + name)
            self._routes[name] = (handler, bool(heavy))
            self._route_calls[name] = 0
            self._route_failures[name] = 0

    def dispatch(self, route_name: str, *args, **kwargs):
        """Execute only a previously registered route; callers cannot inject handlers."""
        name = str(route_name or "")
        with self._route_lock:
            route = self._routes.get(name)
            if route is None:
                raise KeyError("Route CORE inconnue : " + name[:96])
            handler, heavy = route
            self._route_calls[name] += 1
        try:
            if heavy:
                return self.coordinator.execute("core." + name, handler, *args, **kwargs)
            return handler(*args, **kwargs)
        except BaseException:
            with self._route_lock:
                self._route_failures[name] += 1
            raise

    def register_intent_route(self, intent: str, route_name: str) -> None:
        """Bind a classified intent to a registered route under CORE authority."""
        key = str(intent or "")
        route = str(route_name or "")
        if not _ROUTE_NAME.fullmatch(key) or not _ROUTE_NAME.fullmatch(route):
            raise ValueError("Routage d'intention CORE invalide.")
        with self._route_lock:
            if route not in self._routes:
                raise KeyError("La route d'intention doit être enregistrée avant son association.")
            if key in self._intent_routes:
                raise ValueError("Route d'intention CORE déjà enregistrée : " + key)
            self._intent_routes[key] = route

    def dispatch_intent(self, intent: str, *args, **kwargs):
        """Resolve a classified intent centrally, then dispatch its registered route."""
        key = str(intent or "")
        with self._route_lock:
            route_name = self._intent_routes.get(key)
        if route_name is None:
            return None
        return self.dispatch(route_name, *args, **kwargs)

    def run_heavy(self, task_name: str, operation: Callable, *args, **kwargs):
        """Compatibility entry point; new runtime operations should use dispatch()."""
        if not callable(operation):
            raise TypeError("Une opération CORE exécutable est requise.")
        return self.coordinator.execute(task_name, operation, *args, **kwargs)

    def status(self) -> dict[str, Any]:
        with self._route_lock:
            routes = sorted(self._routes)
            calls = dict(self._route_calls)
            failures = dict(self._route_failures)
            modes = {
                name: ("heavy" if self._routes[name][1] else "light")
                for name in routes
            }
            intent_routes = dict(self._intent_routes)
        return {
            "identity": "ORION CORE",
            "orchestration": "centralized-registered-router-v1",
            "routing_authority": "CORE",
            "route_count": len(routes),
            "routes": routes,
            "route_modes": modes,
            "intent_routes": intent_routes,
            "route_calls": calls,
            "route_failures": failures,
            "coordination": self.coordinator.status(),
        }
