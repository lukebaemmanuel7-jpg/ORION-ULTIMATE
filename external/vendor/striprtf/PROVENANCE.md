# striprtf source provenance

- Upstream repository: https://github.com/joshy/striprtf
- Upstream commit: 3bf7d94328f54381b68ca38fe8a296e496d27232
- Upstream license: BSD-3-Clause
- License file: `LICENSE` (upstream blob `35d2671c877f82cc7f17fb0f188134be471eb344`)

## Byte-identical source files

| Upstream path | Vendored path | Upstream Git blob SHA |
|---|---|---|
| `striprtf/striprtf.py` | `external/vendor/striprtf/striprtf.py` | `19c0b283a68fee541d1290c8aa911f9ecaef7b61` |
| `striprtf/__init__.py` | `external/vendor/striprtf/__init__.py` | `8dee4bf82514a765d3b4052d8a8c9cc33a4114e1` |
| `striprtf/_version.py` | `external/vendor/striprtf/_version.py` | `26bde01d2123bf536567f3b2877b705427985614` |
| `tests/test_from_strings.py` | `external/vendor/striprtf/tests/test_from_strings.py` | `1925f286e292a68f84bd8b86529e8837cf58d8a0` |

The module converts RTF text into plain text. It handles selected RTF control words, code pages, Unicode escapes, links and basic table separators. It is not a full-fidelity RTF renderer or editor; formatting and complex structures are necessarily simplified.

The parser uses Python standard-library modules only (`re`, `codecs`). The copied upstream test file exercises in-memory RTF strings and does not require the upstream binary/text fixture corpus. The broader upstream test suite was inspected but not imported because it depends on a large fixture tree (including multi-megabyte RTF files); importing only a partial fixture-dependent suite would create misleading test coverage.

## Review notes and limits

- Input is untrusted document content. Apply ORION-owned input-size, time and memory limits before parsing.
- Output is extracted text, not verified document semantics. Validate downstream structured data independently.
- The parser has heuristic handling for malformed RTF and encoding directives; do not treat successful conversion as proof that all content was faithfully preserved.
- No CORE/runtime wiring, no ORION-side tests, no local syntax checks, no dependency installation, no Termux changes, no GitHub Actions, and no APK build were performed for this import.
