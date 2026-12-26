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


## Additional selective imports (continued)

6. CowAgent `agent/tools/mcp/tool_retrieval.py` — vendored at `external/vendor/cowagent/agent/tools/mcp/tool_retrieval.py`; upstream commit `d174b6c5be77666b5433b650ad324803958062ca`; blob SHA `b8f65c9302aa891e0927f3ab8de21df756198bfe`. Pure-Python cosine-similarity ranking for MCP tool vectors, finite-value/dimension checks, top-k selection, and explicit safe fallback metadata. Optional NumPy acceleration with pure-Python fallback. MIT license retained at vendor root; per-file provenance added.
7. PersonalClaw `src/personalclaw/acp/permission_authority.py` — vendored at `external/vendor/personalclaw/src/personalclaw/acp/permission_authority.py`; upstream commit `240ed3ea875452b6961424b0609a4730e8cae34a`; blob SHA `3e9a0cdcfe1aa12dedb437570e836a9ba2acfee8`. ACP-specific host permission authority: restrictive mode sanitization, command-aware tool screening, and explicit residual-gate coverage reporting. Uses Python standard-library imports only. MIT license retained at vendor root; per-file provenance added.

Both files are exact upstream copies. They are isolated source intake only: no CORE/runtime wiring, no ORION adaptation, and no ORION tests executed. The PersonalClaw module is ACP-specific and needs a dedicated behavioral/test audit before any reuse; CowAgent retrieval likewise needs unit tests and contract review before integration.


## Additional selective import: SenClaw context compression

8. SenClaw `src/context_compress/` — imported the original `mod.rs`, `array.rs`, `json.rs`, `log.rs`, and `tests.rs` into `external/vendor/senclaw/src/context_compress/`. The module provides structure-aware compression for large MCP JSON responses, long arrays and log output. It retains important rows (including anomalous/error rows), supports a lossless minification tier, and preserves full content for lossy compression. The original tests are included. All five Git blob SHAs were checked against upstream before import. MIT license and per-module provenance retained. Dependencies include serde/serde_json; the upstream `apply` function also calls SenClaw-specific workspace/configuration APIs and tracing, so it cannot be connected directly to ORION. Treat the pure compression logic as a candidate for adaptation only; no ORION runtime integration or tests were performed.
