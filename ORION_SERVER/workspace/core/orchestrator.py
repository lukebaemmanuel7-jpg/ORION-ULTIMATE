"""Canonical server-side CORE; the preserved multi-lane legacy CORE is not instantiated."""
from __future__ import annotations
from dataclasses import asdict, is_dataclass
from pathlib import Path
from adapters.model_gateway import LocalModelGateway, ModelUnavailable
from adapters.resource_monitor import HostResourceMonitor
from core.coordinator import BoundedCoordinator
from services.capabilities import CapabilityRegistry


class OrionServerCore:
    def __init__(self, capabilities: CapabilityRegistry, model: LocalModelGateway, resources=None):
        self.coordinator = BoundedCoordinator()
        self.capabilities = capabilities
        self.model = model
        self.resources = resources or HostResourceMonitor(Path.cwd())
        self._routes = {
            "calculator.simple": self._calculator,
            "knowledge.status": self._knowledge_status,
            "web.research": self._web_research,
            "language.generate": self._language,
        }

    def classify(self, text: str) -> str:
        result = self.capabilities.calculate(text)
        if result is not None:
            return "calculator.simple"
        web_query = self.capabilities.plan_web_research(text)
        if web_query is not None:
            return "web.research"
        normalized = " ".join(text.casefold().split())
        status_queries = (
            "statut de la bibliothèque", "statut de la bibliotheque",
            "état de la bibliothèque", "etat de la bibliotheque",
            "statut kiwix", "état kiwix", "etat kiwix",
            "library status", "kiwix status",
        )
        if any(term in normalized for term in status_queries):
            return "knowledge.status"
        return "language.generate"

    def _calculator(self, text: str) -> dict:
        result = self.capabilities.calculate(text)
        if result is None:
            raise ValueError("Expression arithmétique non reconnue.")
        return {"status": "COMPLETED", "capability": "calculator.simple", "result": result,
                "verified": result.get("verified") is True, "orchestration_owner": "CORE"}

    def _knowledge_status(self, text: str) -> dict:
        return {"status": "COMPLETED", "capability": "knowledge.library",
                "result": self.capabilities.knowledge_status(), "orchestration_owner": "CORE"}

    def _web_research(self, text: str) -> dict:
        query = self.capabilities.plan_web_research(text)
        if query is None:
            raise ValueError("Requête de recherche Web invalide.")
        response = self.capabilities.web_research(query)
        evidence = response.evidence
        if is_dataclass(evidence):
            evidence = asdict(evidence)
        elif evidence is not None and not isinstance(evidence, (dict, list, str, int, float, bool)):
            evidence = str(evidence)
        results = [asdict(item) if is_dataclass(item) else item for item in response.results]
        return {
            "status": "COMPLETED" if results else "CAPABILITY_UNAVAILABLE",
            "capability": "web.research",
            "result": {"query": response.query, "results": results, "evidence": evidence},
            "warning": response.warning,
            "orchestration_owner": "CORE",
        }

    def _language(self, text: str) -> dict:
        if not getattr(self.model, "available", False):
            return {"status": "CAPABILITY_UNAVAILABLE", "capability": "language.local_model",
                    "message": "Aucun moteur linguistique local n'est configuré.",
                    "orchestration_owner": "CORE"}
        try:
            answer = self.model.generate(text)
            return {"status": "COMPLETED", "capability": "language.local_model",
                    "answer": answer, "orchestration_owner": "CORE", "language_engine": "local-subordinate"}
        except ModelUnavailable as exc:
            return {"status": "CAPABILITY_UNAVAILABLE", "capability": "language.local_model",
                    "message": str(exc), "orchestration_owner": "CORE"}

    def resource_snapshot(self) -> dict:
        try:
            return self.resources.snapshot()
        except Exception:
            return {"execution_profile": "unknown", "sampling": "unavailable"}

    def model_status(self) -> dict:
        status = getattr(self.model, "status", None)
        if not callable(status):
            return {"configured": bool(getattr(self.model, "available", False))}
        try:
            return status()
        except Exception:
            return {"configured": bool(getattr(self.model, "available", False)),
                    "healthy": False, "status": "unavailable"}

    def execute(self, text: str) -> dict:
        if not isinstance(text, str) or not text.strip() or len(text) > 12000:
            raise ValueError("Le champ input doit contenir de 1 à 12000 caractères.")
        route = self.classify(text)
        handler = self._routes[route]
        with self.coordinator.slot(route, priority=0 if route == "calculator.simple" else 1):
            return handler(text)

    def close(self) -> None:
        close = getattr(self.model, "close", None)
        if callable(close):
            close()

    def status(self) -> dict:
        return {"authority": "ORION_SERVER_CORE", "legacy_core_instantiated": False,
                "routes": sorted(self._routes), "scheduler": self.coordinator.status(),
                "resources": self.resource_snapshot(), "model": self.model_status()}
