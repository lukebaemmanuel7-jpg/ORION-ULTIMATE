import hashlib
import sys
import types

from orion_knowledge_library import OrionKnowledgeLibrary
from orion_kiwix_catalog import OrionKiwixCatalog
from orion_kiwix_native import OrionKiwixNativeLibrary


class FakeItem:
    def __init__(self, content, mimetype="text/html"):
        self.content = content
        self.size = len(content)
        self.mimetype = mimetype


class FakeEntry:
    def __init__(self, path, title, item):
        self.path = path
        self.title = title
        self._item = item

    def get_item(self):
        return self._item


class FakeArchive:
    payload = b"<html><head><title>Ignored</title><script>bad()</script></head><body><h1>Physique</h1><p>La physique et les ondes.</p></body></html>"

    def __init__(self, _path):
        self.article_count = 42
        self.media_count = 3
        self.metadata_keys = ["Title"]
        self.main_entry = None

    def __enter__(self):
        return self

    def __exit__(self, *_args):
        return False

    def get_metadata(self, _key):
        return "Encyclopédie scientifique"

    def get_entry_by_path(self, path):
        return FakeEntry(path, "Physique", FakeItem(self.payload))


class FakeQuery:
    def set_query(self, query):
        self.query = query
        return self


class FakeMatch:
    path = "A/Physique"
    title = "Physique"
    snippet = "Les ondes transportent de l'énergie."


class FakeSearch:
    def get_estimated_matches(self):
        return 1

    def get_results(self, _offset, _count):
        return [FakeMatch()]


class FakeSearcher:
    def __init__(self, _archive):
        pass

    def search(self, _query):
        return FakeSearch()


def install_fake_libzim(monkeypatch):
    package = types.ModuleType("libzim")
    package.__path__ = []
    reader = types.ModuleType("libzim.reader")
    search = types.ModuleType("libzim.search")
    reader.Archive = FakeArchive
    search.Query = FakeQuery
    search.Searcher = FakeSearcher
    monkeypatch.setitem(sys.modules, "libzim", package)
    monkeypatch.setitem(sys.modules, "libzim.reader", reader)
    monkeypatch.setitem(sys.modules, "libzim.search", search)


def make_native_library(tmp_path, monkeypatch):
    library = OrionKnowledgeLibrary(tmp_path / "orion")
    catalog = OrionKiwixCatalog(library, allowed_hosts=("example.org",))
    payload = b"ZIM\\x04native-reader-fixture"
    digest = hashlib.sha256(payload).hexdigest()
    archive_path = catalog.books_dir / "native-fixture.zim"
    archive_path.write_bytes(payload)
    catalog._write_manifest({"schema": "ORION-KIWIX-V1", "books": [{
        "title": "Encyclopédie scientifique", "local_path": str(archive_path),
        "sha256": digest, "size_bytes": len(payload), "verified": True,
        "offline_available": True,
    }]})
    install_fake_libzim(monkeypatch)
    return OrionKiwixNativeLibrary(catalog), digest


def test_native_reader_opens_orion_owned_archive_without_kiwix_server(tmp_path, monkeypatch):
    native, digest = make_native_library(tmp_path, monkeypatch)
    result = native.open_book(digest)
    assert result["native_reader"] is True
    assert result["requires_kiwix_server"] is False
    assert result["article_count"] == 42
    assert result["title"] == "Encyclopédie scientifique"


def test_native_reader_search_and_article_text_extraction(tmp_path, monkeypatch):
    native, digest = make_native_library(tmp_path, monkeypatch)
    results = native.search("ondes")
    assert results["count"] == 1
    assert results["results"][0]["sha256"] == digest
    article = native.read_article(digest, "A/Physique")
    assert "La physique et les ondes" in article["text"]
    assert "bad()" not in article["text"]


def test_native_reader_refuses_modified_archive(tmp_path, monkeypatch):
    native, digest = make_native_library(tmp_path, monkeypatch)
    record = native.catalog._read_manifest()["books"][0]
    from pathlib import Path
    Path(record["local_path"]).write_bytes(b"changed")
    import pytest
    with pytest.raises(ValueError, match="empreinte SHA-256"):
        native.open_book(digest)


def test_native_reader_degrades_cleanly_without_libzim(tmp_path, monkeypatch):
    package = types.ModuleType("libzim")
    monkeypatch.setitem(sys.modules, "libzim", package)
    monkeypatch.delitem(sys.modules, "libzim.reader", raising=False)
    monkeypatch.delitem(sys.modules, "libzim.search", raising=False)
    library = OrionKnowledgeLibrary(tmp_path / "orion")
    catalog = OrionKiwixCatalog(library, allowed_hosts=("example.org",))
    native = OrionKiwixNativeLibrary(catalog)
    assert native.status()["available"] is False
    assert native.status()["requires_kiwix_server"] is False



def test_native_reader_status_separates_catalogue_and_reader_capabilities(tmp_path, monkeypatch):
    package = types.ModuleType("libzim")
    monkeypatch.setitem(sys.modules, "libzim", package)
    monkeypatch.delitem(sys.modules, "libzim.reader", raising=False)
    monkeypatch.delitem(sys.modules, "libzim.search", raising=False)
    library = OrionKnowledgeLibrary(tmp_path / "orion")
    catalog = OrionKiwixCatalog(library, allowed_hosts=("example.org",))
    native = OrionKiwixNativeLibrary(catalog)

    status = native.status()

    assert status["catalog_storage_available"] is True
    assert status["opds_catalogue_supported"] is True
    assert status["download_service_available"] is True
    assert status["native_reader_available"] is False
    assert status["open_available"] is False
    assert status["search_available"] is False
    assert status["article_available"] is False
    assert status["state"] == "unavailable"
    assert status["requires_kiwix_server"] is False
