# ORION SERVER — integration risks found during static inspection

These are concrete integration concerns observed in the selected source excerpts. They are not claims that the source implementations are defective in their original hosts.

## R1 — Multiple orchestration authorities
The repository contains Python, Kotlin and TypeScript CORE/router implementations. The server must select one canonical CORE and expose other platform variants only through explicit adapters or client contracts. Running all as peers would create conflicting routing and permission authorities.

## R2 — Python CORE has separate model and operation coordinators
The inspected `termux-runtime/orion_core.py` initializes both `coordinator` and `operation_coordinator` as separate `HeavyTaskCoordinator` instances, with comments describing independent lanes. This can admit overlapping model and non-model work. The current ORION architecture requires one global top-level admission policy (one active request and at most one waiting request). Reconcile this before using the class as the server's final scheduler; preserve the existing implementation unchanged in the source mirror.

## R3 — Model gateway is injected, not supplied by CORE
The Python `OrionCore` constructor requires a model object. A portable model gateway adapter, health/readiness contract, cancellation behavior and resource-aware selection must be wired by the host. Do not treat CORE construction alone as a working local-model runtime.

## R4 — Specialist execution requires host services
The inspected Kotlin `OrionAgentOrchestrator` deliberately requires injected executor, authorization policy and durable task store; it has no in-memory production fallback. Integration must supply all three and test atomic claims, batch enqueue and crash recovery.

## R5 — Platform-specific code is mixed with portable domain logic
Selected Termux modules use POSIX file locking (`fcntl`); Android classes depend on Android SDK, ML Kit and WorkManager. Isolate these behind host adapters. Do not import Android dependencies into the server process or assume POSIX locks exist on every PC OS.

## R6 — Existing Termux web console is not the portable API
The inspected `orion_termux_web.py` is a loopback-only console with a deliberately restricted control surface. It is a useful host/client reference, but it is not yet a versioned API contract for browser and APK clients.

## R7 — Scientific routing needs deterministic service integration
The inspected Python CORE returns `DETERMINISTIC_SERVICE_REQUIRED` when the THOTH facet is selected without a deterministic service. The server must connect the scientific engine explicitly and validate results; a model response is not a substitute for deterministic calculation.

## R8 — Dependency portability is not proven
The sync/keyring paths require `cryptography`; native Kiwix is optional. Platform-specific wheel availability, native build requirements, key custody and Windows compatibility are not proven. Termux and PC Linux should be the first supported profiles; expand only after tests.

## Required disposition
Resolve R1–R8 in the relevant integration stage and add tests. Do not silently patch the source mirror; implement fixes in the server workspace with source provenance and regression tests.
