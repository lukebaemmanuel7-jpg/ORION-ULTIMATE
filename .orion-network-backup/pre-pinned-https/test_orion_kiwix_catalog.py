import hashlib
import json
from pathlib import Path

import socket
import pytest

from orion_knowledge_library import OrionKnowledgeLibrary
from orion_kiwix_catalog import OrionKiwixCatalog, KiwixConfirmationRequired, _SafeKiwixRedirect
import urllib.request


class FakeResponse:
    def __init__(self, body, status=200, headers=None):
        self.body = body
        self.status = status
        self.headers = headers or {}

    def __enter__(self):
        return self

    def __exit__(self, *_args):
        return False

    def read(self, size=-1):
        if size < 0:
            size = len(self.body)
        chunk, self.body = self.body[:size], self.body[size:]
        return chunk


class FakeOpener:
    def __init__(self, response):
        self.response = response

    def open(self, _request, timeout=20):
        return self.response


def make_manager(tmp_path, resolver=None):
    library = OrionKnowledgeLibrary(tmp_path / "orion")

    if resolver is None:
        def resolver(host, port, *, type=0):
            return [(socket.AF_INET, socket.SOCK_STREAM, 6, "", ("93.184.216.34", port))]

    return OrionKiwixCatalog(
        library, allowed_hosts=("example.org",), resolver=resolver
    )


def test_catalogue_parses_opds_metadata_and_zim_link(tmp_path, monkeypatch):
    manager = make_manager(tmp_path)
    feed = b"""<?xml version="1.0"?>
    <feed xmlns="http://www.w3.org/2005/Atom" xmlns:dc="http://purl.org/dc/terms/">
      <entry>
        <id>urn:uuid:test</id><title>Encyclopedia</title>
        <author><name>Editors</name></author><dc:language>eng</dc:language>
        <summary>Offline reference</summary>
        <link rel="http://opds-spec.org/acquisition/open-access"
              type="application/x-zim" href="https://example.org/books/test.zim"
              length="123456" hash="sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"/>
      </entry>
    </feed>"""
    monkeypatch.setattr("urllib.request.build_opener", lambda *_args: FakeOpener(FakeResponse(feed)))
    result = manager.catalogue("https://example.org/catalog")
    assert result["count"] == 1
    entry = result["entries"][0]
    assert entry["title"] == "Encyclopedia"
    assert entry["language"] == "eng"
    assert entry["size_bytes"] == 123456
    assert entry["sha256"] == "a" * 64
    assert entry["download_url"] == "https://example.org/books/test.zim"


def test_download_requires_explicit_approval_and_published_hash(tmp_path, monkeypatch):
    manager = make_manager(tmp_path)
    entry = {"download_url": "https://example.org/book.zim", "title": "Book"}
    with pytest.raises(PermissionError):
        manager.download(entry, user_approved=False)
    manager._fetch_checksum_metadata = lambda *_args, **_kwargs: (_ for _ in ()).throw(
        ValueError("No published checksum.")
    )
    with pytest.raises(ValueError, match="SHA-256"):
        manager.download(entry, user_approved=True)


def test_download_resumes_partial_zim_and_verifies_digest(tmp_path, monkeypatch):
    manager = make_manager(tmp_path)
    payload = b"ZIM\x04" + b"ORION-KIWIX-BOOK-CONTENT"
    digest = hashlib.sha256(payload).hexdigest()
    title = "Test Book"
    stem = "Test-Book-" + digest[:12]
    part = manager.books_dir / f"{stem}.zim.part"
    meta = manager.books_dir / f"{stem}.resume.json"
    split = 9
    part.write_bytes(payload[:split])
    meta.write_text(json.dumps({
        "url": "https://example.org/book.zim",
        "etag": '"v1"',
        "expected_sha256": digest,
    }))
    response = FakeResponse(
        payload[split:],
        status=206,
        headers={"Content-Range": f"bytes {split}-{len(payload)-1}/{len(payload)}", "ETag": '"v1"'},
    )
    monkeypatch.setattr("urllib.request.build_opener", lambda *_args: FakeOpener(response))
    entry = {
        "download_url": "https://example.org/book.zim",
        "title": title,
        "language": "eng",
        "sha256": digest,
        "size_bytes": len(payload),
    }
    result = manager.download(entry, user_approved=True)
    assert result["verified"] is True
    assert result["resumed"] is True
    assert Path(result["local_path"]).read_bytes() == payload
    assert not part.exists()
    assert not meta.exists()


