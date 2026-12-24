# ORION SERVER — validation gates and evidence

## Executed CI evidence
- Workflow: `.github/workflows/orion-server-validation.yml`.
- Successful run: [#51622834072](https://github.com/lukebaemmanuel7-jpg/ORION-ULTIMATE/actions/runs/51622834072).
- Tested commit: `b8eef9a6220f447a9f8977abe8c6c95c6c4966d2`.
- Matrix: Python 3.10, 3.11, 3.12 and 3.13 — all four jobs succeeded.
- Bytecode compilation succeeded on all four versions.
- 17 unit/API/integration tests succeeded on all four versions, including real imports of the preserved calculator and knowledge-library modules.
- The initial failing test was corrected by making CORE explicitly return `CAPABILITY_UNAVAILABLE` when no model adapter is configured. Token-file handling was also hardened against symlinks and overly broad POSIX permissions.

## Verified repository facts
- Source mirror contains 162 files; exact blob SHA comparison against the approved source commit reported zero mismatches.
- New workspace contains the first executable portable server/API vertical slice.
- Server binding is loopback-only; protected routes require a local bearer token.
- One active request plus at most one waiting request is enforced by the new canonical scheduler.
- Calculator and knowledge-library status are connected through lazy adapters. Qwen is optional and localhost-only.

## Not yet validated
- Clean Termux or PC installation/start/stop/recovery.
- External research, memory encryption, document parsing, Kiwix acquisition, agents, sync, web UI and APK integrations.
- Full dependency/SBOM, dynamic import closure, security review and load testing.
- Windows support; the first PC target is Linux x86_64.
- Wheel packaging of the preserved source adapters; current development execution is from the repository workspace.
