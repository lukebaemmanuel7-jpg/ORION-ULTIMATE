# ORION SERVER — canonical CORE decision

## Decision
The server uses `workspace/core/orchestrator.py::OrionServerCore` as its only server-side orchestration and policy authority.

The preserved `source/termux-runtime/orion_core.py` is not instantiated by the new server. Static inspection showed it constructs separate model and operation coordinators. Reusing it unchanged as the top-level server scheduler would not enforce one global admission limit across all capability classes.

## Server admission invariant
- One active top-level request.
- At most one waiting top-level request.
- A third simultaneous request is rejected with HTTP 429.
- All API task execution enters through `OrionServerCore.execute()`.
- Nested/reentrant top-level admission is rejected.
- No capability adapter can independently admit a top-level task.

## Routing order in the first vertical slice
1. Existing deterministic arithmetic capability.
2. Existing knowledge-library status capability.
3. Optional localhost-only Qwen language gateway.
4. If Qwen is not configured or unavailable, return `CAPABILITY_UNAVAILABLE`; do not fabricate an answer.

## Migration rule
Legacy facet classification, conversation analysis and specialist routing may be adapted into this CORE later, but must not create parallel schedulers or policy authorities. Preserve original source snapshots and add adapters with regression tests.
