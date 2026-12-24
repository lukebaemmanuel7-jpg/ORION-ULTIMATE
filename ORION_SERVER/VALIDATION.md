# ORION SERVER — validation gates and evidence

## Current workspace CI
- Workflow: `.github/workflows/orion-server-validation.yml`.
- Matrix: Python 3.10, 3.11, 3.12 and 3.13.
- Steps: bytecode compilation, CORE/scheduler tests, token/auth tests and HTTP API contract tests.
- Initial run for commit `62b678b38dcb4d511c8b903cba50cf3c31051b03`: compilation passed; 13 of 14 tests passed on Python 3.11 and 3.12. One test fake did not implement the real model adapter's `available=False` contract. The CORE was hardened to return a clear unavailable result before invoking an unconfigured adapter; rerun on the next commit is required.

## Verified repository facts
- Source mirror contains 162 files; exact blob SHA comparison against the approved source commit reported zero mismatches.
- New workspace contains the first executable portable server/API vertical slice.
- Server binding is loopback-only; protected routes require a local bearer token.
- One active request plus at most one waiting request is enforced by the new canonical scheduler.
- Calculator and knowledge status are connected through lazy adapters. Qwen is optional and localhost-only.

## Not yet validated
- The follow-up CI run after the fix.
- Live Termux or PC clean install/start/stop/recovery.
- External research, memory encryption, document parsing, Kiwix acquisition, agents, sync, web UI and APK integrations.
- Full dependency/SBOM, dynamic import closure, security review and load testing.
- Windows support; the first PC target is Linux x86_64.
