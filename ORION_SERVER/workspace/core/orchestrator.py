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
            "capability.unavailable": self._capability_unavailable,
            "language.generate": self._language,
        }

    def classify(self, text: str) -> str:
        result = self.capabilities.calculate(text)
        if result is not None:
            return "calculator.simple"
        web_query = self.capabilities.plan_web_research(text)
        if web_query is not None:
            return "web.research"
        if self._unavailable_domain(text) is not None:
            return "capability.unavailable"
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

    @staticmethod
    def _unavailable_domain(text: str) -> tuple[str, str] | None:
        normalized = " ".join(text.casefold().split())
        groups = (
            ("knowledge.kiwix_search", (
                "cherche dans kiwix", "recherche dans kiwix",
                "cherche dans la bibliothèque hors ligne", "recherche dans la bibliothèque hors ligne",
                "search the offline library",
            ), "La recherche locale Kiwix n'est pas encore raccordée au serveur."),
            ("documents.parse", (
                "lis le document", "analyse ce document", "résume ce document",
                "analyse le fichier", "ouvre le fichier", "read my document",
                "summarize this document",
            ), "Le parseur de documents n'est pas encore raccordé à cette API."),
            ("memory.private_vault", (
                "rappelle-toi", "rappelle moi", "cherche dans ma mémoire",
                "retrouve dans ma mémoire", "que sais-tu de moi", "what do you remember",
            ), "La mémoire privée est désactivée tant que le coffre chiffré et le consentement ne sont pas opérationnels."),
            ("federation.sync", (
                "synchronise mes appareils", "synchronise mes données",
                "sync my devices", "sync my data",
            ), "La synchronisation fédérée n'est pas activée."),
            ("federation.revocation", (
                "révoque la confiance", "révoque ce pair", "révoque le pair",
                "revoke this peer", "revoke peer",
            ), "La révocation fédérée distante reste désactivée jusqu'à validation de l'autorité et du registre."),
            ("agents.execute", (
                "lance un agent", "démarre un agent", "exécute un agent",
                "run an agent", "start an agent",
            ), "L'exécution d'agents n'est pas encore raccordée à la politique CORE du serveur."),
            ("automation.termux", (
                "exécute cette commande", "exécute une commande", "ouvre whatsapp",
                "lance whatsapp", "ouvre l'application", "execute shell", "run shell",
            ), "L'automatisation système n'est pas exposée par cette API."),
        )
        for capability, prefixes, message in groups:
            if any(normalized.startswith(prefix) for prefix in prefixes):
                return capability, message
        return None

    def _capability_unavailable(self, text: str) -> dict:
        unavailable = self._unavailable_domain(text)
        if unavailable is None:
            raise ValueError("Capacité indisponible non identifiée.")
        capability, message = unavailable
        return {
            "status": "CAPABILITY_UNAVAILABLE",
            "capability": capability,
            "message": message,
            "orchestration_owner": "CORE",
        }

    def _web_research(self, text: str) -> dict:
        query = self.capabilities.plan_web_research(text)
        if query is None:
            raise ValueError("Requête de recherche Web invalide.")
        if not query.strip():
            return {
                "status": "CAPABILITY_UNAVAILABLE", "capability": "web.research",
                "message": "Précise le sujet à rechercher sur le Web.",
                "orchestration_owner": "CORE",
            }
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
            "message": (response.warning or "Aucune source exploitable n'a été obtenue; ORION ne présentera pas de réponse Web non vérifiée.") if not results else None,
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

    @staticmethod
    def _language_prompt(text: str, context) -> str:
        if context is None:
            return text
        if not isinstance(context, dict) or set(context) - {"conversation", "memories", "knowledge"}:
            raise ValueError("Contexte CORE invalide.")
        parts = ["Tu es le moteur linguistique subordonné d'ORION. Réponds en français par défaut."]
        limits = {"conversation": (6, 650), "memories": (3, 350), "knowledge": (4, 450)}
        for name, (max_items, max_content) in limits.items():
            items = context.get(name, [])
            if not isinstance(items, list) or len(items) > max_items:
                raise ValueError("Contexte CORE hors limites.")
            for item in items:
                if not isinstance(item, dict):
                    raise ValueError("Élément de contexte invalide.")
                if name == "conversation":
                    if set(item) != {"role", "content"} or item["role"] not in {"USER", "ASSISTANT", "ORION"}:
                        raise ValueError("Élément conversationnel invalide.")
                    content = item["content"]
                    if not isinstance(content, str) or len(content) > max_content:
                        raise ValueError("Message conversationnel hors limites.")
                    parts.append(f"[{item['role']}] {content}")
                else:
                    if set(item) != {"title", "content"}:
                        raise ValueError("Élément de connaissance invalide.")
                    title, value = item["title"], item["content"]
                    if (not isinstance(title, str) or len(title) > 120
                        or not isinstance(value, str) or len(value) > max_content):
                        raise ValueError("Élément de connaissance hors limites.")
                    label = "MÉMOIRE LOCALE" if name == "memories" else "CONNAISSANCE LOCALE"
                    parts.append(f"[{label}] {title}: {value}")
        parts.append("[DEMANDE UTILISATEUR] " + text)
        prompt = "\n".join(parts)
        if len(prompt) > 12000:
            raise ValueError("Contexte linguistique trop volumineux.")
        return prompt

    def execute(self, text: str, context=None) -> dict:
        if not isinstance(text, str) or not text.strip() or len(text) > 12000:
            raise ValueError("Le champ input doit contenir de 1 à 12000 caractères.")
        prepared_prompt = self._language_prompt(text, context) if context is not None else text
        route = self.classify(text)
        handler = self._routes[route]
        handler_input = prepared_prompt if route == "language.generate" else text
        with self.coordinator.slot(route, priority=0 if route == "calculator.simple" else 1):
            return handler(handler_input)

    def parse_document(self, file_name: str, data: bytes, mime_type: str | None = None) -> dict:
        if not isinstance(data, bytes) or not data or len(data) > 12 * 1024 * 1024:
            raise ValueError("Document vide ou supérieur à 12 Mio.")
        with self.coordinator.slot("documents.parse", priority=1):
            parsed = self.capabilities.parse_document(file_name, data, mime_type)
        extracted = parsed.get("status") == "extracted"
        return {
            "status": "COMPLETED" if extracted else "DOCUMENT_NOT_EXTRACTED",
            "capability": "documents.parse",
            "result": parsed,
            "orchestration_owner": "CORE",
        }

    def close(self) -> None:
        close = getattr(self.model, "close", None)
        if callable(close):
            close()

    def status(self) -> dict:
        return {"authority": "ORION_SERVER_CORE", "legacy_core_instantiated": False,
                "routes": sorted(self._routes), "scheduler": self.coordinator.status(),
                "resources": self.resource_snapshot(), "model": self.model_status()}
