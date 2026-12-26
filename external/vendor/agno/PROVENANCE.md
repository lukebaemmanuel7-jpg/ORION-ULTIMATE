# Agno selective intake

Upstream: `agno-agi/agno`
Commit: `9e592534ac610099476f37b0f8a1a7fd3332a54f`
License: Apache-2.0; original LICENSE copied byte-for-byte (blob `51032f045aafc8732c072ed31aa96f2994f29081`).

- `agno/utils/markdown.py`: byte-for-byte copy of `libs/agno/agno/utils/markdown.py` (blob `f746f57b11a3e23aae70bdd2752b48b78e21ca47`). Dependency-free Markdown fence tracking.
- `agno/knowledge/chunking/page_helpers.py`: original pure helper section extracted from `libs/agno/agno/knowledge/chunking/page.py` (blob `7124cf187c22265ac07fde325bdf2cd3e276424b`): heading cleanup, page intro extraction, section splitting, page-kind classification and long-section splitting. Imports narrowed to the vendored fence helper; the Agno base classes, Document/embedder coupling and complete chunker class are intentionally not included.
- `tests/unit/utils/test_markdown_fences.py`: byte-for-byte upstream tests (blob `f89249381125899fd4efda68f94b393784a4e534`).
- `tests/test_page_helpers.py`: locally authored intake tests, not upstream tests.

Tests have not been run. Source remains isolated; no runtime integration or device changes.
