# ORION SERVER — validation gates and evidence

## Executed V1 CI evidence
- Workflow: `.github/workflows/orion-server-validation.yml`.
- Successful baseline run: [#51622834072](https://github.com/lukebaemmanuel7-jpg/ORION-ULTIMATE/actions/runs/51622834072).
- Tested baseline commit: `b8eef9a6220f447a9f8977abe8c6c95c6c4966d2`.
- Matrix: Python 3.10, 3.11, 3.12 and 3.13 — all four jobs succeeded.
- Bytecode compilation succeeded on all four versions.
- 17 unit/API/integration tests succeeded on all four versions, including real imports of the preserved calculator and knowledge-library modules.

## V2 changes awaiting CI and Termux validation
- HTTP API now rejects unsupported PUT/PATCH/DELETE/OPTIONS methods with JSON 405 responses and an `Allow: GET, POST` header.
- HTTP request parsing rejects transfer-encoding, missing or duplicate content lengths, malformed lengths, oversized bodies, short reads and invalid JSON; internal exception types are not returned.
- Added HTTP contract tests for the hardened request behavior.
- Added the versioned DATA root initializer and tests for idempotence, preservation of existing files, symlink rejection, manifest validation and unsupported schema versions.
- Server composition initializes DATA before constructing the capability registry; the DATA FABRIC readiness is advertised as a capability.
- The new V2 test suite has not yet been executed by GitHub Actions or on Termux. Do not treat source creation as test evidence.

## Verified repository facts
- Source mirror contains 162 files; exact blob SHA comparison against the approved source commit reported zero mismatches.
- Server binding is loopback-only; protected routes require a local bearer token.
- One active request plus at most one waiting request is enforced by the canonical scheduler.
- Calculator and knowledge-library status are connected through lazy adapters. Qwen is optional and localhost-only.
- DATA initialization is non-destructive: it creates only the declared ORION-owned directories and schema manifest; unsupported schema migrations fail closed.

## Remaining validation
- Confirm V2 GitHub Actions matrix on Python 3.10–3.13.
- Run focused DATA and HTTP tests on Termux.
- Clean Termux or PC installation/start/stop/recovery.
- Memory encryption/key custody, durable conversation policy, document workflows, research, Kiwix acquisition, agents, sync, web UI and APK integrations.
- Full dependency/SBOM, dynamic import closure, security review and load testing.
- Windows support; the first PC target is Linux x86_64.
- Wheel packaging of preserved source adapters; current development execution is from the repository workspace.
