from agno.knowledge.chunking.page_helpers import _heading_only, _sections, _split_long, clean_heading, page_intro, page_kind

def test_heading_intro_and_kind():
    assert clean_heading("Title (/docs/a)", page_title=True) == "Title"
    assert clean_heading("Section [#anchor]") == "Section"
    assert page_intro("# Title\n\nFirst paragraph.\nSecond line.\n\nLater.") == "First paragraph. Second line."
    assert page_intro("# Title\n\n## Heading\n") == ""
    assert page_kind("reference/api") == "reference"
    assert page_kind("examples/demo") == "example"
    assert page_kind("guides/setup") == "guide"

def test_sections_ignore_headings_inside_fences():
    text = "# Page\n\nIntro.\n\n## Code\n\n```md\n## literal\n```\n\n## Next\n\nBody."
    sections = _sections(text, 2)
    assert len(sections) == 3
    assert "## literal" in sections[1][1]
    assert sections[2][0][-1] == "Next"

def test_heading_only_detection():
    assert _heading_only("# One\n## Two")
    assert not _heading_only("# One\ntext")

def test_long_split_preserves_content_and_fences():
    body = "Intro\n\n```python\n" + "\n".join("line " + str(i) + " " + "x"*90 for i in range(60)) + "\n```"
    parts = _split_long(body, 700)
    assert len(parts) > 1
    assert all(sum(1 for line in p.splitlines() if line.startswith("```")) % 2 == 0 for p in parts)
    joined = "\n".join(parts)
    assert all(("line " + str(i) + " ") in joined for i in range(60))
