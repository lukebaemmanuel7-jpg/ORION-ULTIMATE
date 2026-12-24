import hashlib
import http.client
import json
from pathlib import Path

import socket
import pytest

from orion_knowledge_library import OrionKnowledgeLibrary
from orion_kiwix_catalog import OrionKiwixCatalog, KiwixConfirmationRequired, _SafeKiwixRedirect, _PinnedHTTPSConnection
import orion_kiwix_catalog as kiwix_module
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


def test_mismatched_partial_metadata_does_not_reduce_storage_budget(tmp_path):
    manager = make_manager(tmp_path)
    payload = b"ZIM\x04" + b"new-book-content"
    digest = hashlib.sha256(payload).hexdigest()
    stem = "Budget-Book-" + digest[:12]
    part = manager.books_dir / f"{stem}.zim.part"
    meta = manager.books_dir / f"{stem}.resume.json"

    part.write_bytes(b"x" * 80)
    meta.write_text(json.dumps({
        "url": "https://example.org/another-book.zim",
        "expected_sha256": digest,
    }))

    entry = {
        "download_url": "https://example.org/book.zim",
        "title": "Budget Book",
        "sha256": digest,
        "size_bytes": 30,
    }

    with pytest.raises(ValueError, match="Plafond cumulatif"):
        manager.download(
            entry,
            policy_approved=True,
            storage_budget_bytes=100,
        )


def test_existing_valid_orphan_archive_is_recovered_before_budget_check(tmp_path):
    manager = make_manager(tmp_path)
    payload = b"ZIM\x04" + b"already-downloaded-book"
    digest = hashlib.sha256(payload).hexdigest()
    stem = "Recovered-Book-" + digest[:12]
    final_path = manager.books_dir / f"{stem}.zim"
    final_path.write_bytes(payload)

    entry = {
        "download_url": "https://example.org/recovered.zim",
        "title": "Recovered Book",
        "sha256": digest,
        "size_bytes": len(payload),
    }

    result = manager.download(
        entry,
        policy_approved=True,
        storage_budget_bytes=len(payload),
    )

    assert result["verified"] is True
    assert result["resumed"] is False
    assert Path(result["local_path"]) == final_path
    assert final_path.read_bytes() == payload

    manifest = manager._read_manifest()
    matching = [item for item in manifest["books"] if item.get("sha256") == digest]
    assert len(matching) == 1
    assert matching[0]["verified"] is True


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


def test_download_resumes_after_valid_intermediate_206_segment(tmp_path, monkeypatch):
    manager = make_manager(tmp_path)
    payload = b"ZIM\x04" + b"ORION-KIWIX-BOOK-CONTENT"
    digest = hashlib.sha256(payload).hexdigest()
    title = "Segmented Book"
    stem = "Segmented-Book-" + digest[:12]
    part = manager.books_dir / f"{stem}.zim.part"
    meta = manager.books_dir / f"{stem}.resume.json"
    split = 9
    middle = split + 7

    part.write_bytes(payload[:split])
    meta.write_text(json.dumps({
        "url": "https://example.org/book.zim",
        "etag": '"v1"',
        "expected_sha256": digest,
    }))

    first = FakeResponse(
        payload[split:middle],
        status=206,
        headers={
            "Content-Range": f"bytes {split}-{middle-1}/{len(payload)}",
            "Content-Length": str(middle - split),
            "ETag": '"v1"',
        },
    )
    monkeypatch.setattr("urllib.request.build_opener", lambda *_args: FakeOpener(first))

    entry = {
        "download_url": "https://example.org/book.zim",
        "title": title,
        "sha256": digest,
        "size_bytes": len(payload),
    }

    with pytest.raises(ValueError, match="Taille finale"):
        manager.download(entry, user_approved=True)

    assert part.read_bytes() == payload[:middle]

    second = FakeResponse(
        payload[middle:],
        status=206,
        headers={
            "Content-Range": f"bytes {middle}-{len(payload)-1}/{len(payload)}",
            "Content-Length": str(len(payload) - middle),
            "ETag": '"v1"',
        },
    )
    monkeypatch.setattr("urllib.request.build_opener", lambda *_args: FakeOpener(second))

    result = manager.download(entry, user_approved=True)
    assert result["verified"] is True
    assert result["resumed"] is True
    assert Path(result["local_path"]).read_bytes() == payload
    assert not part.exists()
    assert not meta.exists()


