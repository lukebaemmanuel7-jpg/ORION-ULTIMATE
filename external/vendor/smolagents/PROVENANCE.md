# smolagents selective intake

Upstream: `huggingface/smolagents`
Commit: `e31bf18292d54d7708759a6b026f88f7cf06b6cc`
Apache-2.0 LICENSE copied byte-for-byte (blob `261eeb9e9f8b2b4b0d119366dda99c6fd7d35c64`).

- `smolagents_utils/sanitize_for_rich.py` extracts the original `sanitize_for_rich` function from `src/smolagents/utils.py` (blob `281594a9db1662e7138e5fe9856e9f46f908c3f3`). It converts bytes and renders ASCII control characters visibly. Caveat: despite its upstream docstring, it does not escape Rich markup brackets; it is not a markup-injection/security sanitizer.
- `tests/test_sanitize_for_rich.py` is an ORION intake test, not an upstream test.
- The broader upstream utility module was not copied because it imports Jinja2 and contains unrelated agent helpers.

Tests have not been run. Source remains isolated.

- `smolagents_utils/extract_code_from_text.py` extracts the original standalone `extract_code_from_text` function from `src/smolagents/utils.py` (upstream blob `281594a9db1662e7138e5fe9856e9f46f908c3f3`). It uses regular expressions to collect text between caller-supplied delimiters. This is parsing only: it does not validate, sandbox or authorize extracted code.
- `tests/test_extract_code_from_text.py` is a local intake test, not an upstream test.
