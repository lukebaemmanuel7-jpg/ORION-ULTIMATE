import pytest

from markdown_helpers import code_escape, parseBoolValue


@pytest.mark.parametrize(("value", "expected"), [
    ("true", True), ("YES", True), ("y", True), ("on", True), ("1", True),
    ("false", False), ("NO", False), ("n", False), ("off", False),
    ("0", False), ("none", False),
])
def test_parse_bool_value_strings(value, expected):
    assert parseBoolValue(value) is expected


def test_parse_bool_value_preserve_none():
    assert parseBoolValue(None, preserve_none=True) is None
    assert parseBoolValue("none", preserve_none=True) is None


def test_parse_bool_value_non_strings():
    assert parseBoolValue(1) is True
    assert parseBoolValue(0) is False
    assert parseBoolValue(None) is False


def test_parse_bool_value_invalid_modes():
    with pytest.raises(ValueError):
        parseBoolValue("perhaps")
    assert parseBoolValue("perhaps", fail_on_errors=False) is None


def test_code_escape():
    assert code_escape('&<tag>') == '&amp;&lt;tag&gt;'
    assert code_escape('plain') == 'plain'
