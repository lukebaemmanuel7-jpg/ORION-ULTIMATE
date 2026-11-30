# ORION Termux launch readiness

Branch: `architecture/adaptive-multiplatform-core-v2`  
PR: #12 (draft; do not merge before validation)

This file is the operational checklist for the Termux replacement experience.
A source implementation is not considered operational until its test is run and
its behaviour is checked on the target Infinix X6725.

## P1 — Consolidate installation
- [x] Shared `ORION_DATA_ROOT` convention is used by the Termux launcher and shortcut.
- [ ] Provide one idempotent installer for Termux packages, Python dependencies,
      model files and configuration without overwriting existing user data.
- [ ] Verify current installation paths and migrate legacy data only through
      an explicit reviewed migration.
- [ ] Execute installer twice and prove the second run is non-destructive.

## P2 — Local model launcher
- [ ] Detect the actual llama.cpp server binary and model path.
- [ ] Verify GGUF size and SHA-256 before loading.
- [ ] Start one Qwen server with device-safe context/thread/memory limits.
- [ ] Wait for `/health` and `/v1/chat/completions`; bound startup time.
- [ ] Stop/restart without orphan processes or duplicate listeners.
- [ ] Measure peak RAM and temperature on the Infinix X6725.

## P3 — ORION API
- [ ] Audit the existing port 8002 service and establish one authoritative API.
- [ ] Connect its health and conversation routes to `OrionTermuxRuntime`.
- [ ] Ensure errors, timeouts and unavailable model states are surfaced honestly.
- [ ] Verify no public/LAN bind by default.

## P4 — JARVIS interface
- [x] Added a responsive loopback-only web console in `orion_termux_web.py`.
- [x] Added local status and conversation endpoints with bounded JSON input.
- [x] Added `--web` mode to the Termux entry point.
- [x] Changed the Widget script to request the web interface.
- [ ] Run the four focused web-console tests.
- [ ] Verify browser opening and mobile layout on Android.
- [ ] Connect remaining screens: memory, documents, skills, automations, settings,
      model controls and voice controls.
- [ ] Add conversation history UI and explicit persistence controls.

## P5 — Shared memory
- [ ] Inspect current portable repository and legacy Termux databases.
- [ ] Verify all data domains and paths against the shared `data/` contract.
- [ ] Add explicit, recoverable migration from legacy stores; never silently move
      or delete source databases.
- [ ] Complete versioned snapshots before enabling remote conflict strategies.
- [ ] Test restart, corruption handling, quotas and permissions.

## P6 — Feature adapters
- [ ] PDF extraction adapter and tests.
- [ ] OCR adapter and tests.
- [ ] Verify FR/EN translation coverage; dictionary-only results must be labelled
      partial and not represented as full translation.
- [ ] Run real Web provider tests, with explicit user selection before saving.
- [ ] Supply and test concrete skill handlers; empty handler maps are not full
      phone-action integration.
- [ ] Verify document import is selected-file-only and bounded.

## P7 — Voice
- [ ] Verify Termux:API package/app pairing and Android microphone permission.
- [ ] Test one-shot speech recognition after explicit user enablement.
- [ ] Test French TTS and graceful fallback when Termux:API is absent.
- [ ] Keep microphone off by default; no background listening.

## P8 — Service supervisor
- [ ] Implement PID/lock ownership and health supervision for Qwen, API and UI.
- [ ] Add bounded startup sequencing, readiness checks and rollback on failure.
- [ ] Add explicit stop/restart/status commands.
- [ ] No hidden daemon or automatic microphone activation.

## P9 — One-touch shortcut
- [x] Widget shortcut now starts the Termux entry point with `--web`.
- [ ] Ensure it starts model + API + UI in order (currently it does not start Qwen).
- [ ] Handle already-running instances and stale locks safely.
- [ ] Verify Termux:Widget installation and launcher permissions on-device.
- [ ] Verify browser opens directly to the local JARVIS console.

## P10 — Device acceptance
- [ ] Run all Termux Python tests.
- [ ] Run all sync/federation tests.
- [ ] Test cold boot, app relaunch, force-stop, low-memory and model failure.
- [ ] Verify data persistence after restart and safe shutdown.
- [ ] Record RAM, storage, temperature, ports and logs from the Infinix X6725.
- [ ] Do not call the release functional until all acceptance checks pass.

## Current validation truth
- Web console source and four focused tests: ADDED; NOT RUN.
- Python test suite: NOT RUN in this development session.
- Qwen, API 8002, browser, Widget and voice: NOT TESTED on device.
- Android build and Infinix acceptance: NOT TESTED.
- No claim of a complete or launch-ready Termux build is made here.
