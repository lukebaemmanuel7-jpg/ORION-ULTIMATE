from smolagents_utils.extract_code_from_text import extract_code_from_text

def test_extracts_multiple_matching_blocks():
    text = "before\n<code>one()</code>\nmiddle\n<code>two()</code>\nafter"
    assert extract_code_from_text(text, ("<code>", "</code>")) == "one()\n\ntwo()"

def test_returns_none_when_no_block_exists():
    assert extract_code_from_text("plain text", ("<code>", "</code>")) is None

def test_keeps_multiline_content():
    text = "<code>first()\nsecond()</code>"
    assert extract_code_from_text(text, ("<code>", "</code>")) == "first()\nsecond()"
