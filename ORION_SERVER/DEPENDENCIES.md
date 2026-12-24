# ORION SERVER — dependency and compatibility register

This register records only dependencies evidenced by inspected build/requirements files. It is not an exhaustive dependency lockfile.

| Area | Evidence | Known dependencies / runtime | Status |
|---|---|---|---|
| Web client | `package.json` | React 18.3, React DOM 18.3, Vite 5.4, TypeScript 5.5, Vitest 2.1, Tailwind 4, PWA plugin, JSZip, PDF.js, Tesseract.js, MediaPipe Vision, lucide-react | Existing client stack; not the server runtime. |
| Shared JVM core | `orion-core/build.gradle.kts` | Kotlin/JVM, JDK toolchain 17, Jackson core/databind 2.17.2 | JVM module; PC portability is plausible but not yet tested. |
| Android host | `android-app/app/build.gradle.kts` | Android Gradle Plugin 8.7.3, Kotlin 2.0.21, compile/target SDK 35, min SDK 26, NDK 27.2.12479018, ML Kit text recognition, WorkManager | Android-specific; must remain an adapter/client layer, not a dependency of the portable server. |
| Kiwix optional reader | `termux-runtime/requirements-kiwix.txt` | Optional `libzim>=4.1,<5`; binary-only install strategy documented in file | Optional capability; catalogue/acquisition should degrade without native wheel. |
| Sync crypto | `termux-runtime/requirements-sync.txt` | `cryptography>=42,<51` | Requires host-provided protected key custody; confirm actual platform wheel support. |
| Python runtime | Inspected Python source uses standard-library networking, threading, filesystem, parsing and crypto-adjacent primitives | Exact supported Python versions and full third-party set not established from selected files | Must inventory all imports and declare pinned, platform-marked dependencies. |

## Build-system split
- Web: npm scripts `build`, `lint`, `test`; not executed in this audit.
- Shared JVM: Gradle/JDK 17; not executed in this audit.
- Android: Gradle + Android SDK/NDK; not executed in this audit.
- Termux Python: requirements are split at least for Kiwix and sync; no complete server requirements lock was established.

## Required next dependency work
1. Extract imports from every selected Python module and classify stdlib vs third-party.
2. Extract Gradle dependencies and plugin versions from the full build graph.
3. Generate separate Termux, Linux x86_64 and Linux ARM64 lock/constraints sets.
4. Pin hashes for production installs; keep optional native extras isolated.
5. Run clean-install tests on Termux ARM64 and PC Linux before declaring portability.