def test_download_uses_private_regular_global_lock(tmp_path, monkeypatch):
    import os
    import stat

    manager = make_manager(tmp_path)
    called = []

    def fake_download(entry, **kwargs):
        called.append(True)
        lock_stat = manager.download_lock_path.stat()
        assert stat.S_ISREG(lock_stat.st_mode)
        assert stat.S_IMODE(lock_stat.st_mode) == 0o600
        return {"verified": True}

    monkeypatch.setattr(manager, "_download_locked", fake_download)
    result = manager.download({}, user_approved=True)

    assert result["verified"] is True
    assert called == [True]


def test_download_global_lock_serializes_concurrent_threads(tmp_path):
    import threading
    import time
    from concurrent.futures import ThreadPoolExecutor

    manager = make_manager(tmp_path)
    first_entered = threading.Event()
    second_attempting = threading.Event()
    second_entered = threading.Event()
    release_first = threading.Event()
    state_lock = threading.Lock()
    active = 0
    maximum_active = 0
    calls = []

    def fake_download(entry, **kwargs):
        nonlocal active, maximum_active

        with state_lock:
            active += 1
            maximum_active = max(maximum_active, active)
            calls.append(entry["id"])

        if entry["id"] == "first":
            first_entered.set()
            if not release_first.wait(timeout=5):
                raise TimeoutError("Le premier téléchargement n'a pas été libéré.")
        else:
            second_entered.set()

        with state_lock:
            active -= 1

        return {"verified": True, "id": entry["id"]}

    manager._download_locked = fake_download

    def run_second():
        second_attempting.set()
        return manager.download({"id": "second"}, user_approved=True)

    with ThreadPoolExecutor(max_workers=2) as executor:
        first = executor.submit(
            manager.download, {"id": "first"}, user_approved=True
        )

        try:
            assert first_entered.wait(timeout=3), (
                "Le premier téléchargement n'est pas entré dans sa section protégée."
            )

            second = executor.submit(run_second)
            assert second_attempting.wait(timeout=3), (
                "Le second thread n'a pas commencé sa tentative."
            )

            time.sleep(0.2)
            assert not second_entered.is_set(), (
                "Le second téléchargement est entré avant la libération du verrou."
            )
        finally:
            release_first.set()

        assert first.result(timeout=5) == {
            "verified": True, "id": "first"
        }
        assert second.result(timeout=5) == {
            "verified": True, "id": "second"
        }

    assert maximum_active == 1
    assert sorted(calls) == ["first", "second"]


def test_download_rejects_symlink_global_lock(tmp_path, monkeypatch):
    manager = make_manager(tmp_path)
    target = tmp_path / "outside-lock-target"
    target.write_text("untouched")
    manager.download_lock_path.symlink_to(target)

    with pytest.raises(OSError):
        manager.download({}, user_approved=True)

    assert target.read_text() == "untouched"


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
    assert status["verified"] == 0
    assert status["used_bytes"] == 0
    assert status["books"][0]["file_present"] is False
    assert status["books"][0]["offline_available"] is False


def test_manifest_counts_corrupt_archive_storage_without_covering_subject(tmp_path):
    manager = make_manager(tmp_path)
    archive = manager.books_dir / "corrupt.zim"
    payload = b"not a valid ZIM archive"
    archive.write_bytes(payload)

    manager._write_manifest({"schema": "ORION-KIWIX-V1", "books": [{
        "title": "Corrupt archive",
        "local_path": str(archive),
        "verified": True,
        "sha256": "b" * 64,
        "size_bytes": len(payload),
        "subjects": ["physique"],
    }]})

    status = manager.status()

    assert status["registered"] == 1
    assert status["verified"] == 0
    assert status["used_bytes"] == len(payload)
    assert status["subjects_covered"] == []
    assert status["books"][0]["file_present"] is True
    assert status["books"][0]["offline_available"] is False

