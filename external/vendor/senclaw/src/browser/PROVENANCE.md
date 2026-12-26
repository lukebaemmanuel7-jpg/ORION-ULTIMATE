# SenClaw HTML compressor provenance

Upstream repository: https://github.com/SenClaw/senclaw
Pinned upstream commit: `37105cdca9a6ca6416a8c84e1a0f1578250aacf7`
License: MIT (see `external/vendor/senclaw/LICENSE`)

| Vendored path | Upstream path | Upstream Git blob SHA | Purpose |
|---|---|---|---|
| `html_compressor.rs` | `src/browser/html_compressor.rs` | `93a88f37a1baaecd5e16fdef5401a42618e2af33` | Lightweight HTML-to-semantic-tree compression with interactive-element indexing |

The file is copied byte-for-byte from the pinned upstream commit. Re-fetch and Git blob SHA comparison are the source-identity check.

## Compatibility and safety limits

- Isolated source intake only; not connected to ORION browser actions or CORE.
- Requires Rust `serde` and `serde_json`; it uses a custom lightweight token parser rather than a standards-compliant HTML5 parser.
- Do not treat its element indices as authoritative browser selectors or use them to authorize clicks. Real browser state and element identity must be verified by the browser adapter.
- The parser's handling of malformed markup, quoted delimiters, entities, shadow DOM, dynamic content, and unusual HTML must be tested before reuse.
- Upstream unit tests are included in the copied source file, but were not executed in ORION. No compilation, dependency resolution, platform validation, or runtime integration was performed.
