# ORION — Consolidation review of supplied Python prototypes
**Date:** 2026-12-13  
**Working branch:** `integration/orion-consolidation-20261213`  
**Review status:** Architecture audit completed; runtime implementation not claimed by this document.  
**Protected:** `main` and `integration/orion-finalization-20261212` remain untouched.

## Executive decision

Do not transplant the supplied Python project as a second ORION runtime. Its strongest contributions are architectural patterns that should be implemented through the existing Kotlin CORE, Android adapters and Termux runtime. The repository already has overlapping foundations for model routing, adaptive resource selection, memory, document processing, mission planning, capability permissions, Android–Termux pairing and synchronization.

The objective remains one ORION identity, one policy-owning CORE, governed memory and platform-specific execution adapters.

## Prototype-by-prototype decisions

| Supplied item | Useful idea | Finding / blocker | Decision and existing target |
|---|---|---|---|
| `core/orion_graph.py` | Draft–critique–revise workflow | Critique termination depends on the literal word “parfait”; no iteration bound; finalizer returns the old draft without incorporating critique; fixed OpenAI provider | Reuse bounded review cycles in `OrionMasterAgent` / `OrionAgentPlanBuilder`; use structured verdicts, maximum attempts, cancellation and the existing model gateway |
| `interface/server.py` WebSocket | Bidirectional live transport | Calls the synchronous engine before splitting the finished answer into words; this is not model-token streaming; global engine is shared; no session/auth/origin/backpressure contract | Optional transport adapter only; connect to CORE streaming events and existing Android–Termux trust boundary |
| `modules/orion_rag.py` | PDF/text ingestion and semantic retrieval | Remote OpenAI embeddings by default; no provenance in returned passages; no update/delete/session filters or ingestion bounds; duplicate Chroma store risk | Extend existing document pipeline and knowledge/search ports; require source/page metadata, bounded ingestion, session and access filters, deletion and local-embedding fallback |
| `engines/orion_sandbox.py` | Time-bounded execution | Not a security sandbox: inherits process identity, filesystem, environment and network permissions; timeout does not isolate data or capabilities | Reject as a security boundary. Any future code execution needs host-level isolation and least privilege; disable network by default and impose CPU, memory, file and output limits |
| HTML “CORE ULTIMATE” | HUD styling and chat layout | User/model content is appended through `innerHTML` (XSS); no robust connection lifecycle; hard-coded `ws://localhost`; fragments can be attached to the wrong message | Preserve the native Android UI as primary; use safe text nodes, message IDs, reconnect/backoff and correct ws/wss transport if a web client is later required |
| `engines/orion_resilience.py` | Retry, cooldown and provider fallback | Placeholder key is truthy; remote result is explicitly simulated; retry wraps both local and fallback path; no provider-specific error classification | Implement through the existing `OrionModelGatewayRouter` / adaptive broker; bounded timeouts, cancellation, health state and local-first fallback; never report a simulated answer as inference |
| `main.py` background startup | Separate server and automation startup | `while True: pass` burns CPU; daemon threads can disappear at process exit; imports are unused; no coordinated shutdown or health readiness | Do not adopt. Use existing Termux process supervisor and explicit lifecycle/health checks |
| `core/orion_env.py` | Hardware/platform profiles | Android commonly reports Linux via `platform.system()`; total RAM alone is insufficient; model names and thresholds are hard-coded | Extend runtime capability profile using available RAM, pressure, thermal state, CPU and installed model inventory |
| `engines/orion_local_llm.py` | Provider-neutral local inference interface | Creates a second `llama_cpp.Llama` instance; no Ollama timeout; broad exception hides details; model path is relative | Use the existing model gateway and Termux-managed llama-server; do not create a parallel model lifecycle |
| `modules/orion_p2p.py` | Offload expensive tasks to a PC | Scans only a guessed IPv4 range; hostname resolution may not yield the LAN interface; no authentication/TLS/peer trust; unbounded POST; default port 8001 conflicts with supplied PC launcher port 8000 | High-value future capability. Extend the existing authenticated federation/bridge design; use explicit pairing, signed peer identity, encrypted transport, bounded payloads and service discovery. No unauthenticated subnet scanning |
| PC installer | Convenient workstation bootstrap | Linux-only Ollama install; remote shell script piped directly to shell; installs large overlapping frameworks; no pinned versions or Windows support | Produce separate, reproducible Windows/Linux installers later; dependency groups and checksum/version checks; never install a second orchestration stack by default |
| Termux installer | Mobile bootstrap | Builds `llama-cpp-python` separately from the already-managed `llama-server`; installs heavy optional packages together; no version lock or compatibility validation | Keep the repository's non-destructive Termux installer and existing llama-server contract; optional voice/PDF/OCR dependencies remain opt-in |
| Vision PC endpoint | Offload image understanding | Snippet assumes `app` exists and uses `base64` without showing its import; shared fixed temp filename; no size/type validation or auth; no cleanup on all failure paths | Reuse validated image/document pipeline and secure node transport; per-request temporary files, strict byte limits and image signature validation |

