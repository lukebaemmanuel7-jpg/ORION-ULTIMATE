# ORION SERVER

## Purpose
Portable server foundation developed first on Termux and intended to run on a PC with full supported capabilities. The browser interface and APK connect as clients/adapters.

## Source preservation
Exact selected source files, their direct internal dependencies, build manifests and selected tests are preserved under [source/](source/) at original relative paths. Treat this tree as an immutable reference; implement integrations in `workspace/`.

## Status
- Source mirror: 162 files total — 103 non-test source/configuration/documentation files and 59 preserved tests.
- Source integrity: zero Git blob SHA mismatches against the approved source commit.
- Organization: architecture, module map, dependency register, security baseline, portability contract, integration plan, validation gates and workspace domain skeleton are present.
- Integration: not yet complete.
- Build/test execution on this new workspace: not yet performed.

## Documents
- [Architecture](ARCHITECTURE.md)
- [Module map](MODULE_MAP.md)
- [Dependency and compatibility register](DEPENDENCIES.md)
- [Integration risks](INTEGRATION_RISKS.md)
- [Security and permissions](SECURITY.md)
- [Termux-to-PC portability](PORTABILITY.md)
- [Integration plan](INTEGRATION_PLAN.md)
- [Validation gates](VALIDATION.md)
- [Complete source inventory](SOURCE_INDEX.md)

## Rule
CORE is the single orchestration authority. One active top-level task and at most one waiting task. All engines, agents and external adapters remain subordinate to CORE. Preserve source snapshots; never claim integration or validation without evidence.
