from orion_knowledge_library import OrionKnowledgeLibrary
from orion_kiwix_catalog import OrionKiwixCatalog
import pytest


def manager(tmp_path):
    library = OrionKnowledgeLibrary(tmp_path / "orion")
    catalog = OrionKiwixCatalog(library, allowed_hosts=("example.org",))
    catalog._validate_url = lambda _url: "example.org"
    return catalog


def test_selector_matches_missing_subject_and_uses_preapproved_policy(tmp_path):
    catalog = manager(tmp_path)
    entry = {
        "title": "Physics Reference Encyclopedia",
        "author": "Editors",
        "language": "eng",
        "description": "A reference guide to physics, mechanics and waves.",
        "size_bytes": 1024,
        "sha256": "a" * 64,
        "download_url": "https://example.org/physics.zim",
    }
    catalog.catalogue = lambda **_kwargs: {"entries": [entry]}
    captured = {}

    def fake_download(selected, **kwargs):
        captured.update(kwargs)
        return {
            "title": selected["title"],
            "verified": True,
            "sha256": selected["sha256"],
            "size_bytes": selected["size_bytes"],
        }

    catalog.download = fake_download
    result = catalog.auto_acquire({"missing_disciplines": ["physique", "mathematiques"]})
    assert result["automatic_selection"] is True
    assert result["sequential"] is True
    assert result["selected"][0]["subjects"] == ["physique"]
    assert captured["policy_approved"] is True
    assert captured["selected_subjects"] == ["physique"]


def test_auto_download_rejects_exceeding_global_storage_ceiling(tmp_path):
    catalog = manager(tmp_path)
    with pytest.raises(ValueError, match="(?i)plafond cumulatif"):
        catalog.download(
            {
                "download_url": "https://example.org/book.zim",
                "title": "Too large for policy",
                "sha256": "e" * 64,
                "size_bytes": 2048,
            },
            policy_approved=True,
            storage_budget_bytes=1024,
        )


def test_auto_selector_rejects_invalid_item_count(tmp_path):
    catalog = manager(tmp_path)
    with pytest.raises(ValueError):
        catalog.auto_acquire({"missing_disciplines": []}, max_items=99)

def test_missing_manifest_archive_does_not_consume_storage_budget(tmp_path):
    catalog = manager(tmp_path)
    catalog._write_manifest({
        "schema": "ORION-KIWIX-V1",
        "books": [{
            "title": "Missing archive", "sha256": "b" * 64,
            "size_bytes": 2 * 1024 * 1024 * 1024 - 100,
            "verified": True,
            "local_path": str(catalog.books_dir / "not-present.zim"),
            "subjects": ["physique"],
        }],
    })

    usage = catalog._manifest_archive_usage(catalog._read_manifest()["books"])
    status = catalog.status()

    assert usage["used_bytes"] == 0
    assert usage["covered"] == set()
    assert usage["valid_records"] == []
    assert status["verified"] == 0
    assert status["used_bytes"] == 0
    assert status["books"][0]["file_present"] is False
    assert status["books"][0]["offline_available"] is False


def test_auto_acquire_tries_replacement_after_download_failure(tmp_path):
    catalog = manager(tmp_path)
    first = {
        "title": "A Physics Reference",
        "language": "eng",
        "description": "Physics reference guide.",
        "size_bytes": 1024,
        "sha256": "a" * 64,
        "download_url": "https://example.org/a.zim",
    }
    second = {
        **first,
        "title": "B Physics Reference",
        "sha256": "b" * 64,
        "download_url": "https://example.org/b.zim",
    }
    catalog.catalogue = lambda **_kwargs: {"entries": [first, second]}

    calls = []

    def fake_download(entry, **kwargs):
        calls.append(entry["title"])
        if entry is first:
            raise OSError("simulated download failure")
        return {
            "title": entry["title"],
            "verified": True,
            "sha256": entry["sha256"],
            "size_bytes": entry["size_bytes"],
        }

    catalog.download = fake_download
    result = catalog.auto_acquire(
        {"missing_disciplines": ["physique"]},
        max_items=2,
    )

    assert calls == ["A Physics Reference", "B Physics Reference"]
    assert len(result["selected"]) == 2
    assert len(result["downloaded"]) == 1
    assert result["downloaded"][0]["title"] == "B Physics Reference"
    assert any("OSError" in item for item in result["skipped"])
