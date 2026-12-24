# ORION SERVER

## Purpose
Portable server foundation developed first on Termux and intended to run on a PC without changing ORION's identity or CORE authority.

## Source preservation
The exact selected source files are preserved under [source/](source/) with their original relative paths. Do not edit these snapshots in place. Integrations must be implemented in the server workspace and reference source provenance.

## Current status
- Source collection: 77 selected files copied and verified by Git blob SHA.
- Classification and architecture: documented in this workspace.
- Integration: not yet implemented.
- Build/runtime validation: not yet performed for this workspace.

## Documents
- [Architecture](ARCHITECTURE.md)
- [Module map](MODULE_MAP.md)
- [Dependency and compatibility register](DEPENDENCIES.md)
- [Security and permissions](SECURITY.md)
- [Termux-to-PC portability](PORTABILITY.md)
- [Integration plan](INTEGRATION_PLAN.md)
- [Validation gates](VALIDATION.md)

## Rule
CORE is the single orchestration authority. Engines and agents are subordinate capabilities. One active top-level task and at most one waiting task; execution remains sequential unless a future, explicitly reviewed design changes that constraint.
