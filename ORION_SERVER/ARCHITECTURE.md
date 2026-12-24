# ORION SERVER — architecture baseline

## Runtime layers
1. **Host adapters** — OS, filesystem roots, process lifecycle, model process, device/resource probes. Platform-specific code stays behind interfaces.
2. **Transport/API** — loopback-first HTTP API, authentication, request limits, health/status endpoints. Browser UI and APK are clients, not authorities.
3. **CORE** — canonical identity, intent classification, admission control, policy checks, routing, sequential execution, result validation and final response.
4. **Capability services** — memory, knowledge/Kiwix, research, documents, scientific computation, model gateway, skills/agents, automation, synchronization.
5. **Persistence** — explicit data roots, versioned schemas, integrity checks, recovery and export/import.
6. **Clients** — web console, Termux Widget, Android APK integration.

## Request lifecycle
Request → authenticate → CORE classify → policy/consent gate → admit (one active + one waiting) → select one capability → execute → validate evidence/result → persist only when authorized → CORE response.

## Authority boundaries
- Qwen is a language engine, never ORION's identity or policy authority.
- Specialist agents cannot grant themselves capabilities or bypass CORE.
- Web/UI clients cannot call arbitrary shell commands or choose arbitrary filesystem paths.
- Memory writes, large downloads, automation, microphone/camera, sync and external side effects require explicit permission appropriate to the action.

## Module layout target
- server/ — portable application entry point and lifecycle
- core/ — CORE orchestration and policy
- adapters/ — Termux, Linux/PC, Android bridge adapters
- services/ — domain capability services
- api/ — authenticated transport and schemas
- persistence/ — repositories, migrations, recovery
- clients/web/ — web client (kept separate from server authority)
- ops/ — install, health, backup and diagnostics
- tests/ — unit, contract, integration and portability tests

This is the target boundary map, not a claim that these directories are already implemented.
