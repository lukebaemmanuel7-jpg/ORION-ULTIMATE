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
    with pytest.raises(ValueError, match="plafond cumulatif"):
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

def test_manual_download_also_obeys_cumulative_storage_ceiling(tmp_path):
    catalog = manager(tmp_path)
    catalog._write_manifest({
        "schema": "ORION-KIWIX-V1",
        "books": [{
            "title": "Already stored", "sha256": "b" * 64,
            "size_bytes": 2 * 1024 * 1024 * 1024 - 100,
            "verified": True, "local_path": str(catalog.books_dir / "not-present.zim"),
        }],
    })
    with pytest.raises(ValueError, match="Plafond cumulatif"):
        catalog.download(
            {
                "download_url": "https://example.org/another.zim",
                "title": "Manual acquisition",
                "sha256": "c" * 64,
                "size_bytes": 2048,
            },
            user_approved=True,
        )
