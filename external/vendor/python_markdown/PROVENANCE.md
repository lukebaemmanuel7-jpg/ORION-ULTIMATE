# Python-Markdown selected helper intake

Upstream: `Python-Markdown/markdown`
Commit: `48f9be52ca0fb33b69d9e5ee57bf1a9c5a959711`
License: BSD-3-Clause; original `LICENSE.md` copied byte-for-byte (upstream blob `6249d60ce6f8a9a2a48a0314150cf0997a4a9962`).

- `parseBoolValue` and `code_escape` were extracted unchanged from `markdown/util.py` (upstream file blob `29ffa247de8a6432653f26abb235d669093c232f`) into `markdown_helpers.py`.
- `tests/test_markdown_helpers.py` is locally authored intake coverage; it is not an upstream test file.

Both functions use only Python built-ins. `parseBoolValue` parses common textual boolean forms with explicit invalid-input behavior. `code_escape` HTML-escapes ampersands and angle brackets for code text; it is not a general HTML sanitizer and must not be used to sanitize arbitrary markup or attributes.

The extracted function bodies preserve upstream logic; their enclosing module context and project integration were not copied. No ORION tests or runtime integration were performed. Files remain isolated.
