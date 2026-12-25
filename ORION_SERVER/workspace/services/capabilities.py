"""First capability adapters. Side effects are deliberately absent by default."""
from __future__ import annotations
import sys
from pathlib import Path
from threading import Lock


class CapabilityRegistry:
    def __init__(self, source_runtime: Path, data_dir: Path, data_layout=None,
                 web_research_provider=None):
        runtime = str(source_runtime.resolve())
        if runtime not in sys.path:
            sys.path.insert(0, runtime)
        self._lock = Lock()
        self._calculator = None
        self._knowledge = None
        self._web_research = None
        self._web_research_provider = web_research_provider
        self.data_dir = data_dir
        self.data_layout = data_layout
        self._source_runtime = source_runtime

    def _load_calculator(self):
        if self._calculator is None:
            from orion_calculator import calculate_simple
            self._calculator = calculate_simple
        return self._calculator

    def calculate(self, text: str):
        return self._load_calculator()(text)

    def _load_knowledge(self):
        if self._knowledge is None:
            from orion_knowledge_library import OrionKnowledgeLibrary
            self._knowledge = OrionKnowledgeLibrary(self.data_dir)
        return self._knowledge

    def knowledge_status(self) -> dict:
        with self._lock:
            return self._load_knowledge().status()

    def _load_web_research(self):
        if self._web_research is None:
            from orion_web_research import DuckDuckGoHtmlProvider, WebResearchService
            provider = self._web_research_provider or DuckDuckGoHtmlProvider()
            self._web_research = WebResearchService(provider, max_results=5)
        return self._web_research

    def web_research(self, query: str):
        with self._lock:
            service = self._load_web_research()
        return service.search(query)

    def plan_web_research(self, raw: str) -> str | None:
        normalized = " ".join(str(raw).casefold().split())
        prefixes = (
            "cherche sur le web", "recherche sur le web",
            "cherche sur internet", "recherche sur internet",
            "fais une recherche", "recherche en ligne",
            "search the web", "look up online", "find online",
        )
        if not any(normalized.startswith(prefix) for prefix in prefixes):
            return None
        from orion_web_research import plan_query
        return plan_query(raw)

    def describe(self, model_available: bool) -> list[dict]:
        capabilities = [
            {"id": "calculator.simple", "status": "ready", "source": "preserved-termux-module", "side_effects": False},
            {"id": "knowledge.library", "status": "ready", "source": "preserved-termux-module", "side_effects": False},
            {"id": "language.local_model", "status": "configured" if model_available else "not_configured",
             "source": "localhost-adapter", "side_effects": False},
            {"id": "memory", "status": "disabled", "reason": "Activation explicite et intégration chiffrée requises."},
            {"id": "web_research", "status": "ready", "source": "preserved-bounded-search-adapter", "network_dependent": True, "side_effects": False},
            {"id": "documents", "status": "not_connected", "reason": "Adaptateur documentaire à intégrer et tester."},
            {"id": "agents", "status": "not_connected", "reason": "Exécuteur et politique d'autorisation à fournir."},
            {"id": "sync", "status": "disabled", "reason": "Synchronisation distante non activée."},
        ]
        if self.data_layout is not None:
            capabilities.append(self.data_layout.status())
        return capabilities
