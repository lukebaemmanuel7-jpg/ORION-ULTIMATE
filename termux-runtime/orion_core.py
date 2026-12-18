"""Central coordination foundation for ORION.

The CORE serializes heavy operations and model generations through one shared
coordinator. Deterministic facet routing is separate from model inference;
specialist execution is connected in a later migration step.
"""
from __future__ import annotations
from contextlib import contextmanager
from dataclasses import dataclass
import re
from threading import RLock
from typing import Any, Callable


@dataclass(frozen=True)
class FacetDefinition:
    id: str
    name: str
    responsibility: str
    keywords: tuple[str, ...]
    legacy_teams: tuple[str, ...] = ()
    execution: str = "specialist-or-service"


FACETS = {
    "athena": FacetDefinition(
        "athena", "ATHENA", "Analyse, stratégie, architecture, planification et arbitrage.",
        ("analyse", "analyser", "stratégie", "strategique", "architecture", "architectural",
         "planifier", "planification", "priorité", "priorite", "décision", "decision",
         "audit", "cohérence", "coherence"),
        ("core-01",)),
    "seshat": FacetDefinition(
        "seshat", "SESHAT", "Connaissances, documentation, mémoire, recherche et curation.",
        ("connaissance", "documentation", "document", "bibliothèque", "bibliotheque",
         "mémoire", "memoire", "archive", "zim", "kiwix", "opds", "livre", "source",
         "recherche", "information", "indexation"),
        ("mind-01",)),
    "harmonia": FacetDefinition(
        "harmonia", "HARMONIA", "Communication, traduction, coordination et intégrations.",
        ("communication", "communiquer", "traduction", "traduire", "langue", "dialogue",
         "message", "coordination", "intégration", "integration", "interface", "connecteur",
         "fédération", "federation", "synchronisation"),
        ("connect-01",)),
    "thoth": FacetDefinition(
        "thoth", "THOTH", "Mathématiques, physique, chimie, sciences et calculs déterministes.",
        ("mathématique", "mathematique", "mathématiques", "mathematiques", "calcul",
         "équation", "equation", "algèbre", "algebre", "physique", "chimie", "électronique",
         "electronique", "télécommunication", "telecommunication", "scientifique",
         "science", "astronomie"),
        (), "deterministic-services-first"),
}


class HeavyTaskCoordinator:
    """One-at-a-time coordinator shared by ORION heavy operations."""
    def __init__(self):
        self._lock = RLock()
        self._state_lock = RLock()
        self._active_task = None
        self._waiting = self._completed = self._failed = 0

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
                previous_task, self._active_task = self._active_task, name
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
            return {"execution": "single-heavy-task", "active": self._active_task is not None,
                    "active_task": self._active_task, "waiting": self._waiting,
                    "completed": self._completed, "failed": self._failed}


class SerializedModel:
    """Model adapter routing every generation through the shared CORE."""
    def __init__(self, model: object, coordinator: HeavyTaskCoordinator):
        if model is None or not callable(getattr(model, "generate", None)):
            raise TypeError("Le moteur ORION doit fournir generate(prompt).")
        self._model, self._coordinator = model, coordinator

    def generate(self, prompt: str, *args, **kwargs):
        return self._coordinator.execute("qwen.generate", self._model.generate, prompt, *args, **kwargs)

    def __getattr__(self, name: str):
        return getattr(self._model, name)


