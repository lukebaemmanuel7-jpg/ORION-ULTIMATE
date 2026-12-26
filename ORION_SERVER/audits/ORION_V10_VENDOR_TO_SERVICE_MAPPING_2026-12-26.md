# ORION V10 — vendor-to-service integration mapping

**Date:** 2026-12-26  
**Branch baseline:** `integration/external-android-termux-review-20261226`  
**Purpose:** map the 17 selectively preserved external projects to the existing ORION SERVER architecture. This is a static planning/audit artifact, not evidence of runtime integration or test execution.

## 1. Existing architecture is the integration target

The existing server architecture already defines:
- Host adapters: platform paths, process/model lifecycle, resource probes and host-specific behavior.
- Transport/API: authenticated, bounded, loopback-first interface.
- Canonical CORE: identity, admission, policy, routing, sequential execution, result validation and final response.
- Capability services: memory, knowledge/Kiwix, research, documents, science, model gateway, agents/skills, automation and synchronization.
- Persistence: explicit data roots, versioned schemas, integrity, recovery and import/export.
- Clients: web, Termux Widget and Android APK.

The workspace already has boundaries for `core/`, `adapters/`, `services/`, `api/`, `persistence/`, `clients/web/`, `ops/` and `tests/`. These are the target seams. Do not create a parallel CORE, duplicate bus, second capability registry, or arbitrary bridge hierarchy.

**Integration principle:** an external project is a candidate implementation detail behind an existing service/adapter contract. It is not a new authority and must not be imported directly by CORE unless a reviewed service contract explicitly requires it.

## 2. Vendor project mapping

| Preserved project | Candidate ORION service / boundary | Intended contribution | Disposition and constraints |
|---|---|---|---|
| `agno` | Knowledge / document extraction service | Markdown fence tracking and section/page chunking | Candidate helper only; compare with existing document/RAG chunking before reuse. |
| `charset_normalizer` | Document ingestion adapter | Encoding detection for bounded text inputs | Candidate preprocessing only; heuristic result, never proof that content is safe or valid. |
| `cowagent` | Knowledge, tools and output services | Chunking, cosine retrieval helper, WebM/Opus remux, truncation/diff/syntax utilities | Select functions individually; optional NumPy path and media dependencies need isolation. No agent authority. |
| `defusedxml` | Document ingestion adapter / security boundary | Hardened XML parsing | Prefer explicit safe parser APIs and strict resource limits; never enable global stdlib monkey-patching. |
| `filetype` | Document ingestion adapter | Magic-byte format hinting | Advisory detection only; verify parser agreement and never trust extension/signature alone. |
| `json_repair` | Structured-output adapter | Recover malformed JSON-like model/tool output | Treat repaired output as untrusted; validate against versioned schemas and CORE policy. |
| `mem0` | Memory service | Narrow API-key redaction and command-specific response projection | Not general DLP or memory persistence. Keep narrow and avoid claiming comprehensive secret detection. |
| `memind` | Context preparation service | Context compilation, categories and token/budget management | Candidate strategy; reconcile with existing context budgets and memory policies. |
| `olefile` | Document ingestion adapter | Read legacy OLE2 compound documents | Read-only mode, strict file/stream/time/memory limits; never expose writer APIs. |
| `openself` | Security / policy adapter (research only) | Access-policy and schema patterns | Node/Zod and runtime requirements make it non-drop-in for the Python server; translate principles, not runtime dependency. |
| `personalclaw` | Context and permission-contract research | Chunking/segmentation and ACP permission-authority patterns | Reuse only after semantic/security review; ACP-specific authority must not replace CORE permissions. |
| `python_markdown` | Document/output service | Boolean parsing and code-text escaping helpers | Extracted helpers only; code escaping is not a general HTML sanitizer. |
| `senclaw` | Context, browser-content and security research | Compression, HTML reduction, egress/replication controls, static extension/skill scanning and text helpers | Rust modules have project-specific APIs/dependencies; port selectively behind existing services after independent review. |
| `smolagents` | Tool/output adapter | Code-block extraction and rich-output handling | Not a security sanitizer or code validator; treat outputs as untrusted. |
| `striprtf` | Document ingestion adapter | RTF-to-text extraction | Text extraction only, not full-fidelity rendering or editing. |
| `unstructured` | Document ingestion / metadata extraction | Selected text-pattern extraction and common metadata patterns | Patterns have locale/format limits; avoid overclaiming universal PII detection. |
| `werkzeug` | Host filesystem adapter | Safe path-join helper | Does not prevent symlink/TOCTOU races or secure archive extraction; combine with descriptor-based checks and platform-specific controls. |

