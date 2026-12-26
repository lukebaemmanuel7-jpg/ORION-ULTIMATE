# ORION SERVER workspace — portable API foundation

## Install and start on Termux or Linux
From the repository root:
`bash ORION_SERVER/install_orion_server.sh`

Start and stop:
`$HOME/.orion-server/current/bin/start.sh`
`$HOME/.orion-server/current/bin/stop.sh`

The installer publishes the app and launchers as one atomic release and retains the previous release under `backups/`. It does not overwrite DATA, models, secrets or logs. It refuses updates while the server is running.

For a development checkout, run:
`PYTHONPATH=ORION_SERVER/workspace python ORION_SERVER/workspace/run_server.py`

Open `http://127.0.0.1:8004` for the local web console. In another Termux session, run:
`PYTHONPATH="$HOME/.orion-server/current/app" ORION_HOME="$HOME/.orion-server" python "$HOME/.orion-server/current/app/orion_server_cli.py"`
The terminal client reads the private API token from `ORION_HOME/secrets/api.token`; it never accepts a token on the command line.

Defaults: loopback only, port 8004. Data/configuration paths are controlled by `ORION_HOME`, `ORION_DATA_DIR`, `ORION_BRIDGE_DATA_ROOT`, `ORION_MODELS_DIR`, `ORION_CACHE_DIR`, `ORION_LOG_DIR`, `ORION_HOST`, `ORION_PORT`, `ORION_PROFILE`, and optional `ORION_MODEL_URL` and `ORION_QWEN_API_KEY_FILE`.

The API token is generated once at `ORION_HOME/secrets/api.token` (mode 0600 where supported). By default, the start launcher reuses the existing Termux runtime data root `$HOME/ORION_DATA` (or `ORION_DATA_ROOT`) for bridge authentication and the existing Qwen API key file. Override `ORION_BRIDGE_DATA_ROOT` only when the Termux runtime uses a different `--data` path. This lets the APK reuse its existing `--show-bridge-pairing` token without creating a second identity. The server accepts either its private local API token or the paired bridge bearer; neither is printed or committed.

## Versioned client contract — `orion.server.v1`
All private endpoints require `Authorization: Bearer <token>`.
- `GET /health` — local liveness only; no sensitive data.
- `GET /v1/auth/challenge?nonce=<client_nonce>` — public nonce-bound HMAC identity challenge; it reveals no bearer secret.
- `GET /v1/handshake` — protocol version, supported client identifiers and endpoint discovery. Optional header: `X-ORION-Client: android-apk|web|termux-local`.
- `GET /v1/status` — authenticated CORE, scheduler and resource status.
- `GET /v1/resources` — read-only coarse host capacity snapshot.
- `GET /v1/capabilities` — authenticated capability availability plus execution profile.
- `POST /v1/tasks` — authenticated JSON body `{"input":"...","context":{"conversation":[],"memories":[],"knowledge":[]}}`; `context` is optional and bounded.
- `POST /v1/documents/parse` — authenticated JSON upload with `file_name`, `data_base64` and optional `mime_type`; decoded file limit 12 MiB. Parsing is admitted by canonical CORE and does not persist the document.
CORE classifies only the raw `input`. Private conversation/memory/knowledge context is supplied to the language engine only; deterministic tools and external web search never receive it.

The Android APK, built-in web console and Termux-local terminal client use the same API contract. A client identifier is descriptive only; it does not grant privileges. API access remains loopback-only in this release. The web console accepts the local API token or the existing Termux bridge token; its browser session keeps the entered token in session storage only.

## Resource-aware operation
The host monitor reads memory, CPU count, disk availability and load average without changing system settings. In adaptive Qwen mode, the preserved Qwen manager independently rechecks available memory before generation and enforces single-model operation with fallback. It reports one of `minimal`, `constrained`, `balanced`, `high_capacity` or `unknown`. This is a planning signal, not permission to allocate resources: every future heavy capability must enforce its own memory, disk, time and concurrency limits. CORE continues to admit one active top-level task and at most one waiting task.

## Connected now
- Existing deterministic calculator, imported from the preserved Termux source.
- Existing knowledge-library status adapter, imported lazily from the preserved Termux source.
- Bounded web search through the preserved DuckDuckGo HTML provider; result URLs are normalized and ranked, evidence quality/freshness is reported, and no result pages are fetched or auto-saved.
- Bounded in-memory document parsing through canonical CORE: TXT, Markdown, CSV, JSON, HTML, DOCX and ODT; optional PDF text extraction when host-provided `pypdf` is available. Input is capped at 12 MiB, extracted text at 500,000 characters, OCR is disabled, and parsed content is not persisted.
- Optional localhost-only OpenAI-compatible model gateway; the Termux start launcher defaults to the existing Qwen endpoint at `http://127.0.0.1:8080` and reuses `$ORION_BRIDGE_DATA_ROOT/data/security/qwen-api-key` when present. Override `ORION_MODEL_URL` or `ORION_QWEN_API_KEY_FILE` when needed.
- Optional managed adaptive Qwen lifecycle; set `ORION_MODEL_MODE=adaptive` and provide `ORION_LLAMA_SERVER`, `ORION_GGUF_MODEL_1_5B`, `ORION_GGUF_SHA256_1_5B`, `ORION_GGUF_MODEL_0_5B`, and `ORION_GGUF_SHA256_0_5B`. The existing adaptive manager selects one model from current available memory, can fall back to the smaller model, reads the same optional `ORION_QWEN_API_KEY_FILE`, and is closed with the server. Model startup is lazy: it occurs only when CORE routes a language request. Static URL mode and adaptive managed mode are mutually exclusive.

## Not connected yet
Personal memory writes, encrypted vault, full-page web fetching/content extraction, document export, Kiwix acquisition, agents, shell/automation, microphone/camera and remote synchronization remain unavailable until their adapters, permissions, persistence and tests are completed. Web search returns bounded snippets and provenance only; it does not claim to have read the linked pages. The capability manifest lists every major domain and distinguishes `ready`, `configured`, `source_found_not_wired`, `not_connected` and `disabled`; it does not pretend these domains are ready.

## CORE authority decision
The new `core.orchestrator.OrionServerCore` is the sole server-side authority. It does not instantiate the legacy `termux-runtime/orion_core.py`, whose model and operation coordinators are independent. The legacy source is preserved unchanged; its routing and facet logic can be adapted later behind the canonical server CORE. All server routes pass through one global one-active/one-waiting coordinator.

## Tests
`PYTHONPATH=ORION_SERVER/workspace python -m unittest discover -s ORION_SERVER/workspace/tests -v`
