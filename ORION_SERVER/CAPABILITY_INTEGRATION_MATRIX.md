# ORION V10 — capability integration matrix

This matrix separates preserved source code from a capability that is actually callable through the canonical server CORE. A preserved implementation is not considered operational until its adapter, permissions, persistence contract, client path and tests are complete.

## Server capabilities

| Capability | Server status | Current evidence / boundary |
|---|---|---|
| Canonical CORE and bounded scheduler | Integrated | One active top-level request and one waiting request |
| Local API and client handshake | Integrated | Authenticated loopback API, protocol `orion.server.v1` |
| Resource telemetry | Integrated | Read-only host profile |
| Deterministic basic calculator | Integrated | Preserved Python calculator adapter |
| Knowledge-library status | Integrated | Read-only library status |
| Bounded Web search | Integrated | Fixed-origin provider, normalized hits and evidence metadata; no linked-page fetch |
| Local Qwen language gateway | Configurable | Static localhost or lazy adaptive manager; model installation/runtime still host-dependent |
| Document parsing | Server candidate integrated | Authenticated `POST /v1/documents/parse`; 12 MiB input cap; TXT, Markdown, CSV, JSON, HTML, DOCX and ODT; PDF only when optional pypdf is installed; OCR disabled; in-memory, no persistence |
| Full-page Web retrieval | Not connected | Search result pages are not fetched or extracted |
| Document export (PDF/DOCX/XLSX) | Not connected | No export endpoint or output authorization yet |
| Encrypted private memory | Not connected | Preserved source only; key custody, explicit consent and encrypted repository integration required |
| Durable conversations | Not connected | DATA directories exist; no durable conversation service |
| Kiwix/ZIM search and reading | Not connected | Catalogue and reader source preserved; server adapter and indexed ZIM query path required |
| Kiwix acquisition | Not connected | Confirmation, quota, resume and integrity workflow must be integrated into CORE |
| Scientific/numerical engines | Not connected | Preserved THOTH and specialist source requires deterministic adapter contracts and tests |
| Agents and skills | Not connected | Must supply executor, authorization policy, durable task store and crash recovery |
| Termux automation | Not connected | No arbitrary shell endpoint; allowlisted operation registry and per-action consent required |
| Voice | Not connected | Microphone remains disabled until explicit activation and platform adapter integration |
| Federation and device sync | Not connected | Existing source protocols require encrypted transport, trust registry, replay protection and revocation integration |
| Vision/OCR | Not connected | Optional host adapters and permission boundaries not wired |
| Android UI automation (server) | Not a server-side capability | APK-local Accessibility adapter is present in PR #85 for screen read, click, focused-field text entry, scroll, back and app launch; device validation and confirmation-flow tests remain. The server does not expose remote UI-control endpoints |
| Social app integrations | Not connected | Official APIs/OS-mediated intents only; each platform's permissions and policies apply |

## APK parity

The Android client PR is a gateway candidate, not proof of standalone parity. The APK must receive its own local adapters for every required capability and must continue operating when Termux is absent. Server-only integrations must not be advertised as local APK features. Native GGUF loading, model packaging/download, resource-aware selection, document attachment transport, local data persistence and Android permission flows require device-level tests.


## Existing APK-local composition (source audit)

| APK component | Observed state | Remaining proof / gap |
|---|---|---|
| Android CORE composition | Wired in MainActivity | Full task-by-task end-to-end coverage still required |
| Native llama.cpp GGUF gateway | Implemented; uses app-private `models/active.gguf`, 1,024-token context and two inference threads | No model is bundled; user must import a compatible GGUF. Real Infinix memory/thermal/stability tests and adaptive model selection remain |
| Model router | Server first, native GGUF second, direct Termux Qwen third | A server-side unavailable capability must not suppress an APK-local capability; fallback semantics need explicit contract tests |
| Encrypted memory and knowledge | Keystore-backed repositories and CORE capabilities are registered | Full encrypted retrieval/indexing and consent flows need cross-client parity tests |
| Search and Seshat | Local provider registry and knowledge acquisition specialist wired | Provider coverage, source freshness and offline behavior need broader tests |
| Tasks and agents | Task manager, encrypted task journal, agent runtime and specialist set are composed | End-to-end tool authorization, cancellation and crash recovery remain |
| Skills/capabilities | CORE capability registry, per-call permission checks and one-time destructive confirmations exist | APK-local Accessibility handlers are now registered in PR #85; device-level confirmation and permission behavior still require validation |
| Documents | APK has local Office/PDF/image/text parsing and OCR paths | Server handoff is now being added in PR #85; format parity and hostile-file tests remain |
| Statistics/science | Statistics capability and THOTH specialist/solver exist | Not every numerical/scientific engine is exposed as a CORE capability or parity-tested |
| Voice | SpeechRecognizer and text-to-speech components exist | Explicit activation, background behavior and action-confirmation coverage remain |
| Android automation | Existing routines plus an opt-in Accessibility service in PR #85 for bounded screen reading, unique-label click, focused-field text entry, scroll, back and app launch | No device validation yet; no dedicated social-account connectors or unrestricted cross-app workflow. Each action remains bounded and confirmation-gated where state-changing |
| Kiwix/offline ZIM | Not found in the active Android app composition | Android library/search/reader and safe sharing with Termux remain |
| Social applications | No dedicated WhatsApp/Facebook/Messenger/Telegram/Instagram connector found | Official API eligibility, user consent and platform restrictions must be evaluated individually |

The APK is not yet a proven 100% autonomous product: the GGUF weights are not bundled, native inference is resource-gated, and several platform-level capabilities are absent. A successful APK build alone will not prove autonomous operation.

## Termux background operation

The server has guarded start/stop scripts, a process health check, an explicit Termux:Boot hook installer with bounded retry after process exit, a manual-stop marker, and optional Termux:API wake-lock acquire/release. This is not yet proof of durable Android background operation. Required device gates: install Termux:Boot/Termux:API on the actual device, foreground notification behavior where applicable, battery-optimization settings, wake-lock lifecycle, process death/restart, screen-off duration, low-memory pressure and recovery without corrupting DATA.

## Release rule

A capability is marked **ready** only after:
1. A concrete implementation is called through canonical CORE.
2. Input/output bounds and permissions are enforced at both API and capability boundary.
3. Failure, cancellation, timeout, overload and restart behavior are tested.
4. Data is not persisted or shared unless the relevant explicit consent contract permits it.
5. APK-local and Termux-server behavior are tested independently where parity is required.
6. The capability appears accurately in the runtime manifest.

No security review can prove the absence of every vulnerability. Release requires layered testing, independent review where possible, and an explicit residual-risk record.
