# ORION SERVER — classified source map

Preserved source mirror: 103 production/configuration/documentation files and 59 tests. See [SOURCE_INDEX](SOURCE_INDEX.md) for every path.

| Domain | Main source areas | Integration boundary |
|---|---|---|
| CORE | Termux `orion_core.py`; Kotlin CORE/master agent/coordinator; shared agent orchestrator and capability registry | One canonical authority for admission, policy, sequential routing and response validation. |
| Memory / vault | Python memory, crypto, service and keyring; TypeScript intelligent memory; Kotlin repositories and Android encrypted repository/key manager | Explicit opt-in writes, durable storage, encryption adapter, backup and recovery. |
| Knowledge / offline | Knowledge library, Kiwix catalogue/native reader, offline book library, RAG index | Offline corpus, approved downloads, integrity and retrieval. |
| Models / resources | Adaptive Qwen, supervisor, resource monitor, Kotlin broker/router, Android local model library | Model lifecycle and resource-aware selection. |
| Research / search | Web research/evidence, unified search, Android search providers | Provider abstraction, bounded retrieval, evidence and provenance. |
| Science | TypeScript science engine, Android Thoth engine, Kotlin statistics engine, Python calculator | Deterministic math/statistics and pluggable numerical backends. |
| Documents | Python document service/adapters, TypeScript parser, Android Office parser/OCR | Safe parsing, extraction and export. |
| Agents / skills / automation | Python agents, skills, skill config/runtime, automation; Kotlin specialists/orchestrator | Domain execution only under CORE permissions and queue limits. |
| Security / sync | Bridge auth, federation, trust registry, sync protocol/batch/inbox/replay/journal/HTTPS | Authentication, peer trust, controlled sync and replay protection. |
| Host / clients | Termux runtime/start/web/deploy/widget, React app/views/components, Android host | Separate server lifecycle, browser client and APK adapter. |

## Test preservation
49 Termux tests for selected runtime capabilities and 10 active shared-core/web tests are preserved. They have not been executed against this workspace.

## Integration gaps
- Versioned API schema and transport are not implemented.
- Canonical server-side CORE has not yet been selected and integrated.
- Complete dynamic dependency/caller graph and per-platform locks remain.
- Historical archive comparison is a separate later task; archive snapshots are excluded.
