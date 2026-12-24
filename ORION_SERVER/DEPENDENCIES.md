# ORION SERVER — dependency and compatibility register

Static register from inspected manifests and imports; not a lockfile or SBOM.

## Python runtime
- Selected Termux modules predominantly use Python standard-library facilities.
- Confirmed third-party dependency: `cryptography>=42.0.0,<51.0.0` from `termux-runtime/requirements-sync.txt`; required by memory keyring/crypto and sync paths.
- Optional native dependency: `libzim>=4.1.0,<5.0.0`; optional reader only, not required for Kiwix catalogue discovery/acquisition.
- POSIX-specific constructs such as `fcntl` and `fcntl.flock` occur in selected modules. Isolate these behind adapters before claiming Windows or broad cross-platform support.
- A complete Python dependency lock, supported-version declaration and per-platform wheel matrix remain missing.

## Direct internal Python import closure observed
- Memory: `orion_memory_crypto → orion_memory, orion_termux_keyring`; `orion_memory_service → orion_memory`.
- Knowledge: `orion_kiwix_catalog → orion_knowledge_library`; `orion_offline_book_library → orion_knowledge_library`.
- Model: `orion_adaptive_qwen → orion_qwen_supervisor, orion_resource_monitor`.
- Skills/automation: `orion_skills_runtime → orion_skills, orion_automation, orion_skill_config`; `orion_skill_config → orion_skills, orion_voice`; `orion_automation → orion_skills`.
- Host: `orion_termux_web → orion_bridge_auth`; `start_orion_termux → orion_termux_runtime`.
- Runtime: `orion_termux_runtime` imports conversation, CORE, documents, memory service, knowledge library, offline book library, Kiwix catalogue/native reader, language profile, calculator, skills/runtime, voice adapter and web research.
- Sync: `orion_sync_runtime → orion_federation, orion_sync_https_handler, orion_trust_registry`; HTTPS handler imports federation, sync inbox/protocol/replay; protocol imports federation, memory and sync batch; batch imports federation, memory and sync journal.
- The direct internal imports observed in selected modules have been copied into `source/termux-runtime/`. Dynamic imports and every optional code path still require a full scan.

## Web client
From preserved `package.json`: React 18.3, React DOM 18.3, Vite 5.4, TypeScript 5.5, Vitest 2.1, Tailwind 4, PWA plugin, JSZip, lucide-react, MediaPipe Vision, PDF.js and Tesseract.js. This is a client/build stack, not the server runtime.

## Shared JVM and Android
- Shared Kotlin core: Kotlin/JVM, JDK toolchain 17, Jackson core/databind 2.17.2.
- Android host: Android Gradle Plugin 8.7.3, Kotlin 2.0.21, compile/target SDK 35, min SDK 26, NDK 27.2.12479018, ML Kit text recognition and WorkManager.
- Android-only dependencies must not leak into the portable server core.

## Remaining dependency gates
1. Complete AST-based import and dynamic-loader scan across all preserved Python modules.
2. Generate pinned/hash-verified lock files for Termux ARM64, Linux x86_64 and supported Linux ARM64.
3. Run clean installs, import smoke tests and optional-dependency degradation tests.
4. Generate an SBOM and document licenses/native build requirements.
