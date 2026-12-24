# ORION SERVER — Termux to PC portability contract

## Product target
Develop and validate on Android/Termux first; run the same server core on a Linux PC at full supported capability. The Android APK and browser interface connect as clients/adapters.

## Portability rules
- Keep CORE and domain logic platform-neutral.
- Put OS-specific operations behind adapters: process management, resource metrics, paths, file locks, model launch, OCR, notifications and device APIs.
- All data/model/cache/log/temp paths come from external configuration. Never assume Termux home paths.
- Declare Python/JVM/Node dependencies; isolate optional native extensions.
- Use a stable versioned HTTP API and explicit capability negotiation.
- Separate server lifecycle from UI lifecycle; browser closure must not stop the server.
- Provide reproducible install, upgrade, rollback, health and backup procedures.
- Use platform capability detection, not platform-name branching scattered through domain logic.

## Required host profiles
- Termux ARM64: constrained RAM/storage, Android lifecycle, Termux paths and available wheels.
- Linux PC x86_64: full CPU/RAM profile and optional accelerators.
- Linux PC ARM64: supported only after dependency/native-wheel validation.
- Android APK: client and device adapter; not a replacement server process.

## Configuration keys to define
`ORION_HOME`, `ORION_DATA_DIR`, `ORION_MODELS_DIR`, `ORION_CACHE_DIR`, `ORION_LOG_DIR`, `ORION_HOST` (loopback default), `ORION_PORT`, `ORION_PROFILE`, `ORION_MODEL_BACKEND`.

No concrete values or secrets should be hard-coded. A PC full-power profile may enable larger models/backends only after capability and memory checks.
