"""Central routing, bounded admission and sequential coordination for ORION.

CORE owns registered routes and admits at most two top-level requests
(one active and one waiting). Work is executed sequentially; nested CORE
operations from the active request reuse its execution slot.
"""
from __future__ import annotations

import re
from contextlib import contextmanager
from dataclasses import dataclass
import json
import unicodedata
import uuid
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
                "execution": "single-active-task",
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



@dataclass(frozen=True)
class FacetDefinition:
    id: str
    legacy_teams: tuple[str, ...]
    execution: str


FACETS = {
    "athena": FacetDefinition("athena", ("core-01",), "language-and-architecture"),
    "seshat": FacetDefinition("seshat", ("mind-01",), "knowledge-and-retrieval"),
    "harmonia": FacetDefinition("harmonia", ("connect-01",), "communication-and-writing"),
    "thoth": FacetDefinition("thoth", (), "deterministic-services-first"),
}

_FACET_PATTERNS = {
    "athena": re.compile(r"\b(?:architecture|architectur|analyser|analyse|système|systeme|stratégie|strategie|planifier|conception|core)\b"),
    "seshat": re.compile(r"\b(?:documenter|document|bibliothèque|bibliotheque|indexer|indexation|mémoire|memoire|connaissance|catalogue|archive)\b"),
    "harmonia": re.compile(r"\b(?:traduire|traduction|communication|communiquer|message|rédiger|rediger|reformuler|conversation)\b"),
    "thoth": re.compile(r"\b(?:calculer|calcul|équation|equation|physique|mathématique|mathematique|statistique|probabilité|probabilite|circuit|simulation|optimisation)\b"),
}
_ALLOWED_SPECIALIST_TEAMS = frozenset({"core-01", "mind-01", "connect-01"})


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
        # One admission gate governs model generation and every CORE operation.
        # Nested work on the owning thread is re-entrant, not parallel.
        self.coordinator = HeavyTaskCoordinator()
        self.operation_coordinator = self.coordinator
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
            priority = 0 if not heavy else 2
            return self.operation_coordinator.execute_queued(
                "core." + name, handler, *args, queue_priority=priority, **kwargs
            )
        except BaseException:
            self._record_failure(name)
            raise

    def dispatch_request(self, route_name: str, *args, priority: int = 1, **kwargs):
        """Admit one complete user request through the bounded CORE queue."""
        name, (handler, _heavy) = self._resolve_route(route_name)
        try:
            return self.operation_coordinator.execute_queued(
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
        return self.operation_coordinator.execute(task_name, operation, *args, **kwargs)


    @staticmethod
    def _normalize_facet_text(task: str) -> str:
        raw = unicodedata.normalize("NFKD", str(task or "").casefold())
        return "".join(char for char in raw if not unicodedata.combining(char))

    @classmethod
    def route_facets(cls, task: str, *, max_facets: int = 3) -> tuple[str, ...]:
        if type(max_facets) is not int or max_facets < 1 or max_facets > 4:
            raise ValueError("La limite de facettes CORE doit être comprise entre 1 et 4.")
        normalized = cls._normalize_facet_text(task)
        selected = []
        for facet_id in FACETS:
            if _FACET_PATTERNS[facet_id].search(normalized):
                selected.append(facet_id)
                if len(selected) >= max_facets:
                    break
        return tuple(selected or ("athena",))

    @classmethod
    def route_facet(cls, task: str) -> str:
        return cls.route_facets(task, max_facets=1)[0]

    def plan_facets(self, task: str, *, max_facets: int = 3) -> tuple[FacetDefinition, ...]:
        return tuple(FACETS[facet_id] for facet_id in self.route_facets(task, max_facets=max_facets))

    @staticmethod
    def _qa_verdict(result: object) -> tuple[str, list[str]]:
        if not isinstance(result, dict) or result.get("status") != "COMPLETED":
            return "INVALID", ["QA result is not completed."]
        output = result.get("output")
        marker = "ORION_QA_VERDICT_V1"
        if not isinstance(output, str) or not output.startswith(marker):
            return "INVALID", ["QA verdict marker is missing."]
        payload = output[len(marker):].lstrip()
        if payload.startswith(r"\n"):
            payload = payload[2:].lstrip()
        try:
            parsed = json.loads(payload)
        except (TypeError, ValueError):
            return "INVALID", ["QA verdict JSON is malformed."]
        if not isinstance(parsed, dict) or set(parsed) != {"verdict", "findings"}:
            return "INVALID", ["QA verdict schema is invalid."]
        verdict, findings = parsed.get("verdict"), parsed.get("findings")
        if not isinstance(verdict, str) or verdict not in {"PASS", "NEEDS_WORK", "BLOCKED"}:
            return "INVALID", ["QA verdict value is invalid."]
        if not isinstance(findings, list) or len(findings) > 20:
            return "INVALID", ["QA findings must be a bounded list."]
        if any(not isinstance(item, str) or not item.strip() or len(item) > 500 for item in findings):
            return "INVALID", ["QA finding is invalid."]
        if (verdict == "PASS" and findings) or (verdict != "PASS" and not findings):
            return "INVALID", ["QA verdict and findings are inconsistent."]
        return verdict, findings

    def run_specialist_mission(
        self, task: str, executor: object, *, team_ids: list[str] | tuple[str, ...] | None = None
    ) -> dict[str, Any]:
        return self.operation_coordinator.execute_queued(
            "core.specialist.mission",
            self._run_specialist_mission,
            task,
            executor,
            team_ids=team_ids,
            queue_priority=1,
        )

    def _run_specialist_mission(
        self, task: str, executor: object, *, team_ids: list[str] | tuple[str, ...] | None = None
    ) -> dict[str, Any]:
        if not isinstance(task, str) or not task.strip() or len(task) > 12_000:
            raise ValueError("La mission CORE doit contenir entre 1 et 12000 caractères.")
        specialist_step = getattr(executor, "execute_specialist_step", None)
        qa_step = getattr(executor, "execute_qa_step", None)
        if not callable(specialist_step) or not callable(qa_step):
            raise TypeError("Un exécuteur à étapes spécialiste et QA indépendantes est requis.")
        if team_ids is not None:
            if isinstance(team_ids, (str, bytes)) or not isinstance(team_ids, (list, tuple)):
                raise ValueError("La liste explicite des équipes est invalide.")
            if any(not isinstance(item, str) or item not in _ALLOWED_SPECIALIST_TEAMS for item in team_ids):
                raise ValueError("Une équipe spécialiste explicite est inconnue ou invalide.")
            if not team_ids:
                raise ValueError("Au moins une équipe spécialiste doit être sélectionnée.")
            if len(set(team_ids)) != len(team_ids):
                raise ValueError("La liste des équipes spécialistes contient un doublon.")
            selected_teams = list(team_ids)
            selected_facets = list(self.route_facets(task))
        else:
            selected_facets = list(self.route_facets(task))
            if "thoth" in selected_facets:
                return {
                    "status": "DETERMINISTIC_SERVICE_REQUIRED",
                    "facets": selected_facets,
                    "unresolved_facets": ["thoth"],
                    "orchestration_owner": "orion-core",
                    "execution_owner": "orion-agent-single-step-executor",
                    "collaboration_mode": "core-owned-sequential-handoffs-independent-qa",
                }
            selected_teams = [
                team_id for facet_id in selected_facets
                for team_id in FACETS[facet_id].legacy_teams
            ]
        mission_id = "mission-" + uuid.uuid4().hex
        budget = [20]
        budget[0] -= 1
        outputs = []
        for index, team_id in enumerate(selected_teams, start=1):
            facet_id = next(
                (key for key in selected_facets if team_id in FACETS[key].legacy_teams),
                "explicit",
            )
            title = f"Étape {index} — {facet_id}"
            prompt = (
                "Exécute uniquement cette étape de la mission ORION. "
                "Ne revendique aucune action non réalisée. Livrable vérifiable attendu.\n\n"
                f"Mission : {task}\nFacette : {facet_id}\nÉquipe : {team_id}"
            )
            budget[0] = max(0, budget[0] - 1)
            result = specialist_step(mission_id, team_id, title, prompt, budget)
            if not isinstance(result, dict) or result.get("status") != "COMPLETED":
                return {
                    "status": "FAILED", "mission_id": mission_id,
                    "facets": selected_facets, "completed_steps": outputs,
                    "failed_team": team_id,
                    "orchestration_owner": "orion-core",
                    "execution_owner": "orion-agent-single-step-executor",
                    "collaboration_mode": "core-owned-sequential-handoffs-independent-qa",
                }
            output = result.get("output")
            if not isinstance(output, str) or not output.strip():
                return {
                    "status": "FAILED", "mission_id": mission_id,
                    "facets": selected_facets, "completed_steps": outputs,
                    "failed_team": team_id,
                    "orchestration_owner": "orion-core",
                    "execution_owner": "orion-agent-single-step-executor",
                    "collaboration_mode": "core-owned-sequential-handoffs-independent-qa",
                }
            outputs.append({"team_id": team_id, "status": "COMPLETED", "output": output[:10_000]})
        qa_prompt = (
            "Effectue une revue indépendante des livrables ci-dessous. "
            "Réponds strictement avec ORION_QA_VERDICT_V1 puis un JSON "
            '{"verdict":"PASS|NEEDS_WORK|BLOCKED","findings":[]} .\n\n'
            + json.dumps(outputs, ensure_ascii=False)
        )
        budget[0] = max(0, budget[0] - 1)
        qa_result = qa_step(mission_id, "Revue QA indépendante", qa_prompt, budget)
        verdict, findings = self._qa_verdict(qa_result)
        return {
            "status": "COMPLETED" if verdict == "PASS" else "QA_REVIEW_REQUIRED",
            "mission_id": mission_id,
            "facets": selected_facets,
            "completed_steps": outputs,
            "qa_verdict": verdict,
            "qa_findings": findings,
            "remaining_model_calls": budget[0],
            "orchestration_owner": "orion-core",
            "execution_owner": "orion-agent-single-step-executor",
            "collaboration_mode": "core-owned-sequential-handoffs-independent-qa",
        }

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
            "coordination": self.operation_coordinator.status(),
            "model_coordination": self.coordinator.status(),
            "service_registry": (
                self.services.status() if getattr(self, "services", None) is not None else None
            ),
        }
