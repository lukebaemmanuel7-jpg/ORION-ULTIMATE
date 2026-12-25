# ORION SERVER — validation gates and evidence

## V1 baseline evidence (historical)
- Workflow reference: `.github/workflows/orion-server-validation.yml`.
- Historical successful baseline run: [#51622834072](https://github.com/lukebaemmanuel7-jpg/ORION-ULTIMATE/actions/runs/51622834072).
- Tested baseline commit: `b8eef9a6220f447a9f8977abe8c6c95c6c4966d2`.
- Matrix: Python 3.10, 3.11, 3.12 and 3.13; all four historical jobs succeeded.
- Bytecode compilation and 17 unit/API/integration tests succeeded on all four versions.
- This is historical V1 evidence only; it is not evidence for V2.

## V2 — executed Termux evidence
- Tested commit: `681a4fa0940658a1e5a3a2eb8899c28c1cc45b27` on branch `orion-server-foundation`.
- Isolated Termux validation workspace; Python unit/API suite: **30 tests passed in 1.136 seconds**.
- Startup readiness was emitted only after the HTTP socket successfully bound.
- `GET /health`: HTTP 200; server identity reported `ORION-Server/0.2.0`.
- Authenticated `GET /v1/status` and `GET /v1/capabilities`: HTTP 200.
- `POST /v1/tasks` with the calculator request `calcule 2 + 2`: completed result 4, verified true, routed through `calculator.simple` under CORE orchestration.
- Protected `GET /v1/status` without a bearer token: HTTP 401.
- Persistence smoke check: marker file survived the server restart unchanged; SHA-256 `0b9b2d9ded5409a2949c97080adc6ab6c4641c3c87b25a3931c1b7e3fd459d52`.
- Token material remained in the private smoke-test directory with restrictive permissions; the token itself is intentionally not recorded here.

These results supersede the earlier statement that V2 had not been executed on Termux. They establish the tested V2 foundation and smoke path only; they do not establish full production readiness or PC portability.

## V2 implementation facts
- HTTP API rejects unsupported PUT/PATCH/DELETE/OPTIONS methods with JSON 405 responses and an `Allow: GET, POST` header.
- HTTP request parsing rejects transfer-encoding, missing or duplicate content lengths, malformed lengths, oversized bodies, short reads and invalid JSON; internal exception types are not returned.
- The versioned DATA root initializer is idempotent, preserves existing files, rejects symlinks, validates its manifest and fails closed on unsupported schema versions.
- Server composition initializes DATA before constructing the capability registry; DATA FABRIC readiness is advertised as a capability.
- Server binding is loopback-only; protected routes require a local bearer token.
- One active request plus at most one waiting request is enforced by the canonical scheduler.
- Calculator and knowledge-library status are connected through lazy adapters. Qwen is optional and localhost-only.
- DATA initialization is non-destructive: it creates only the declared ORION-owned directories and schema manifest; unsupported schema migrations fail closed.

## Remaining validation — not yet evidenced
- Clean Termux installation, start/stop and recovery from interrupted deployment.
- Clean Linux x86_64 PC installation/start/stop; Windows remains out of scope for the first PC target.
- Memory encryption/key custody, durable conversation policy, document workflows, research, Kiwix acquisition, agents, sync, web UI and APK integrations.
- Full dependency/SBOM review, dynamic import closure, independent security review and load testing.
- Wheel packaging of preserved source adapters; current development execution is from the repository workspace.

## Validation policy
- Do not launch GitHub Actions for this project.
- Do not compile the APK before the product's development, integration, testing, stabilization and freeze gates are complete.
- Keep server V1/V2 evidence separate from product V1–V10 evidence.
- Never promote a capability or release state based solely on source presence or tests that have not actually run.
