from smolagents_utils.sanitize_for_rich import sanitize_for_rich

def test_none_and_bytes():
    assert sanitize_for_rich(None) == ""
    assert sanitize_for_rich(b"ok\xff") == "ok\ufffd"

def test_control_characters_and_whitespace():
    assert sanitize_for_rich("a\x01b\n\t\r\x7f") == "a\\x01b\n\t\r\\x7f"

def test_other_values():
    assert sanitize_for_rich(42) == "42"
