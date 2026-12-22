"""Optional, bounded Kiwix and Web-research services for the V4 Termux bridge.

All writes remain explicit: catalogue lookup is read-only, ZIM acquisition requires
an authenticated POST representing a user click, and research results are transient.
"""
from __future__ import annotations

from dataclasses import asdict
from typing import Any

from orion_knowledge_library import OrionKnowledgeLibrary
from orion_kiwix_catalog import OrionKiwixCatalog, KiwixConfirmationRequired
from orion_kiwix_native import OrionKiwixNativeLibrary
from orion_web_research import (
    BingRssProvider,
    CompositeSearchProvider,
    DuckDuckGoHtmlProvider,
    WebResearchService,
)


class OrionTermuxExtensions:
    def __init__(self, orion_home: str):
        self.library = OrionKnowledgeLibrary(orion_home)
        self.catalog = OrionKiwixCatalog(self.library)
        self.reader = OrionKiwixNativeLibrary(self.catalog)
        self.research = WebResearchService(
            CompositeSearchProvider([BingRssProvider(), DuckDuckGoHtmlProvider()]),
            max_results=5,
            cache_ttl_seconds=300,
        )

    def kiwix_status(self) -> dict[str, Any]:
        catalog = self.catalog.status()
        reader = self.reader.status()
        return {
            **catalog,
            "reader": reader,
            "automatic_storage_budget_bytes": 2 * 1024 * 1024 * 1024,
        }

    def search_catalogue(self, query: str, limit: int = 30) -> list[dict[str, Any]]:
        result = self.catalog.catalogue(query=query, limit=max(1, min(int(limit), 50)))
        return result.get("entries", [])

    def download(self, entry: dict[str, Any], confirmed_size_bytes: int | None = None) -> dict[str, Any]:
        return self.catalog.download(
            entry,
            user_approved=True,
            confirmed_size_bytes=confirmed_size_bytes,
            max_bytes=8 * 1024 * 1024 * 1024,
            timeout=120,
            storage_budget_bytes=2 * 1024 * 1024 * 1024,
        )

    def search_local(self, query: str, sha256: str | None = None, limit: int = 20) -> list[dict[str, Any]]:
        return self.reader.search(query, sha256=sha256, limit=max(1, min(int(limit), 30))).get("results", [])

    def read_article(self, sha256: str, article_path: str) -> dict[str, Any]:
        return self.reader.read_article(sha256, article_path)

    def search_web(self, query: str) -> dict[str, Any]:
        result = self.research.search(query)
        return {
            "query": result.query,
            "from_cache": result.from_cache,
            "warning": result.warning,
            "results": [asdict(item) for item in result.results],
            "evidence": asdict(result.evidence) if hasattr(result.evidence, "__dataclass_fields__") else result.evidence,
        }

    def close(self) -> None:
        self.catalog.close_reader()
