# ORION SERVER workspace — first executable vertical slice

## Start
From repository root:
`PYTHONPATH=ORION_SERVER/workspace python ORION_SERVER/workspace/run_server.py`

Defaults: loopback only, port 8002. Data/configuration paths are controlled by `ORION_HOME`, `ORION_DATA_DIR`, `ORION_MODELS_DIR`, `ORION_CACHE_DIR`, `ORION_LOG_DIR`, `ORION_HOST`, `ORION_PORT`, `ORION_PROFILE`, and optional `ORION_MODEL_URL`.

The API token is generated once at `ORION_HOME/secrets/api.token` (mode 0600 where supported). Read it locally to call protected routes. The token is not printed or committed.

## Endpoints
- `GET /health` — local liveness only.
- `GET /v1/status` — authenticated CORE and scheduler state.
- `GET /v1/capabilities` — authenticated capability availability.
- `POST /v1/tasks` — authenticated JSON body `{"input":"..."}`.

## Connected now
- Existing deterministic calculator, imported from the preserved Termux source.
- Existing knowledge library status adapter, imported lazily from the preserved Termux source.
- Optional localhost-only OpenAI-compatible model gateway; configure `ORION_MODEL_URL=http://127.0.0.1:8080`.

## Deliberately not enabled yet
Personal memory writes, encrypted vault, web fetching, document parsing, Kiwix downloads, agents, shell/automation, microphone/camera, and remote synchronization. These need separate consent, dependency and security integration.

## CORE authority decision
The new `core.orchestrator.OrionServerCore` is the sole server-side authority. It does not instantiate the legacy `termux-runtime/orion_core.py`, whose model and operation coordinators are independent. The legacy source is preserved unchanged; its routing and facet logic can be adapted later behind the canonical server CORE. All server routes pass through one global one-active/one-waiting coordinator.

## Tests
`PYTHONPATH=ORION_SERVER/workspace python -m unittest discover -s ORION_SERVER/workspace/tests -v`