def test_physical_usage_counts_orphan_zim_and_partial_files(tmp_path):
    manager = make_manager(tmp_path)
    orphan = manager.books_dir / "orphan.zim"
    partial = manager.books_dir / "interrupted.zim.part"
    orphan.write_bytes(b"ZIM\\x04" + b"orphan")
    partial.write_bytes(b"partial-download")

    usage = manager._manifest_archive_usage([])

    assert usage["used_bytes"] == orphan.stat().st_size + partial.stat().st_size
    assert usage["covered"] == set()
    assert usage["valid_records"] == []


def test_physical_usage_does_not_follow_symlink_archives(tmp_path):
    manager = make_manager(tmp_path)
    outside = tmp_path / "outside.zim"
    outside.write_bytes(b"external archive")
    link = manager.books_dir / "linked.zim"

    try:
        link.symlink_to(outside)
    except (OSError, NotImplementedError):
        pytest.skip("Les liens symboliques ne sont pas disponibles.")

    usage = manager._manifest_archive_usage([])

    assert usage["used_bytes"] == 0


def test_physical_usage_deduplicates_manifest_archive_paths(tmp_path):
    manager = make_manager(tmp_path)
    archive = manager.books_dir / "duplicate.zim"
    payload = b"ZIM\\x04" + b"archive"
    archive.write_bytes(payload)
    record = {
        "title": "Duplicate",
        "local_path": str(archive),
        "verified": True,
        "sha256": hashlib.sha256(payload).hexdigest(),
        "size_bytes": len(payload),
        "subjects": ["physique"],
    }

    usage = manager._manifest_archive_usage([record, record])

    assert usage["used_bytes"] == len(payload)
    assert usage["covered"] == {"physique"}
    assert len(usage["valid_records"]) == 2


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
        reader_status = status["kiwix_library"]["native_reader"]
        assert reader_status["catalog_storage_available"] is True
        assert reader_status["opds_catalogue_supported"] is True
        assert reader_status["download_service_available"] is True
        assert isinstance(reader_status["native_reader_available"], bool)
        assert reader_status["open_available"] is reader_status["native_reader_available"]
        assert reader_status["search_available"] is reader_status["native_reader_available"]
        assert reader_status["article_available"] is reader_status["native_reader_available"]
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

def test_https_connection_uses_pinned_ip_and_original_tls_hostname(monkeypatch):
    connected_to = []
    tls_names = []

    class FakeSocket:
        def settimeout(self, _timeout):
            pass

        def setsockopt(self, *_args):
            pass

        def connect(self, address):
            connected_to.append(address)

        def close(self):
            pass

    class FakeTLSContext:
        def wrap_socket(self, sock, *, server_hostname):
            tls_names.append(server_hostname)
            return sock

    def fake_socket(family, socktype, proto):
        assert family == socket.AF_INET
        assert socktype == socket.SOCK_STREAM
        return FakeSocket()

    def forbidden_create_connection(*_args, **_kwargs):
        raise AssertionError("Une seconde résolution DNS est interdite.")

    monkeypatch.setattr(socket, "socket", fake_socket)
    monkeypatch.setattr(socket, "create_connection", forbidden_create_connection)

    connection = _PinnedHTTPSConnection(
        "example.org",
        addresses=[
            (socket.AF_INET, socket.SOCK_STREAM, 6, "",
             ("93.184.216.34", 443))
        ],
        timeout=5,
        context=FakeTLSContext(),
    )
    connection.connect()

    assert connected_to == [("93.184.216.34", 443)]
    assert tls_names == ["example.org"]
    connection.close()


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
