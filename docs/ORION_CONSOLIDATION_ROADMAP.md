# ORION — Consolidation Roadmap

**Working branch:** `integration/orion-consolidation-20261213`  
**Protected baseline:** `integration/orion-finalization-20261212`  
**Main:** no direct changes and no merge without explicit authorization.

## Objective

Consolidate the strongest ideas from the supplied Python prototypes into the existing Kotlin CORE and Android/Termux runtimes. Preserve one ORION identity, one policy-owning CORE, governed memory, provider-neutral engines and platform-specific adapters.

## Repository facts observed during consolidation

The current baseline already contains:
- A central conversation CORE with injected model, memory, knowledge and search ports.
- A dependency-aware Master Agent executor with bounded task counts, retries, result limits and dependency validation.
- Three real built-in specialist adapters: conversation, memory and research.
- A capability registry and permission-gated skill automation; mutating skills require confirmation.
- A resource-aware model-routing foundation and adaptive local model broker.
- An image pipeline contract with file-signature checks, bounded input, OCR and optional semantic-understanding adapters.
- Planning, document parsing/OCR, web research, portable encrypted backup/recovery and Android–Termux synchronization/security foundations.

These existing components are the integration targets. Do not add parallel Python implementations of the same CORE responsibilities.

## Consolidation decisions

| Supplied prototype | Decision | Existing ORION integration target |
|---|---|---|
| CrewAI Think Tank | Do not add CrewAI as a second orchestrator yet; use it only if a later adapter audit proves a unique need | `OrionMasterAgent`, `OrionAgentPlanBuilder` |
| SQLite + ChromaDB | Preserve the current encrypted/universal memory architecture; evaluate a persistent vector index as a replaceable search adapter | `OrionMemoryRepository`, `UniversalMemoryRepository`, search index stores |
| Fernet Vault | Do not replace Android Keystore or portable bundle crypto with a raw local key file | Existing encrypted repositories and portable-data crypto |
| Ollama model router | Adapt the routing concept, not the provider assumption; Qwen GGUF/llama.cpp remains the local-first path | `OrionModelGatewayRouter`, `AdaptiveModelBroker` |
| Dynamic Python import SkillFactory | Reject arbitrary in-process imports as an install mechanism; use manifests, declared permissions, validation and bounded adapters | `OrionCapabilityRegistry`, `OrionSkillAutomation` |
| DuckDuckGo scraping | Keep provider-based search; add bounded, source-aware extraction only behind explicit policies | `OrionUnifiedSearchEngine`, `WebResearch` |
| LLaVA image caller | Use the existing validated vision pipeline and platform adapters | `OrionVisionEngine`, Android OCR adapter |
| SpeechRecognition + Edge TTS | Treat as a prototype only; implement Android-native voice adapters and keep agent voice profiles separate from model identity | Voice activation/confirmation policies and platform voice layer |
| JSON Autopilot loop | Use durable mission planning and safe read-only automation; never run unbounded daemon loops | `OrionPlanningEngine`, skill automation |
| FastAPI + HTML | Optional Termux/desktop transport only; do not weaken Android pairing/authentication or replace the native UI | Existing Android–Termux bridge and Android UI |
| Buildozer | Not the Android app build path; keep native Gradle/Kotlin packaging | Android app module and CI |

## New foundation added in this branch

- `OrionAgentPersonaCatalog` defines the canonical agent identity/style catalogue.
- Persona metadata is explicitly non-executable: a profile is shown as available only when a real specialist adapter with the same identifier is registered.
- A focused unit test verifies unique identities, a single ORION master identity, lookup behavior and the no-fake-agent availability rule.

This is a catalogue foundation, not a claim that all listed agents are implemented.

## Additional implementation on the consolidation branch

- `OrionBoundedReviewCycle` now provides a provider-neutral draft/review primitive with structured approval, bounded revisions (1–5), bounded task/draft/feedback sizes, explicit failure states and an auditable attempt history.
- Focused JVM tests cover approval after revision, strict attempt limits, invalid input, provider failures and output bounds.
- This primitive is implemented and unit-tested by design; it is not yet wired into the conversation specialist or master-agent execution path. That integration requires a separate adapter change and must preserve model-router, permission and cancellation boundaries.

## Delivery queue

### P0 — Preserve integrity
- Keep `main` untouched.
- Keep the protected baseline branch untouched.
- Use a dedicated consolidation branch and reviewable pull requests.
- Reuse existing test evidence; run focused tests for changed components.

### P1 — Complete the specialist layer
- Extend real adapters only where the CORE has an actual provider/tool contract.
- Give every specialist explicit input/output bounds, permission scope, memory scope and error semantics.
- Keep persona style metadata separate from executable capability.

### P2 — Memory and retrieval
- Audit persistence guarantees of the current vector/search indexes.
- Add session and provenance filters before expanding semantic retrieval.
- Add retention, deletion, export/import and recovery tests.
- Never persist raw secrets or arbitrary tool outputs without policy.

### P3 — Model and tool ecosystem
- Complete local Qwen/llama.cpp health, timeout, cancellation and fallback contracts.
- Evaluate optional remote model gateways separately from the CORE.
- Add skill manifests, versioning, licence checks, least-privilege permissions, timeouts, output caps and audit events.
- Start with read-only tools; require confirmation for consequential changes.

### P4 — Multimodal and voice
- Connect actual Android image understanding providers only when present; OCR-only must remain honestly reported as OCR-only.
- Add document/image size limits and source provenance.
- Add Android-native speech recognition and TTS adapters; voice profile selection must not imply a separate model or identity.
- Keep voice activation and sensitive-action confirmation policies in the CORE.

### P5 — Missions and automation
- Persist mission state, deadlines, dependencies, retries and cancellation.
- Restrict unattended automation to explicitly authorized, low-risk read-only tasks.
- Require foreground confirmation for writes, external communications, purchases, account changes and device-control operations.
- Add crash recovery and duplicate-execution protection.

### P6 — Platform validation
- Android APK build and install validation.
- Termux launch/stop/restart and adaptive Qwen validation on the Infinix.
- Windows runtime after the PC environment is available.
- Mark a capability device-verified only with logs/results from that platform.

## Evidence labels

- **DESIGNED** — architecture or contract documented.
- **IMPLEMENTED** — runtime code exists and is connected.
- **UNIT-TESTED** — relevant automated tests pass.
- **DEVICE-VERIFIED** — behavior observed on the target device.
- **INCOMPLETE** — code exists but required provider, persistence, permission or runtime integration is missing.

No label may be inferred from class names, comments, sample output or a successful build alone.

## Delivery log — bounded review integration

- Added `OrionModelGatewayReviewCycleFactory`: draft generation and critique both use the existing injected `OrionModelGateway`; no provider, model process or parallel runtime is created.
- Added an opt-in `reviewCycleFactory` hook to `OrionBuiltInSpecialists.create`. When configured, the conversation specialist publishes only an explicitly approved draft; ambiguous verdicts, unavailable providers and exhausted revisions fail closed.
- Added JVM unit tests for gateway routing, critique protocol, revision limit and specialist integration/rejection.
- The ORION CORE JVM workflow completed **successfully** on the consolidation branch after the bounded review primitive was added. This validates the shared core module, not the Android adapter.
- Android validation workflow triggered for the adapter and specialist integration. APK build, Android unit tests and emulator instrumentation remain **pending** until that workflow reports completion.
- Review is intentionally opt-in: enabling critique multiplies model calls and latency. The app composition root must explicitly configure it after product latency/resource policy is decided.

