# ORION selective source intake — 2026-12-26

This record tracks source files copied unchanged from upstream projects into isolated vendor folders.
No copied component is wired into ORION CORE or declared production-ready.

| Upstream | Original path | Vendored path | Purpose | License |
|---|---|---|---|---|
| CowAgent | `voice/webm_opus.py` | `external/vendor/cowagent/voice/webm_opus.py` | WebM/Opus to Ogg/Opus remux | MIT |
| CowAgent | `agent/memory/chunker.py` | `external/vendor/cowagent/agent/memory/chunker.py` | Memory text chunking and section splitting | MIT |
| PersonalClaw | `src/personalclaw/knowledge/chunking.py` | `external/vendor/personalclaw/src/personalclaw/knowledge/chunking.py` | Knowledge/document chunking | MIT |
| PersonalClaw | `src/personalclaw/context_segmentation.py` | `external/vendor/personalclaw/src/personalclaw/context_segmentation.py` | Context-window segmentation | MIT |
| SenClaw | `src/memory/chunker.rs` | `external/vendor/senclaw/src/memory/chunker.rs` | Rust memory chunking alternative | MIT |

Each vendor folder contains its upstream license and provenance metadata with pinned source commit and original Git blob SHA.
The copied source contents were re-fetched from ORION after import and their Git blob SHAs matched upstream.
This confirms byte-identical source content for the listed files, not functional correctness.

## Deliberately not imported in this pass

- Modules whose imports require substantial project-specific runtime or dependency graphs.
- Android/device-control and shell-execution tools, pending security and consent-boundary review.
- Components with overlapping behavior where the best implementation has not yet been selected.
- Projects or files whose licensing is unclear or incompatible with the intended use.

## Validation status

- Source identity and byte-level Git blob SHA: verified for the listed source files.
- License/provenance files: included.
- Syntax checks, unit tests, dependency resolution, platform compatibility and runtime integration: not yet performed.
- ORION CORE: unchanged.
