# json_repair selective intake

Upstream: `mangiucugna/json_repair`
Commit: `d4df60d653c3ce5e39046de3f8d350a87d4009e4`
License: MIT; original LICENSE copied byte-for-byte (blob `9c43a360883dec4b3eea052d08b58fdf70cfbe21`).

- `src/json_repair/utils/string_file_wrapper.py` copied byte-for-byte to `src/json_repair/utils/string_file_wrapper.py` (blob `748f71d3ff2d4ee6f95dab80ccb517cffc5ed8e5`).
- `tests/utils/test_string_file_wrapper.py` copied byte-for-byte (blob `87511e52f132946907d99b5fe6c3c9173f395a69`).

The selected helper wraps a seekable text stream with chunk caching and string-like indexing/slicing, including tests for multibyte text, negative indices and slice behavior. It imports only the Python standard library; the copied tests use pytest.

Scope/cautions: this is a file-backed text reader, not a JSON repair/parser implementation. The upstream class also defines `__setitem__`; do not use that mutating method in ORION without a separate write-authority review. It expects a seekable text stream and its buffering/position behavior needs independent compatibility testing on supported Python versions.

The source and test files are exact upstream copies. No ORION tests, syntax checks, performance checks, or runtime integration were performed. Files remain isolated under `external/vendor/`; CORE is unchanged.
