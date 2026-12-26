# CowAgent truncation utility provenance

Imported source: `agent/tools/utils/truncate.py`
Vendored path: `external/vendor/cowagent/agent/tools/utils/truncate.py`
Original repository: https://github.com/zhayujie/CowAgent
Pinned source commit: `d174b6c5be77666b5433b650ad324803958062ca`
Original Git blob SHA: `4518ab3832e6115b422af0eb73053da4fb0cc4be`
Original license: MIT; see `external/vendor/cowagent/LICENSE`.

The file is copied byte-for-byte. It provides head/tail truncation under independent line and UTF-8 byte limits, a structured result object, human-readable size formatting, and single-line truncation. It uses only Python standard-library imports (the `Literal` type is imported only under `TYPE_CHECKING`).

No dedicated truncation test file was found in the inspected upstream tree. This source has not been run against ORION tests, fuzzed, adapted, or integrated. Review boundary cases (zero/negative limits, trailing newlines, multibyte UTF-8, and oversized final lines) before reuse.
