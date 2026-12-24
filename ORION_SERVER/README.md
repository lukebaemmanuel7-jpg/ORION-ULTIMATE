# ORION SERVER

## Current state
- Preserved source mirror: 162 files, including 59 tests; exact Git blob SHA comparison against the approved source commit reports zero mismatches.
- New executable workspace: first server-side vertical slice implemented in `workspace/`.
- Canonical server CORE: `workspace/core/orchestrator.py`; legacy multi-lane CORE remains preserved but is not instantiated.
- Scheduler: one active top-level request plus at most one waiting; further requests receive HTTP 429.
- API: loopback-only HTTP, token-protected task/status/capability routes and bounded JSON input.
- Connected capabilities: existing deterministic calculator and knowledge-library status; optional localhost-only Qwen gateway.
- Automated GitHub Actions matrix added for Python 3.10–3.13; initial compile passed, one test mismatch was fixed, and rerun is pending.

## Documents
- [Architecture](ARCHITECTURE.md)
- [Canonical CORE decision](CORE_DECISION.md)
- [Module map](MODULE_MAP.md)
- [Dependency register](DEPENDENCIES.md)
- [Integration risks](INTEGRATION_RISKS.md)
- [Security baseline](SECURITY.md)
- [Portability contract](PORTABILITY.md)
- [Integration plan](INTEGRATION_PLAN.md)
- [Validation gates](VALIDATION.md)
- [Source inventory](SOURCE_INDEX.md)
- [Executable workspace guide](workspace/README.md)

## Start the development server
`PYTHONPATH=ORION_SERVER/workspace python ORION_SERVER/workspace/run_server.py`

Default binding is 127.0.0.1:8002. API token is stored locally at `ORION_HOME/secrets/api.token`; it is never printed or committed.

## Important limitation
The workspace is an initial portable Python server slice, not a completed ORION release. Research, memory, documents, Kiwix downloads, agents, sync, web client, APK, deployment automation and PC/Termux installation validation remain pending. Do not treat source preservation or CI configuration as proof that these capabilities are integrated.
