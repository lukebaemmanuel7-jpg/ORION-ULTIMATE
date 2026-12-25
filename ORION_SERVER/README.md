# ORION SERVER

## Current state
- Preserved source mirror: 162 files, including 59 tests; exact Git blob SHA comparison against the approved source commit reports zero mismatches.
- Executable portable workspace with one canonical server CORE.
- Scheduler: one active top-level request plus at most one waiting; further requests receive HTTP 429.
- Authenticated, loopback-only API with bounded JSON input, request-framing checks and non-disclosing errors.
- Versioned `orion.server.v1` handshake shared by Android APK, built-in local web console and Termux terminal client.
- Existing Termux bridge HMAC identity and bearer pairing reused by the API; no second APK password or guessed runtime identity.
- Responsive same-origin web console and bounded terminal client; both call the same authenticated CORE API.
- Transactional Termux/Linux installer with atomic release publication, preserved backups, process-aware update refusal, and verified graceful start/stop launchers. Termux start/stop optionally acquire/release the Termux:API wake lock.
- Read-only host resource profile (memory, CPU, disk and load) exposed to clients and CORE status.
- Connected capabilities: deterministic calculator, knowledge-library status, bounded web search with evidence/freshness metadata, optional localhost-only Qwen gateway (including explicit lazy adaptive mode), and authenticated bounded in-memory document parsing through CORE.
- Document parsing accepts up to 12 MiB via `POST /v1/documents/parse`; TXT, Markdown, CSV, JSON, HTML, DOCX and ODT are handled by preserved bounded parser code. PDF requires optional `pypdf`; OCR is disabled. Parsed content is returned to the caller and is not persisted.
- V2 DATA FABRIC foundation: configurable persistent root, schema v1 manifest, separated data areas, atomic manifest creation, restrictive permissions, symlink checks and process locking. Existing content is preserved; unsupported schema migrations fail closed.
- The new client handshake and resource profile are a foundation, not a claim that every domain service is integrated.

## Documents
- [Architecture](ARCHITECTURE.md)
- [Canonical CORE decision](CORE_DECISION.md)
- [Module map](MODULE_MAP.md)
- [Dependency register](DEPENDENCIES.md)
- [Integration risks](INTEGRATION_RISKS.md)
- [Security baseline](SECURITY.md)
- [Portability contract](PORTABILITY.md)
- [Integration plan](INTEGRATION_PLAN.md)
- [Validation gates](VALIDATION.md)
- [Source inventory](SOURCE_INDEX.md)
- [Executable workspace guide](workspace/README.md)

## Install and start
`bash ORION_SERVER/install_orion_server.sh`
`$HOME/.orion-server/current/bin/start.sh`
`$HOME/.orion-server/current/bin/stop.sh`

Default binding is 127.0.0.1:8004. Open the local web console at `http://127.0.0.1:8004`. API token is stored locally at `ORION_HOME/secrets/api.token`; it is never printed or committed. Set `ORION_BRIDGE_DATA_ROOT` to the exact Termux runtime data root before start so the APK reuses the existing bridge identity.

## Termux background startup\n- After installing the Termux:Boot app and opening it once, run `$HOME/.orion-server/current/bin/install_termux_boot.sh` from Termux. It installs only the ORION-managed boot hook and refuses to overwrite an unmanaged hook. The hook retries server startup after a process exit with bounded backoff; it does not guarantee recovery if Android kills Termux or the supervisor itself.\n- Start/stop use `termux-wake-lock` and `termux-wake-unlock` when Termux:API is available. Without Termux:API, the server can still start but does not hold a CPU wake lock. A manual `stop.sh` writes a private stop marker to disable automatic restart; a later manual `start.sh` clears it.\n- Exclude Termux and Termux:Boot from battery optimization where Android permits it. Background survival still needs real-device testing; Android may terminate processes under resource pressure.\n\n## Important limitation
This remains an evolving server foundation, not a completed ORION release. Full-page web fetching/content extraction, encrypted memory, durable conversations, document export/indexing, Kiwix search/acquisition, scientific engines, agents, automation, voice and sync remain pending. Android attachment transport and on-device parity for document parsing remain pending. The local web console and APK server gateway exist as separately validated candidates; the APK PR is not merged. Clean-install validation on Termux and PC, and full runtime integration, remain pending. Wheel packaging and PC/Termux deployment are not yet release-ready.
