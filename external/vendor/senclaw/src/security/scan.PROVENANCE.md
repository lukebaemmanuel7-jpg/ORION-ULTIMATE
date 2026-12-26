# SenClaw pre-install security scanner provenance

Upstream repository: https://github.com/SenClaw/senclaw
Pinned upstream commit: `37105cdca9a6ca6416a8c84e1a0f1578250aacf7`
License: MIT (see `external/vendor/senclaw/LICENSE`)

| Vendored path | Upstream path | Upstream Git blob SHA | Purpose |
|---|---|---|---|
| `scan.rs` | `src/security/scan.rs` | `15de7ec6f14cd762f4803bca2d770c0de27d202d` | Static triage of plugin, skill and Space App staged content/manifests |
| `text.rs` | `src/util/text.rs` | `198c286f632e9b861c88992680e54f7467d33437` | Required UTF-8-safe truncation helper used by scanner evidence |

Both files are copied byte-for-byte from the pinned upstream commit. Re-fetch and Git blob SHA comparison are the source-identity check.

## Compatibility and safety limits

- Isolated source intake only. This is a static pattern/structure scanner, not a sandbox, malware detector, execution monitor, or proof that a package is safe.
- The scanner's caller must still enforce the returned Allow/Warn/Block decision before any code is enabled or executed. A missing or bypassed call site defeats it.
- False negatives are possible for obfuscated, encoded, generated, indirect, or previously unknown behavior; false positives are also possible.
- Requires Rust `regex`, `serde`, and `serde_json`; the scanner also depends on the included UTF-8 truncation helper.
- Upstream inline tests are present in `scan.rs` (37 tests). They have not been run in ORION. No compilation, dependency resolution, fuzzing, platform validation, or runtime integration was performed.
