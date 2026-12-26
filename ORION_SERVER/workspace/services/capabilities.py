"""First capability adapters. Side effects are deliberately absent by default."""
from __future__ import annotations
import importlib
import sys
from pathlib import Path
from threading import Lock


class CapabilityRegistry:
    def __init__(self, source_runtime: Path, data_dir: Path, data_layout=None,
                 web_research_provider=None):
        runtime_path = Path(source_runtime).expanduser().resolve(strict=True)
        if not runtime_path.is_dir():
            raise ValueError("Miroir source ORION invalide.")
        runtime = str(runtime_path)
        # The preserved runtime is trusted code; keep it ahead of the working directory
        # so an unrelated module with the same name cannot shadow a capability adapter.
        while runtime in sys.path:
            sys.path.remove(runtime)
        sys.path.insert(0, runtime)
        self._trusted_runtime = runtime_path
        self._lock = Lock()
        self._calculator = None
        self._knowledge = None
        self._web_research = None
        self._documents = None
        self._web_research_provider = web_research_provider
        self.data_dir = data_dir
        self.data_layout = data_layout
        self._source_runtime = runtime_path

    def _source_module(self, name: str):
        cached = sys.modules.get(name)
        if cached is not None:
            origin = getattr(cached, "__file__", None)
            if not isinstance(origin, str) or not origin:
                raise RuntimeError("Origine du module ORION impossible à vérifier.")
            try:
                if Path(origin).resolve().parent != self._trusted_runtime:
                    raise RuntimeError("Module ORION déjà chargé depuis une source non approuvée.")
            except OSError:
                raise RuntimeError("Origine du module ORION impossible à vérifier.") from None
        return importlib.import_module(name)

    def _load_calculator(self):
        if self._calculator is None:
            self._calculator = self._source_module("orion_calculator").calculate_simple
        return self._calculator

    def calculate(self, text: str):
        return self._load_calculator()(text)

    def _load_knowledge(self):
        if self._knowledge is None:
            OrionKnowledgeLibrary = self._source_module("orion_knowledge_library").OrionKnowledgeLibrary
            self._knowledge = OrionKnowledgeLibrary(self.data_dir)
        return self._knowledge

    def knowledge_status(self) -> dict:
        with self._lock:
            return self._load_knowledge().status()

    def _load_web_research(self):
        if self._web_research is None:
            source = self._source_module("orion_web_research")
            provider = self._web_research_provider or source.DuckDuckGoHtmlProvider()
            self._web_research = source.WebResearchService(provider, max_results=5)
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
        try:
            query = self._source_module("orion_web_research").plan_query(raw)
            return query if query is not None else ""
        except ValueError:
            return ""

    def _load_documents(self):
        if self._documents is None:
            from services.document_service import DocumentService
            self._documents = DocumentService(module_loader=self._source_module)
        return self._documents

    def parse_document(self, file_name: str, data: bytes, mime_type: str | None = None) -> dict:
        with self._lock:
            service = self._load_documents()
        return service.parse(file_name, data, mime_type)

    def describe(self, model_available: bool) -> list[dict]:
        capabilities = [
            {"id": "server.api", "status": "ready", "protocol": "orion.server.v1", "side_effects": False},
            {"id": "resource.monitor", "status": "ready", "sampling": "read_only", "side_effects": False},
            {"id": "calculator.simple", "status": "ready", "source": "preserved-termux-module", "side_effects": False},
            {"id": "knowledge.library", "status": "ready", "source": "preserved-termux-module", "side_effects": False},
            {"id": "language.local_model", "status": "configured" if model_available else "not_configured",
             "source": "localhost-adapter", "side_effects": False},
            {"id": "web_research", "status": "ready", "source": "preserved-bounded-search-adapter",
             "network_dependent": True, "page_fetch": False, "side_effects": False},
            {"id": "web.page_fetch", "status": "not_connected", "reason": "Récupération et extraction de pages non intégrées."},
            {"id": "memory.private_vault", "status": "disabled", "reason": "Consentement explicite, coffre chiffré durable et gestion de clés requis."},
            {"id": "memory.conversations", "status": "disabled", "reason": "Persistance conversationnelle chiffrée non raccordée."},
            {"id": "documents.parse", "status": "ready", "source": "preserved-bounded-document-processor",
             "formats": ["txt", "markdown", "csv", "json", "html", "docx", "odt", "pdf_optional"],
             "pdf_requires": "pypdf", "ocr": "disabled", "persistence": False, "side_effects": False},
            {"id": "documents.export", "status": "source_found_not_wired", "reason": "Export documentaire non raccordé au serveur."},
            {"id": "knowledge.kiwix_search", "status": "source_found_not_wired", "reason": "Catalogue Kiwix existant; recherche locale ZIM et lecteur non raccordés."},
            {"id": "agents.execute", "status": "not_connected", "reason": "Exécuteur d'agents et politique d'autorisation à intégrer."},
            {"id": "automation.termux", "status": "not_connected", "reason": "Aucune commande système ou automatisation n'est exposée par l'API."},
            {"id": "voice.input", "status": "disabled", "reason": "Activation vocale explicite et adaptateur Android/Termux requis."},
            {"id": "federation.sync", "status": "disabled", "reason": "Synchronisation distante et appairage E2E non activés."},
            {"id": "federation.revocation", "status": "disabled", "reason": "Activation administrative et registre persistant vérifié non finalisés."},
        ]
        if self.data_layout is not None:
            capabilities.append(self.data_layout.status())
        return capabilities
