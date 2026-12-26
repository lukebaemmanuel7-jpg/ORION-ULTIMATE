# SenClaw security egress source provenance

Upstream repository: https://github.com/SenClaw/senclaw
Pinned upstream commit: `37105cdca9a6ca6416a8c84e1a0f1578250aacf7`
License: MIT (see `external/vendor/senclaw/LICENSE`)

| Vendored path | Upstream path | Upstream Git blob SHA | Purpose |
|---|---|---|---|
| `egress.rs` | `src/security/egress.rs` | `94bd0bc8d848f106c4a90d8638fa2bfb30b8a1e0` | Outbound-message gate with self-replication observation/block option, deterministic fan-out and per-recipient rate limits |
| `replication.rs` | `src/security/replication.rs` | `f70b8dbb1079bc56ad5c6c430113d9c6286f022a` | Text similarity scoring (BLEU/ROUGE-L/METEOR/containment) used by the egress gate |

Both source files are copied byte-for-byte from the pinned upstream commit. Re-fetch and Git blob SHA comparison are the source-identity check.

## Compatibility and safety limits

- This is an isolated source intake, not an ORION integration or an approved security boundary.
- The egress module requires the Rust `tracing` dependency; the replication module uses the Rust standard library.
- The source assumes every inbound message is recorded and every outbound channel path is gated. Missing even one send path defeats the protection.
- Self-replication weights are explicitly uncalibrated upstream and enforcement defaults to observation-only. Do not enable blocking without independent calibration and false-positive testing on representative ORION data.
- Fan-out and rate limits are deterministic but need ORION-specific policy, identity semantics, and channel coverage review before any use.
- No source tests, dependency resolution, compilation, platform validation, or runtime integration were performed in ORION as part of this copy.