def test_download_rejects_invalid_zim_signature(tmp_path, monkeypatch):
    manager = make_manager(tmp_path)
    payload = b"NOPE" + b"not a zim archive"
    digest = hashlib.sha256(payload).hexdigest()
    response = FakeResponse(payload, status=200, headers={})
    monkeypatch.setattr("urllib.request.build_opener", lambda *_args: FakeOpener(response))
    entry = {
        "download_url": "https://example.org/book.zim",
        "title": "Bad file",
        "sha256": digest,
        "size_bytes": len(payload),
    }
    with pytest.raises(ValueError, match="Signature ZIM"):
        manager.download(entry, user_approved=True)


def test_manifest_reports_only_existing_local_books(tmp_path, monkeypatch):
    manager = make_manager(tmp_path)
    manager._write_manifest({"schema": "ORION-KIWIX-V1", "books": [{
        "title": "Missing", "local_path": str(manager.books_dir / "missing.zim"),
        "verified": True, "sha256": "b" * 64,
    }]})
    status = manager.status()
    assert status["registered"] == 1
    assert status["verified"] == 1
    assert status["books"][0]["offline_available"] is False

def test_runtime_exposes_kiwix_operations_through_core(tmp_path):
    from orion_termux_runtime import OrionTermuxRuntime

    class Model:
        def health(self):
            return True

        def generate(self, _prompt):
            return "Réponse locale."

    runtime = OrionTermuxRuntime(
        tmp_path / "runtime",
        model=Model(),
        search_provider=type("Provider", (), {"search": lambda *_args: []})(),
    )
    try:
        status = runtime.status()
        routes = runtime.core.status()["routes"]
        assert "knowledge.kiwix.catalogue" in routes
        assert "knowledge.kiwix.download" in routes
        assert "knowledge.kiwix.open" in routes
        assert "knowledge.kiwix.search" in routes
        assert "knowledge.kiwix.article" in routes
        assert "knowledge.kiwix.auto_acquire" in routes
        assert status["kiwix_catalogue"]["opds"] is True
        assert "reader" in status["kiwix_library"]
        assert status["kiwix_catalogue"]["resumable_downloads"] is True
        assert status["kiwix_catalogue"]["sha256_required"] is True
        assert status["kiwix_catalogue"]["requires_kiwix_server"] is False
        assert status["kiwix_catalogue"]["automatic_storage_budget_bytes"] == 2 * 1024 * 1024 * 1024
    finally:
        runtime.close()

def test_catalogue_no_longer_launches_kiwix_server(tmp_path):
    manager = make_manager(tmp_path)
    with pytest.raises(RuntimeError, match="sans kiwix-serve"):
        manager.open_book("c" * 64)



def test_catalogue_rejects_non_https_and_unapproved_hosts(tmp_path, monkeypatch):
    library = OrionKnowledgeLibrary(tmp_path / "orion")
    manager = OrionKiwixCatalog(library, allowed_hosts=("example.org",))

    with pytest.raises(ValueError):
        manager._validate_url("http://example.org/catalog")

    with pytest.raises(PermissionError):
        manager._validate_url("https://attacker.invalid/catalog")

    def private_dns(host, port, *, type=0):
        return [(socket.AF_INET, socket.SOCK_STREAM, 6, "", ("10.0.0.1", port))]

    monkeypatch.setattr(socket, "getaddrinfo", private_dns)
    with pytest.raises(PermissionError):
        manager._validate_url("https://example.org/catalog")

    def public_dns(host, port, *, type=0):
        return [(socket.AF_INET, socket.SOCK_STREAM, 6, "", ("93.184.216.34", port))]

    monkeypatch.setattr(socket, "getaddrinfo", public_dns)
    assert manager._validate_url("https://example.org/catalog") == "example.org"

