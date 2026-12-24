# ORION — Kiwix optional native reader correction

Date: 2026-12-24
Target: `orion-ultimate-remix2`
Baseline: `d783936833248a43eca955523799a5239c866b0f`

## Evidence

- On the Termux Android ARM64 / CPython 3.14 environment, both ORION Kiwix Python modules import successfully.
- `libzim` is absent; `pip index versions` lists 4.1.0, but `pip download --only-binary=:all: --no-deps libzim==4.1.0` reports no compatible distribution.
- The previous installer imposed CPython >=3.13 for all `--kiwix` use, attempted an unconstrained dependency install, then exited 20 if the optional native reader was missing.
- The native reader already degraded at call time, but its status did not explicitly separate catalogue/storage/acquisition from native open/search/article capabilities.

## Changes in this checkpoint

- Removed the global CPython >=3.13 gate from `--kiwix`.
- Made native reader installation binary-only and non-fatal when no compatible wheel exists; no implicit source build is attempted.
- Made the final native-reader check a warning rather than an installer failure.
- Expanded native-reader status to expose catalogue storage, OPDS support, acquisition service, and native open/search/article availability independently.
- Added regression tests for absent libzim and for installer behavior with an unavailable wheel.
- Corrected the native-reader documentation and clarified that `requirements-kiwix.txt` is optional.

## Validation status

The source and test changes are committed as a recovery checkpoint. Device tests have not yet been run against this commit. The next validation is the focused Kiwix and installer test set on Termux, followed by the official Termux check script.

No real ZIM archive was downloaded or opened as part of this change. No APK/Gradle build was run.
