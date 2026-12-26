import os
from types import SimpleNamespace

import safe_path


def test_safe_join_normal_relative_path():
    assert safe_path.safe_join("root", "docs/report.txt") == "root/docs/report.txt"


def test_safe_join_rejects_parent_traversal():
    assert safe_path.safe_join("root", "../outside.txt") is None
    assert safe_path.safe_join("root", "docs/../../outside.txt") is None


def test_safe_join_rejects_absolute_paths():
    assert safe_path.safe_join("root", "/etc/passwd") is None
    assert safe_path.safe_join("root", "//server/share") is None


def test_safe_join_ignores_empty_components_and_empty_base():
    assert safe_path.safe_join("root", "", "docs", "") == "root/docs"
    assert safe_path.safe_join("", "docs/report.txt") == "./docs/report.txt"


def test_safe_join_rejects_configured_alternate_separator(monkeypatch):
    monkeypatch.setattr(safe_path, "_os_alt_seps", ["\\"])
    assert safe_path.safe_join("root", "docs\\report.txt") is None


def test_safe_join_rejects_windows_device_names(monkeypatch):
    monkeypatch.setattr(safe_path, "os", SimpleNamespace(name="nt", path=os.path))
    assert safe_path.safe_join("root", "docs/CON.txt") is None
    assert safe_path.safe_join("root", "NUL") is None


def test_safe_join_allows_windows_device_names_on_posix(monkeypatch):
    monkeypatch.setattr(safe_path, "os", SimpleNamespace(name="posix", path=os.path))
    assert safe_path.safe_join("root", "CON.txt") == "root/CON.txt"
