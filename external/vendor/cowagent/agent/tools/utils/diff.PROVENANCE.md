# CowAgent diff utility provenance

Imported source: `agent/tools/utils/diff.py`
Vendored path: `external/vendor/cowagent/agent/tools/utils/diff.py`
Original repository: https://github.com/zhayujie/CowAgent
Pinned source commit: `d174b6c5be77666b5433b650ad324803958062ca`
Original Git blob SHA: `b73a0fe1f392bf3ddbec23ff174a683ece5dfcf8`
Original license: MIT; see `external/vendor/cowagent/LICENSE`.

The file is copied byte-for-byte and uses Python standard-library modules only (`difflib`, `re`, and `typing`). It contains line-ending normalization, whitespace-tolerant matching, occurrence counting, newline trimming, indentation re-anchoring, detection/removal of copied line-number gutters, and unified diff generation.

The inspected upstream tree contains a small test file for the first-changed-line behavior of `generate_diff_string`, but no dedicated comprehensive suite for the fuzzy-matching/edit helpers. No tests have been run in ORION. Because this code can influence future file edits, do not use it as an authorization or safety boundary; require unique-match checks, fresh file reads, diff review and transactional writes in any future adapter.
