# CowAgent syntax-check utility provenance

Imported source: `agent/tools/utils/syntax_check.py`
Vendored path: `external/vendor/cowagent/agent/tools/utils/syntax_check.py`
Original repository: https://github.com/zhayujie/CowAgent
Pinned source commit: `d174b6c5be77666b5433b650ad324803958062ca`
Original Git blob SHA: `7927f71fd6008f57c812ab81cdb959524f1adf41`
Original license: MIT; see `external/vendor/cowagent/LICENSE`.

The file is copied byte-for-byte. It performs in-process syntax checks for JSON, JSONC, YAML (optional PyYAML), TOML (optional `tomllib`) and Python (`ast`); it distinguishes blocking structured-data failures from source-code warnings and compares old/new source validity.

The upstream test file `tests/test_syntax_gate.py` was inspected but not copied: it tests the full CowAgent Write/Edit integration and imports other project modules, so it is not a standalone test for this utility. Important limitation: missing PyYAML or `tomllib` causes that format's checker to return no error, so `None` can mean unchecked rather than verified. Do not treat this module as a complete validator or sole write-safety barrier. No ORION tests, adaptation, or integration performed.
