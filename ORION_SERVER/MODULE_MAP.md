# ORION SERVER — source classification

All paths below are preserved snapshots under `ORION_SERVER/source/`. Classification is by responsibility inferred from file names and inspected source excerpts; it does not certify completeness or runtime integration.

| Domain | Preserved source paths | Intended responsibility |
|---|---|---|
| CORE / admission | `termux-runtime/orion_core.py`; Android `core/OrionCore.kt`, `core/OrionMasterAgent.kt`, `core/OrionHeavyTaskCoordinator.kt`; shared `OrionAgentOrchestrator.kt`, `OrionCapabilityRegistry.kt` | Canonical routing, bounded admission, authorization boundaries and final validation. |
| Memory / vault | `termux-runtime/orion_memory.py`, `orion_memory_crypto.py`, `orion_memory_service.py`; `src/core/OrionIntelligentMemory.ts`; `UniversalMemoryRepository.kt`, `PortableFileUniversalMemoryRepository.kt`; Android encrypted repository and key manager | Explicit personal memory, portable storage, encryption and recovery. |
| Knowledge / offline | `orion_knowledge_library.py`, `orion_kiwix_catalog.py`, `orion_kiwix_native.py`, `orion_offline_book_library.py`; `src/core/OrionRagIndex.ts` | Knowledge catalogue, approved ZIM acquisition, indexing and retrieval. |
| Language models / resources | `orion_adaptive_qwen.py`, `orion_qwen_supervisor.py`, `orion_resource_monitor.py`; `AdaptiveModelBroker.kt`, `ModelTaskRouter.kt`, Android `LocalModelLibrary.kt` | Model lifecycle, selection and resource-aware execution. |
| Research / search | `orion_web_research.py`, `orion_web_evidence.py`; `src/core/OrionUnifiedSearchEngine.ts`; Android Wikipedia, DuckDuckGo and Bing RSS providers | Search-provider abstraction, evidence capture and provenance. |
| Science / computation | `src/core/OrionScienceEngine.ts`; Android `OrionThothScientificEngine.kt`; shared `OrionStatisticsEngine.kt` | Deterministic math/statistics and future pluggable scientific backends. |
| Documents / OCR | `orion_documents.py`, `orion_termux_document_adapters.py`, `src/core/OrionDocumentParser.ts`; Android office parser and OCR | Parsing, extraction, OCR and safe export adapters. |
| Agents / skills / automation | `orion_agents.py`, `orion_skills.py`, `orion_skills_runtime.py`, `orion_automation.py`; `OrionBuiltInSpecialists.kt` | Specialist execution under CORE permissions and bounded task lifecycle. |
| Security / sync / recovery | `orion_bridge_auth.py`, `orion_sync_runtime.py`; `PortableDataImportCoordinator.kt`, `PortableDataRecoveryPlanner.kt`, `OrionMultiDeviceEngine.kt` | Authentication, data portability, recovery and controlled device sync. |
| Host / web client | `start_orion_termux.py`, `orion_termux_web.py`, deploy script, three Termux Widget commands; `src/App.tsx`, views and components | Existing Termux host entry, UI surfaces and operational commands. These are not yet the portable server entry point. |

## Explicit gaps to resolve before integration
- Confirm the complete current runtime entry graph and all imports/callers.
- Reconcile overlapping CORE implementations across Python, Kotlin and TypeScript; select one server-side authority rather than running competing coordinators.
- Inspect omitted files for actual interfaces, schemas, tests and dependency constraints.
- Establish one API contract shared by web and APK clients.
- Decide which Android-only facilities remain APK adapters and which server equivalents are required on PC.