class OrionCore:
    """Shared CORE: deterministic routing, mission selection and serialized execution."""

    ALLOWED_SPECIALIST_TEAMS = frozenset({
        "core-01", "mind-01", "mission-01", "sentinel-01", "nexus-01",
        "federation-01", "connect-01", "android-01", "infra-01",
    })
    def __init__(self, model: object):
        self.coordinator = HeavyTaskCoordinator()
        self.model = SerializedModel(model, self.coordinator)

    @staticmethod
    def route_facets(task: str, *, max_facets: int = 3) -> tuple[str, ...]:
        """Return only clearly matched facets, in deterministic score order."""
        if not isinstance(max_facets, int) or isinstance(max_facets, bool) or not 1 <= max_facets <= 4:
            raise ValueError("La limite de facettes doit être comprise entre 1 et 4.")
        value = str(task or "").casefold().strip()
        if not value:
            return ("athena",)
        tokens = set(re.findall(r"[^\W_]+", value, flags=re.UNICODE))
        scored = []
        for order, (facet_id, facet) in enumerate(FACETS.items()):
            score = sum(
                1 for keyword in facet.keywords
                if keyword in tokens or any(
                    token.startswith(keyword) and len(token) - len(keyword) <= 4
                    for token in tokens
                )
            )
            if score:
                scored.append((score, order, facet_id))
        if not scored:
            return ("athena",)
        scored.sort(key=lambda item: (-item[0], item[1]))
        return tuple(item[2] for item in scored[:max_facets])

    @classmethod
    def route_facet(cls, task: str) -> str:
        return cls.route_facets(task, max_facets=1)[0]

    def plan_facets(self, task: str) -> tuple[FacetDefinition, ...]:
        """Build a minimal sequential facet plan; does not execute specialist work."""
        return tuple(FACETS[item] for item in self.route_facets(task))

    def plan_specialist_teams(self, task: str) -> tuple[str, ...]:
        """Map the CORE-owned facet plan to the smallest existing specialist set."""
        selected = []
        for facet in self.plan_facets(task):
            for team_id in facet.legacy_teams:
                if team_id not in selected:
                    selected.append(team_id)
        return tuple(selected)

    def run_specialist_mission(self, task: str, executor: object, team_ids=None):
        """Select and order specialist teams centrally, then dispatch one bounded mission.

        The specialist catalogue remains the sequential executor temporarily;
        it receives an explicit CORE-approved team list and cannot choose it.
        """
        if not isinstance(task, str) or not task.strip() or len(task) > 5000:
            raise ValueError("Mission vide ou trop volumineuse.")
        if team_ids is None:
            selected = self.plan_specialist_teams(task)
        else:
            if isinstance(team_ids, (str, bytes)):
                raise ValueError("Sélection d'équipes explicite invalide.")
            selected = tuple(team_ids)
            if (not selected or len(selected) > 9
                    or any(not isinstance(team, str) for team in selected)
                    or len(set(selected)) != len(selected)
                    or any(team not in self.ALLOWED_SPECIALIST_TEAMS for team in selected)):
                raise ValueError("Sélection d'équipes explicite invalide.")
        plan = self.plan_facets(task)
        deterministic_facets = [
            facet.id for facet in plan
            if facet.execution == "deterministic-services-first" and not facet.legacy_teams
        ]
        if deterministic_facets or not selected:
            return {
                "status": "DETERMINISTIC_SERVICE_REQUIRED",
                "facets": tuple(facet.id for facet in plan),
                "unresolved_facets": deterministic_facets or [facet.id for facet in plan],
                "teams": [],
                "message": "Une ou plusieurs facettes nécessitent un service déterministe non raccordé; aucun agent linguistique n'a été lancé.",
                "qa_verdict": "NOT_RUN",
            }
        if not callable(getattr(executor, "run_mission", None)):
            raise TypeError("L'exécuteur spécialiste ORION est indisponible.")
        report = executor.run_mission(task, team_ids=list(selected))
        if not isinstance(report, dict):
            raise TypeError("L'exécuteur spécialiste a retourné un rapport invalide.")
        report = dict(report)
        report["facets"] = self.route_facets(task)
        report["teams"] = list(selected)
        report["orchestration_owner"] = "orion-core"
        report["execution_owner"] = "legacy-specialist-executor"
        report["collaboration_mode"] = "core-selected-team-plan-sequential-execution-independent-qa"
        return report

    def run_heavy(self, task_name: str, operation: Callable, *args, **kwargs):
        return self.coordinator.execute(task_name, operation, *args, **kwargs)

    def status(self) -> dict[str, Any]:
        return {"identity": "ORION CORE", "orchestration": "centralized-facet-and-team-selection",
                "facets": tuple(FACETS), "specialist_scheduler": "core-selection-legacy-sequential-execution",
                "coordination": self.coordinator.status()}