## Existing capabilities that should be extended, not duplicated

Repository inspection on the working branch identified:
- `OrionMasterAgent` and `OrionAgentPlanBuilder` for dependency-aware orchestration.
- `OrionModelGatewayRouter`, `AdaptiveModelBroker` and resource-aware model policies for local-first inference and fallback.
- `OrionAgentPersonaCatalog` for descriptive persona metadata; availability is correctly tied to registered executable adapters.
- Existing memory, knowledge, document parsing/OCR, encrypted backup and Android–Termux synchronization foundations.
- Termux-managed Qwen/llama.cpp startup, adaptive model selection, health checks and a localhost-only bridge.
- Capability registry and permission checks for governed tool execution.

These findings are based on repository source inspection. They do not establish that every feature is device-verified or operational in the same build.

## Prioritized implementation sequence

### P0 — Baseline and integrity
1. Keep `main` and the protected baseline unchanged.
2. Maintain one reviewable integration branch and PR.
3. Record source files, tests and evidence before each implementation change.
4. Reuse existing passing test evidence; run only focused tests for touched code.

### P1 — CORE orchestration and specialists
1. Audit current specialist adapter contracts and catalogue availability.
2. Add bounded critique/revision as a CORE planning policy, not as a second graph runtime.
3. Require structured task outcomes, iteration caps, cancellation and explicit failure states.
4. Add specialists only when a real adapter, test and permission contract exist.

### P2 — Model resilience and runtime profiles
1. Unify provider health and fallback in the existing model router.
2. Add provider-specific timeouts, cancellation, cooldown and diagnostics.
3. Extend runtime profiling with available RAM, pressure, thermal severity, CPU and actual model inventory.
4. Preserve the current adaptive Termux Qwen server as the local inference authority.

### P3 — Document knowledge
1. Extend the current document pipeline instead of adding a second Chroma memory.
2. Preserve document identity, page/chunk provenance and source references in retrieval results.
3. Add bounded ingestion, session/access filtering, deduplication, update and deletion.
4. Prefer local embeddings when available; remote embeddings must remain optional and explicit.

### P4 — Secure multi-device node
1. Reuse existing pairing, peer trust, replay protection and encrypted synchronization contracts.
2. Define a dedicated task-offload message contract with task allowlists and strict payload limits.
3. Authenticate and authorize both peers before any task or file transfer.
4. Start with low-risk read-only tasks; require explicit approval for consequential actions.
5. Test loss of connectivity, replay, malformed payloads, unauthorized peers and duplicate task delivery.

### P5 — Streaming, vision and voice
1. Define CORE events and message IDs before implementing a WebSocket adapter.
2. Stream provider output only when the underlying gateway supports real streaming.
3. Reuse validated image/document processing and clearly distinguish OCR from semantic vision.
4. Keep Android-native voice adapters and confirmation policies; voice/persona styling does not create separate identities.

### P6 — Platform completion
1. Complete APK build, installation and end-to-end checks on the target Infinix.
2. Validate Termux start/stop/restart, real Qwen inference, memory continuity and bridge lifecycle.
3. Build and validate Windows runtime when the PC is available.
4. Verify cross-device task handoff and recovery before calling the ecosystem complete.

## Acceptance gates

A capability is not “complete” merely because a class, endpoint, UI label or installer exists. Report each as:
- **DESIGNED** — contract and boundaries documented.
- **IMPLEMENTED** — connected to the real CORE/runtime.
- **UNIT-TESTED** — focused automated tests pass.
- **DEVICE-VERIFIED** — observed on the named target device.
- **INCOMPLETE** — a provider, permission, persistence, lifecycle or platform requirement remains.

No PR merge, main-branch update, or destructive replacement is authorized by this review.
