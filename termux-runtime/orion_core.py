"""Central routing, bounded admission and sequential coordination for ORION.

CORE owns registered routes and admits at most two top-level requests
(one active and one waiting). Work is executed sequentially; nested CORE
operations from the active request reuse its execution slot.
"""
from __future__ import annotations

import re
from contextlib import contextmanager
from threading import Condition, RLock, get_ident
from time import monotonic, time
from typing import Any, Callable


_ROUTE_NAME = re.compile(r"[a-z][a-z0-9_.-]{1,95}")


class CoordinatorQueueFull(RuntimeError):
    """Raised when ORION already has one active and one waiting request."""


class HeavyTaskCoordinator:
    """Single-execution coordinator with a two-request admission limit."""

    def __init__(self, *, batch_window_seconds: float = 0.02):
        if not 0 <= batch_window_seconds <= 0.1:
            raise ValueError("Fenêtre de classement CORE invalide.")
        self._condition = Condition(RLock())
        self._active_task: str | None = None
        self._owner_thread: int | None = None
        self._depth = 0
        self._queue: list[dict[str, Any]] = []
        self._sequence = 0
        self._batch_deadline: float | None = None
        self._batch_window_seconds = batch_window_seconds
        self._completed = 0
        self._failed = 0

    @contextmanager
    def run(self, task_name: str, *, priority: int = 2):
        name = str(task_name or "request")[:96]
        if type(priority) is not int or priority not in (0, 1, 2):
            raise ValueError("Priorité CORE invalide.")
        thread_id = get_ident()
        reentrant = False
        previous_task = None
        ticket = None

        with self._condition:
            if self._owner_thread == thread_id:
                reentrant = True
                previous_task = self._active_task
                self._depth += 1
                self._active_task = name
            else:
                admitted = (1 if self._owner_thread is not None else 0) + len(self._queue)
                if admitted >= 2:
                    raise CoordinatorQueueFull(
                        "ORION traite déjà deux demandes; la nouvelle demande n'a pas été mise en file."
                    )
                self._sequence += 1
                ticket = {
                    "name": name,
                    "priority": priority,
                    "sequence": self._sequence,
                    "thread_id": thread_id,
                }
                self._queue.append(ticket)
                if self._owner_thread is None and len(self._queue) == 1:
                    self._batch_deadline = monotonic() + self._batch_window_seconds
                elif self._owner_thread is None and len(self._queue) >= 2:
                    self._batch_deadline = monotonic()
                self._condition.notify_all()

                try:
                    while True:
                        if self._owner_thread is None:
                            deadline = self._batch_deadline or monotonic()
                            if len(self._queue) >= 2 or monotonic() >= deadline:
                                selected = min(
                                    self._queue,
                                    key=lambda item: (item["priority"], item["sequence"]),
                                )
                                if selected is ticket:
                                    self._queue.remove(ticket)
                                    self._owner_thread = thread_id
                                    self._depth = 1
                                    self._active_task = name
                                    self._batch_deadline = None
                                    break
                        timeout = None
                        if self._owner_thread is None and self._batch_deadline is not None:
                            timeout = max(0.0, self._batch_deadline - monotonic())
                        self._condition.wait(timeout=timeout)
                except BaseException:
                    if ticket in self._queue:
                        self._queue.remove(ticket)
                        if not self._queue:
                            self._batch_deadline = None
                        self._condition.notify_all()
                    raise

        try:
            yield
        except BaseException:
            with self._condition:
                self._failed += 1
            raise
        else:
            with self._condition:
                self._completed += 1
        finally:
            with self._condition:
                if reentrant:
                    self._depth = max(1, self._depth - 1)
                    self._active_task = previous_task
                else:
                    self._depth = 0
                    self._owner_thread = None
                    self._active_task = None
                    if self._queue:
                        self._batch_deadline = monotonic()
                self._condition.notify_all()

    def execute(self, task_name: str, operation: Callable, *args, **kwargs):
        """Preserve the legacy operation-kwargs contract for existing callers."""
        with self.run(task_name):
            return operation(*args, **kwargs)

    def execute_queued(self, task_name: str, operation: Callable, *args,
                       queue_priority: int = 2, **kwargs):
        """Execute with an explicit CORE admission priority."""
        with self.run(task_name, priority=queue_priority):
            return operation(*args, **kwargs)

    def status(self) -> dict[str, Any]:
        with self._condition:
            waiting = sorted(
                self._queue,
                key=lambda item: (item["priority"], item["sequence"]),
            )
            return {
                "execution": "single-heavy-task",
                "request_execution": "single-at-a-time",
                "queue_policy": "priority-two-slot",
                "queue_capacity": 2,
                "admitted": (1 if self._owner_thread is not None else 0) + len(self._queue),
                "active": self._owner_thread is not None,
                "active_task": self._active_task,
                "waiting": len(self._queue),
                "waiting_tasks": [
                    {"task": item["name"], "priority": item["priority"]}
                    for item in waiting
                ],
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
        self._generation_lock = RLock()
        self._last_generation_ok: bool | None = None
        self._last_generation_at: float | None = None
        self._last_generation_error: str | None = None

    def generate(self, prompt: str, *args, **kwargs):
        generate = getattr(self._model, "generate", None)
        if not callable(generate):
            error = RuntimeError(
                "Le moteur ORION est indisponible : generate(prompt) inaccessible."
            )
            with self._generation_lock:
                self._last_generation_ok = False
                self._last_generation_at = time()
                self._last_generation_error = type(error).__name__
            raise error
        try:
            result = self._coordinator.execute_queued(
                "qwen.generate", generate, prompt, *args, **kwargs, queue_priority=2
            )
            if not isinstance(result, str) or not result.strip():
                raise RuntimeError("Le moteur n'a fourni aucune génération textuelle exploitable.")
        except CoordinatorQueueFull:
            # Admission pressure is not evidence that the model itself failed.
            raise
        except BaseException as exc:
            with self._generation_lock:
                self._last_generation_ok = False
                self._last_generation_at = time()
                self._last_generation_error = type(exc).__name__
            raise
        with self._generation_lock:
            self._last_generation_ok = True
            self._last_generation_at = time()
            self._last_generation_error = None
        return result

    def health_report(self) -> dict[str, Any]:
        health = getattr(self._model, "health", None)
        try:
            endpoint_accessible = bool(health()) if callable(health) else None
        except Exception:
            endpoint_accessible = False
        with self._generation_lock:
            generation_verified = self._last_generation_ok is True
            generation_status = (
                "verified" if self._last_generation_ok is True
                else "failed" if self._last_generation_ok is False
                else "not_yet_tested"
            )
            last_generation_at = self._last_generation_at
            last_generation_error = self._last_generation_error
        return {
            "available": endpoint_accessible is True and generation_verified,
            "endpoint_accessible": endpoint_accessible,
            "generation_verified": generation_verified,
            "generation_status": generation_status,
            "last_generation_at": last_generation_at,
            "last_generation_error": last_generation_error,
        }

    def __getattr__(self, name: str):
        return getattr(self._model, name)


class OrionCore:
    """Single authority for registered task routing and sequential coordination."""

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

    def _resolve_route(self, route_name: str):
        name = str(route_name or "")
        with self._route_lock:
            route = self._routes.get(name)
            if route is None:
                raise KeyError("Route CORE inconnue : " + name[:96])
            self._route_calls[name] += 1
            return name, route

    def _record_failure(self, name: str) -> None:
        with self._route_lock:
            self._route_failures[name] += 1

    def dispatch(self, route_name: str, *args, **kwargs):
        """Execute only a previously registered route; callers cannot inject handlers."""
        name, (handler, heavy) = self._resolve_route(route_name)
        try:
            if heavy:
                return self.coordinator.execute("core." + name, handler, *args, **kwargs)
            return handler(*args, **kwargs)
        except BaseException:
            self._record_failure(name)
            raise

    def dispatch_request(self, route_name: str, *args, priority: int = 1, **kwargs):
        """Admit one complete user request through the bounded CORE queue."""
        name, (handler, _heavy) = self._resolve_route(route_name)
        try:
            return self.coordinator.execute_queued(
                "core." + name, handler, *args, queue_priority=priority, **kwargs
            )
        except BaseException:
            self._record_failure(name)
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
