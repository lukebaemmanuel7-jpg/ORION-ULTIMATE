# ORION — Open-Source Skills & Intelligence Integration

**Project status:** Initiated — discovery and architecture phase  
**Working branch:** `integration/orion-finalization-20261212`  
**Main branch:** Protected by project convention; no merge or modification without explicit authorization.

## Mission

Extend ORION with a secure, modular capability ecosystem while preserving one permanent identity, one CORE, shared governed memory, and local-first operation.

**Guiding principle:** ORION may gain new capabilities without becoming dependent on any single provider or tool.

## Target architecture

```text
User
  |
ORION Interface (Android / Termux)
  |
ORION CORE — identity, context, policy, orchestration
  |                         |
Capability Registry         Intelligence Manager
  |                         |
Tool Adapters               Local model adapter
  |                         |-- Qwen GGUF / llama.cpp
  |                         |
  |                         External model gateway adapter
  |                         |-- FreeLLMAPI (optional)
  |
MCP / REST / OpenAPI / native ORION skills
  |
Permission checks -> execution sandbox -> audit trail
```

FreeLLMAPI is treated as an optional model/API gateway, not as ORION's identity, CORE, or a skill by itself. MCP servers and native tool adapters expose callable capabilities. Exact compatibility must be verified against the selected repository, version, protocol transport, licence, and runtime requirements before implementation.

## Non-negotiable design rules

1. **Local-first:** existing Qwen/llama.cpp remains usable without internet or external API keys.
2. **Provider independence:** external gateways are adapters; they can be disabled or replaced.
3. **Least privilege:** each capability declares its permissions and data access.
4. **Explicit authorization:** consequential external actions require user confirmation.
5. **Secret hygiene:** API keys stay out of source control, prompts, diagnostics, and logs; use protected local configuration or a secure secret store where available.
6. **Isolation:** validate tool schemas and inputs; apply timeouts, rate limits, output limits, and process/network boundaries appropriate to the host.
7. **Auditability:** record capability name, permission decision, execution result, and timestamp without logging secrets or unnecessary personal data.
8. **Graceful fallback:** provider failure, quota exhaustion, or network loss must not disable the local assistant.
9. **No silent replacement:** do not remove existing memory, authentication, pairing, bridge, or adaptive-model protections during integration.
10. **Evidence before claims:** distinguish designed, implemented, unit-tested, device-tested, and verified states.

## Delivery phases

### Phase 0 — Repository and compatibility audit
- Inspect current CORE, model manager, Termux runtime, Android bridge, authentication, memory, and test layout.
- Identify existing tool/skill abstractions before adding new ones.
- Select and pin the exact FreeLLMAPI repository and version only after checking its licence, maintenance, MCP support, dependencies, and Termux/Android feasibility.
- Produce a compatibility matrix; do not install or connect external providers during this phase.

### Phase 1 — Capability contract
- Define a provider-neutral capability manifest: identifier, version, input/output schema, permissions, network needs, timeout, and risk class.
- Define a common adapter interface for MCP and REST/OpenAPI tools.
- Add policy checks and audit events at the CORE boundary.

### Phase 2 — Safe execution foundation
- Implement validation, permission enforcement, bounded execution, cancellation, rate limits, and sanitized logs.
- Add tests for malformed schemas, denied permissions, timeouts, provider failure, and secret leakage.

### Phase 3 — Optional external model gateway
- Add FreeLLMAPI as an optional external-model adapter only if compatibility and licensing checks pass.
- Keep credentials local and user-controlled; no credentials in Git.
- Add model routing, quota/error handling, and local Qwen fallback.

### Phase 4 — First skills
- Choose a small number of low-risk, read-only capabilities first.
- Require confirmation for writes, messages, purchases, account changes, device control, or other consequential actions.
- Add one capability at a time with tests and documentation.

### Phase 5 — Integration and validation
- Validate CORE integration, session isolation, memory boundaries, Android/Termux bridge, offline mode, and adaptive Qwen behavior.
- Run focused tests for changed paths; reuse prior passing test evidence rather than needlessly rerunning unchanged suites.
- Perform real-device checks before declaring Android/Termux functionality verified.

## Acceptance criteria

- Existing local Qwen path works with external gateway disabled.
- No provider credential is committed or emitted in logs.
- Every callable tool is registered, schema-validated, permission-checked, bounded, and auditable.
- Denied or unavailable capabilities fail safely.
- CORE identity and memory behavior remain intact.
- Existing tests relevant to touched paths pass, and new tests cover the new contracts.
- Android and Termux claims are marked verified only after actual target-device evidence.

## Current evidence

- This document records project initiation and scope only.
- No FreeLLMAPI package has been installed or connected.
- No API credentials have been requested, stored, or committed.
- No runtime code has yet been changed by this project kickoff.
- No pull request has been opened and no changes have been merged into `main`.

## Immediate next task

Complete Phase 0 by auditing the existing repository interfaces and test coverage, then report a file-by-file implementation plan before modifying runtime code.