## 3. Service-level integration order

The order below minimizes overlap with existing functionality and keeps each vertical slice independently testable.

1. **Document ingestion:** reconcile existing parser first; then evaluate `filetype`, `charset_normalizer`, `defusedxml`, `olefile`, `striprtf`, and selected `unstructured` patterns. Add adversarial fixtures, bounded input and parser-disagreement handling.
2. **Structured output:** place `json_repair` behind a strict parse → repair (optional) → schema validation → policy validation pipeline. Never let repair itself authorize an action.
3. **Knowledge/context:** compare `agno`, `cowagent`, `memind` and `personalclaw` helpers with existing RAG, memory and context code. Choose one implementation per responsibility; do not stack duplicate chunkers or context compressors without measured benefit.
4. **Security/host boundary:** review `werkzeug` path handling, `senclaw` scanner/egress patterns, `openself` policy patterns and narrow `mem0` redaction. CORE remains the sole permission authority.
5. **Tools/output/media:** evaluate CowAgent utilities, smolagents output extraction and Python-Markdown helpers only where an existing service has a concrete gap. Keep media remux optional and outside the critical request path unless required.

## 4. Cross-cutting contracts required before any runtime connection

Every adopted helper must be wrapped by an ORION-owned adapter contract that defines:
- typed/versioned input and output;
- caller identity and CORE-issued permission context;
- maximum input size, time, memory and output size;
- cancellation and timeout behavior;
- deterministic error categories and safe error messages;
- logging without secrets or unnecessary personal data;
- dependency/license/platform declaration;
- tests for malformed, oversized and adversarial input;
- explicit persistence behavior (default: no persistence unless authorized).

No vendor code may independently admit tasks, grant permissions, write private memory, start processes, access arbitrary paths, or trigger external side effects.

## 5. Existing ORION capabilities that must not be duplicated

The current capability matrix already records server-side implementations/candidates for:
- canonical CORE, bounded scheduler and authenticated local API;
- resource telemetry, deterministic calculator and knowledge-library status;
- bounded Web search;
- local Qwen gateway (configurable);
- bounded in-memory document parsing for selected formats.

Therefore, vendor work should extend these service boundaries rather than introduce competing versions. In particular:
- compare chunking/retrieval helpers against the existing RAG index before adopting;
- extend the existing document parser rather than create a second document pipeline;
- use the existing API/CORE permission gates rather than add a second bus or policy engine;
- do not call a source imported into `external/vendor/` an integrated capability.

## 6. Evidence and status vocabulary

Use these distinct statuses in subsequent work:
- **Preserved:** source files exist in `external/vendor/`.
- **Inspected:** source/API/dependencies/license have been reviewed for a stated scope.
- **Selected:** a concrete ORION service gap and adoption rationale have been recorded.
- **Adapted:** an ORION-owned wrapper implements the service contract.
- **Integrated:** canonical CORE can invoke the adapter with permissions and bounded I/O.
- **Validated:** relevant unit, contract, integration, security and platform tests pass.

At the time of this mapping, the 17 projects are preserved. This document does not claim that all 17 have been exhaustively inspected, selected, adapted, integrated or tested. No test execution is recorded by this documentation change.

## 7. Immediate next actions

1. Reconcile this mapping with the live server source tree and capability matrix.
2. Complete the dynamic import/native dependency/caller graph audit.
3. Choose one narrow first vertical slice (recommended: document-ingestion format detection and safe parser dispatch).
4. Define its adapter contract and tests before connecting any vendor helper.
5. Update the capability matrix only when evidence reaches the corresponding status.