def test_redirect_handler_rejects_unapproved_host(tmp_path):
    manager = make_manager(tmp_path)
    handler = _SafeKiwixRedirect(manager._validate_url)
    request = urllib.request.Request("https://example.org/catalog")

    with pytest.raises(PermissionError, match="Hôte non autorisé"):
        handler.redirect_request(
            request, None, 302, "Found", {},
            "https://attacker.invalid/redirected.zim"
        )


def test_redirect_handler_accepts_approved_public_host(tmp_path):
    manager = make_manager(tmp_path)
    handler = _SafeKiwixRedirect(manager._validate_url)
    request = urllib.request.Request("https://example.org/catalog")

    redirected = handler.redirect_request(
        request, None, 302, "Found", {},
        "https://example.org/next"
    )
    assert redirected is not None
    assert redirected.full_url == "https://example.org/next"


def test_download_resolves_sha256_from_official_sidecar(tmp_path, monkeypatch):
    manager = make_manager(tmp_path)
    payload = b"ZIM\x04" + b"sidecar-checksum-fixture"
    digest = hashlib.sha256(payload).hexdigest()
    manager._fetch_checksum_metadata = lambda *_args, **_kwargs: {
        "sha256": digest, "size_bytes": len(payload)
    }
    response = FakeResponse(payload, status=200, headers={})
    monkeypatch.setattr("urllib.request.build_opener", lambda *_args: FakeOpener(response))
    result = manager.download({
        "download_url": "https://example.org/sidecar.zim",
        "title": "Sidecar book",
    }, user_approved=True)
    assert result["verified"] is True
    assert result["sha256"] == digest


def test_large_archive_requires_confirmation_of_exact_verified_size(tmp_path):
    manager = make_manager(tmp_path)
    manager._fetch_checksum_metadata = lambda *_args, **_kwargs: {
        "sha256": "d" * 64, "size_bytes": 300 * 1024 * 1024
    }
    with pytest.raises(KiwixConfirmationRequired) as error:
        manager.download({
            "download_url": "https://example.org/large.zim",
            "title": "Large book",
        }, user_approved=True)
    assert error.value.size_bytes == 300 * 1024 * 1024

def test_opds_custom_kiwix_namespace_exposes_size_and_digest(tmp_path, monkeypatch):
    manager = make_manager(tmp_path)
    feed = b"""<?xml version="1.0"?>
    <feed xmlns="http://www.w3.org/2005/Atom"
          xmlns:kiwix="https://kiwix.org/namespace/opds">
      <entry>
        <id>urn:uuid:custom</id><title>Reference</title>
        <kiwix:zimSize>987654</kiwix:zimSize>
        <kiwix:zimDigest type="sha256">bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb</kiwix:zimDigest>
        <link rel="http://opds-spec.org/acquisition/open-access"
              type="application/x-zim" href="https://example.org/reference.zim"/>
      </entry>
    </feed>"""
    monkeypatch.setattr("urllib.request.build_opener", lambda *_args: FakeOpener(FakeResponse(feed)))
    result = manager.catalogue("https://example.org/catalog")
    assert result["entries"][0]["size_bytes"] == 987654
    assert result["entries"][0]["sha256"] == "b" * 64


def test_checksum_metadata_reads_sha256_and_metalink_size(tmp_path, monkeypatch):
    manager = make_manager(tmp_path)
    digest = "c" * 64
    metalink = (
        '<metalink xmlns="urn:ietf:params:xml:ns:metalink"><file name="book.zim">'
        '<size>12345</size><hash type="sha-256">' + digest + '</hash></file></metalink>'
    ).encode()
    class SequenceOpener:
        def __init__(self):
            self.responses = [
                FakeResponse((digest + "  book.zim\\n").encode()),
                FakeResponse(metalink),
            ]

        def open(self, _request, timeout=20):
            return self.responses.pop(0)

    opener = SequenceOpener()
    monkeypatch.setattr("urllib.request.build_opener", lambda *_args: opener)
    result = manager._fetch_checksum_metadata("https://example.org/book.zim", timeout=20)
    assert result == {"sha256": digest, "size_bytes": 12345}
