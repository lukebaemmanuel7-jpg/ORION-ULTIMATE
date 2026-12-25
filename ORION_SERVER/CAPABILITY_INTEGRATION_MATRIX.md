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
| Android UI automation | Not connected | Accessibility service, visible user permission and action confirmation are still required |
| Social app integrations | Not connected | Official APIs/OS-mediated intents only; each platform's permissions and policies apply |

## APK parity

The Android client PR is a gateway candidate, not proof of standalone parity. The APK must receive its own local adapters for every required capability and must continue operating when Termux is absent. Server-only integrations must not be advertised as local APK features. Native GGUF loading, model packaging/download, resource-aware selection, document attachment transport, local data persistence and Android permission flows require device-level tests.

## Termux background operation

The server has guarded start/stop scripts, a process health check, an explicit Termux:Boot hook installer and optional Termux:API wake-lock acquire/release. This is not yet proof of durable Android background operation. Required device gates: install Termux:Boot/Termux:API on the actual device, foreground notification behavior where applicable, battery-optimization settings, wake-lock lifecycle, process death/restart, screen-off duration, low-memory pressure and recovery without corrupting DATA.

## Release rule

A capability is marked **ready** only after:
1. A concrete implementation is called through canonical CORE.
2. Input/output bounds and permissions are enforced at both API and capability boundary.
3. Failure, cancellation, timeout, overload and restart behavior are tested.
4. Data is not persisted or shared unless the relevant explicit consent contract permits it.
5. APK-local and Termux-server behavior are tested independently where parity is required.
6. The capability appears accurately in the runtime manifest.

No security review can prove the absence of every vulnerability. Release requires layered testing, independent review where possible, and an explicit residual-risk record.
