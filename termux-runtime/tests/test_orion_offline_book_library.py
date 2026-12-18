import hashlib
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
    pdf = b"%PDF-1.7\\nIntegrity checked book"
    result = manager.import_book(
        "integrity.pdf", pdf, subject="physique", title="Physics",
        author="Test", source_url="https://example.org/physics.pdf",
        license_name="CC BY", user_approved=True,
    )
    assert manager.coverage()["covered_disciplines"] == 1

    # A catalog entry cannot keep a book marked as verified after its bytes change.
    Path(result["path"]).write_bytes(b"%PDF-1.7\\nmodified after import")
    assert manager.coverage()["covered_disciplines"] == 0

    # A valid file and matching digest outside KNOWLEDGE/Books are not coverage.
    outside = tmp_path / "outside.pdf"
    outside.write_bytes(pdf)
    manifest = manager._read_manifest()
    manifest["books"][0]["local_path"] = str(outside)
    manager._write_manifest(manifest)
    assert manager.coverage()["covered_disciplines"] == 0
