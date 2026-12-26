# CowAgent — selected source component

Imported source file: `voice/webm_opus.py`
Original repository: https://github.com/zhayujie/CowAgent
Pinned source commit: `d174b6c5be77666b5433b650ad324803958062ca`
Original file blob: `7e4b2f01129f43aaac605eaeaf3a590a34fa2f50`
Original license: MIT; see adjacent `LICENSE`.

This is a selective vendoring of one standalone source module, not a full project import.
The module remuxes WebM/Matroska Opus audio into Ogg Opus without decoding and uses only
the Python standard library. It is kept isolated from ORION CORE pending independent
review, tests, and an explicit integration decision.


Additional imported source: `agent/tools/utils/truncate.py` — vendored at `external/vendor/cowagent/agent/tools/utils/truncate.py`. Upstream commit `d174b6c5be77666b5433b650ad324803958062ca`; blob SHA `4518ab3832e6115b422af0eb73053da4fb0cc4be`. Standalone Python utility for bounded head/tail output truncation and line truncation; standard-library imports only. See `agent/tools/utils/truncate.PROVENANCE.md`. No dedicated upstream truncation test file was found; no ORION tests or integration performed.


Additional imported source: `agent/tools/utils/diff.py` — vendored at `external/vendor/cowagent/agent/tools/utils/diff.py`. Upstream commit `d174b6c5be77666b5433b650ad324803958062ca`; blob SHA `b73a0fe1f392bf3ddbec23ff174a683ece5dfcf8`. Standard-library-only utilities for line-ending handling, fuzzy text matching, indentation-aware replacement helpers, line-number-gutter detection and unified diff generation. See `agent/tools/utils/diff.PROVENANCE.md`. Only a small upstream test file for first-changed-line reporting was found; comprehensive fuzzy-edit tests and all ORION tests remain outstanding.


Additional imported source: `agent/tools/utils/syntax_check.py` — vendored at `external/vendor/cowagent/agent/tools/utils/syntax_check.py`. Upstream commit `d174b6c5be77666b5433b650ad324803958062ca`; blob SHA `7927f71fd6008f57c812ab81cdb959524f1adf41`. In-process syntax triage for JSON/JSONC, YAML, TOML and Python with structured-data blocking vs source-code warnings. See `agent/tools/utils/syntax_check.PROVENANCE.md`. Optional YAML/TOML parser absence is treated as no error, not verified syntax; this must not be used as the sole write-safety gate.
