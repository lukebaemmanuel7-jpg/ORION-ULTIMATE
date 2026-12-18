import hashlib
import socket
from unittest.mock import patch
from pathlib import Path
import pytest

from orion_knowledge_library import OrionKnowledgeLibrary
from orion_offline_book_library import OrionOfflineBookLibrary, REQUIRED_DISCIPLINES


def make_library(tmp_path):
    return OrionOfflineBookLibrary(OrionKnowledgeLibrary(tmp_path / "orion"))


def test_minimum_book_coverage_starts_as_missing(tmp_path):
    manager = make_library(tmp_path)
    status = manager.coverage()
    assert status["target_per_discipline"] == 1
    assert status["required_disciplines"] == len(REQUIRED_DISCIPLINES)
    assert status["covered_disciplines"] == 0
    assert status["complete"] is False


def test_import_requires_explicit_consent_and_valid_pdf(tmp_path):
    manager = make_library(tmp_path)
    pdf = b"%PDF-1.7\nORION TEST BOOK"
    with pytest.raises(PermissionError):
        manager.import_book("algebra.pdf", pdf, subject="mathematiques",
            title="Algebra", author="Test", source_url="https://example.org/algebra.pdf",
            license_name="CC BY", user_approved=False)
    result = manager.import_book("algebra.pdf", pdf, subject="mathematiques",
        title="Algebra", author="Test", source_url="https://example.org/algebra.pdf",
        license_name="CC BY", user_approved=True)
    assert result["offline_available"] is True
    status = manager.coverage()
    assert status["covered_disciplines"] == 1
    assert "mathematiques" not in status["missing_disciplines"]


def test_import_rejects_unknown_subject_and_bad_hash(tmp_path):
    manager = make_library(tmp_path)
    with pytest.raises(ValueError):
        manager.import_book("x.pdf", b"%PDF-1.7", subject="unknown",
            title="X", author="A", source_url="https://example.org/x.pdf",
            license_name="PD", user_approved=True)
    with pytest.raises(ValueError):
        manager.download_book(url="https://example.org/x.pdf", allowed_domains=("example.org",),
            expected_sha256="bad", filename="x.pdf", subject="mathematiques",
            title="X", author="A", license_name="PD", user_approved=True)


def test_coverage_rechecks_hash_and_rejects_paths_outside_books_root(tmp_path):
    manager = make_library(tmp_path)
    pdf = b"%PDF-1.7\nIntegrity checked book"
    result = manager.import_book(
        "integrity.pdf", pdf, subject="physique", title="Physics",
        author="Test", source_url="https://example.org/physics.pdf",
        license_name="CC BY", user_approved=True,
    )
    assert manager.coverage()["covered_disciplines"] == 1

    # A catalog entry cannot keep a book marked as verified after its bytes change.
    Path(result["path"]).write_bytes(b"X" * len(pdf))
    provisional = manager.coverage(verify_hashes=False)
    assert provisional["integrity_verified"] is False
    assert provisional["complete"] is False
    assert provisional["covered_disciplines"] == 1
    assert manager.coverage()["covered_disciplines"] == 0

    # A valid file and matching digest outside KNOWLEDGE/Books are not coverage.
    outside = tmp_path / "outside.pdf"
    outside.write_bytes(pdf)
    manifest = manager._read_manifest()
    manifest["books"][0]["local_path"] = str(outside)
    manager._write_manifest(manifest)
    assert manager.coverage()["covered_disciplines"] == 0


def test_book_catalog_failure_rolls_back_new_document_and_sidecar(tmp_path):
    manager = make_library(tmp_path)
    before = manager.manifest_path.read_bytes()
    pdf = b"%PDF-1.7\nRollback book"
    digest = hashlib.sha256(pdf).hexdigest()

    with patch.object(manager, "_write_manifest", side_effect=OSError("simulated catalog failure")):
        with pytest.raises(OSError):
            manager.import_book(
                "rollback.pdf", pdf, subject="chimie", title="Chemistry",
                author="Test", source_url="https://example.org/chemistry.pdf",
                license_name="CC BY", user_approved=True,
            )

    assert manager.manifest_path.read_bytes() == before
    assert list(manager.books_dir.glob("*rollback.pdf")) == []
    assert not (manager.library.metadata / f"{digest}.json").exists()


def test_download_uses_the_exact_public_ip_validated_by_dns(tmp_path):
    manager = make_library(tmp_path)
    payload = b"%PDF-1.7\nPinned HTTPS download"
    instances = []

    class FakeResponse:
        status = 200
        def __init__(self):
            self.remaining = payload
        def getheader(self, name):
            return str(len(payload)) if name == "Content-Length" else None
        def read(self, size):
            part, self.remaining = self.remaining[:size], self.remaining[size:]
            return part

    class FakeConnection:
        def __init__(self, hostname, address, timeout):
            self.args = (hostname, address, timeout)
            self.response = FakeResponse()
            self.request_args = None
            self.closed = False
            instances.append(self)
        def request(self, method, target, headers):
            self.request_args = (method, target, headers)
        def getresponse(self):
            return self.response
        def close(self):
            self.closed = True

    dns_answer = [
        (socket.AF_INET, socket.SOCK_STREAM, 6, "", ("93.184.216.34", 443))
    ]
    with (
        patch("orion_offline_book_library.socket.getaddrinfo", return_value=dns_answer) as resolve,
        patch("orion_offline_book_library._PinnedHTTPSConnection", FakeConnection),
    ):
        result = manager.download_book(
            url="https://example.org/file.pdf?download=1",
            allowed_domains=("example.org",),
            expected_sha256=hashlib.sha256(payload).hexdigest(),
            filename="pinned.pdf",
            subject="physique",
            title="Pinned PDF",
            author="Test",
            license_name="CC BY",
            user_approved=True,
        )

    resolve.assert_called_once_with("example.org", 443, type=socket.SOCK_STREAM)
    assert len(instances) == 1
    connection = instances[0]
    assert connection.args == ("example.org", "93.184.216.34", 20)
    assert connection.request_args[0:2] == ("GET", "/file.pdf?download=1")
    assert connection.closed is True
    assert Path(result["path"]).read_bytes() == payload
