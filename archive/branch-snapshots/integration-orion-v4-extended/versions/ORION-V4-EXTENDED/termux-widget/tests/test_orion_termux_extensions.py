from __future__ import annotations

import sys
import unittest
from dataclasses import dataclass
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

SERVER_DIR = Path(__file__).resolve().parents[1] / "server"
sys.path.insert(0, str(SERVER_DIR))

import orion_termux_extensions as extensions


class FakeCatalog:
    def __init__(self, library):
        self.library = library
        self.download_args = None

    def status(self):
        return {
            "available": True, "registered": 2, "verified": 1,
            "used_bytes": 1234, "automatic_storage_budget_bytes": 2 * 1024**3,
        }

    def catalogue(self, *, query, limit):
        return {"entries": [{"title": query, "size_bytes": 1024}][:limit]}

    def download(self, entry, **kwargs):
        self.download_args = (entry, kwargs)
        return {"verified": True, "sha256": "a" * 64}

    def close_reader(self):
        return None


class FakeReader:
    def __init__(self, catalog):
        self.catalog = catalog

    def status(self):
        return {"available": False, "engine": None, "error": "ModuleNotFoundError"}

    def search(self, query, *, sha256=None, limit=20):
        return {"results": [{"sha256": sha256 or "a" * 64, "path": "A.html", "title": query}]}

    def read_article(self, sha256, article_path):
        return {"sha256": sha256, "path": article_path, "title": "A", "text": "texte", "truncated": False}


@dataclass
class FakeResearchItem:
    title: str = "Source"
    snippet: str = "Extrait"
    canonical_url: str = "https://example.org/"
    collected_at: float = 1.0


@dataclass
class FakeResearchEvidence:
    level: str = "limited"


class FakeResearch:
    def __init__(self, *args, **kwargs):
        pass

    def search(self, query):
        return SimpleNamespace(
            query=query, from_cache=False, warning=None,
            results=(FakeResearchItem(),), evidence=FakeResearchEvidence(),
        )


class TermuxExtensionFacadeTests(unittest.TestCase):
    def setUp(self):
        self.patches = [
            patch.object(extensions, "OrionKnowledgeLibrary", return_value=object()),
            patch.object(extensions, "OrionKiwixCatalog", FakeCatalog),
            patch.object(extensions, "OrionKiwixNativeLibrary", FakeReader),
            patch.object(extensions, "WebResearchService", FakeResearch),
        ]
        for item in self.patches:
            item.start()
        self.addCleanup(self._stop_patches)
        self.service = extensions.OrionTermuxExtensions("/tmp/orion-test")

    def _stop_patches(self):
        for item in reversed(self.patches):
            item.stop()

    def test_status_reports_catalogue_and_optional_reader(self):
        result = self.service.kiwix_status()
        self.assertEqual(result["registered"], 2)
        self.assertEqual(result["verified"], 1)
        self.assertFalse(result["reader"]["available"])
        self.assertEqual(result["automatic_storage_budget_bytes"], 2 * 1024**3)

    def test_catalogue_limit_is_bounded(self):
        result = self.service.search_catalogue("physique", 500)
        self.assertEqual(result[0]["title"], "physique")

    def test_download_requires_explicit_user_approval_and_budget(self):
        entry = {"title": "Livre", "download_url": "https://download.kiwix.org/book.zim"}
        self.service.download(entry, 1024)
        sent_entry, kwargs = self.service.catalog.download_args
        self.assertIs(sent_entry, entry)
        self.assertTrue(kwargs["user_approved"])
        self.assertEqual(kwargs["confirmed_size_bytes"], 1024)
        self.assertEqual(kwargs["storage_budget_bytes"], 2 * 1024**3)

    def test_local_search_and_article_are_delegated(self):
        results = self.service.search_local("mathématiques")
        self.assertEqual(results[0]["title"], "mathématiques")
        article = self.service.read_article("a" * 64, "A.html")
        self.assertEqual(article["text"], "texte")

    def test_web_research_is_returned_without_persisting(self):
        result = self.service.search_web("physique quantique")
        self.assertEqual(result["query"], "physique quantique")
        self.assertEqual(result["results"][0]["canonical_url"], "https://example.org/")
        self.assertEqual(result["evidence"]["level"], "limited")


if __name__ == "__main__":
    unittest.main()
