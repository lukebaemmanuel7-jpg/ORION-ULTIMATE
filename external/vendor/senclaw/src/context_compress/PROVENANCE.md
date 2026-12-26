# Source provenance

- Upstream project: https://github.com/SenClaw/senclaw
- Upstream commit: `37105cdca9a6ca6416a8c84e1a0f1578250aacf7`
- License: MIT; see `external/vendor/senclaw/LICENSE`.
- Intake: exact byte-for-byte copies of the original Rust module and its unit tests.
- Upstream paths and Git blob SHAs:
  - `src/context_compress/mod.rs` — `0a4ceec83f3b5ad0226e5ee65442594ce9e87190`
  - `src/context_compress/array.rs` — `97dce40c6f837a6db00f5828f74a70376a66084c`
  - `src/context_compress/json.rs` — `804236157ce62ed90e346d158124db2da91f7da6`
  - `src/context_compress/log.rs` — `e881d67c552b4e2cb8e8985d36550607bc4023f5`
  - `src/context_compress/tests.rs` — `81d18e25828d4d8b96a06d940e7c97d99b1d06c5`
- Scope: structure-aware compression of large MCP JSON results, long arrays and recognizable logs; preserves full source data for lossy paths and has a lossless JSON-minification tier.
- Dependencies: `serde`, `serde_json`; the upstream `apply` seam also references SenClaw-specific control-plane/workspace/configuration APIs and `tracing`.
- ORION status: isolated source intake only. The pure compression logic is a candidate for adaptation; `apply` is not portable as-is. No runtime wiring or ORION tests performed.
