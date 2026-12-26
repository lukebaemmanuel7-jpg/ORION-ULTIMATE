# Provenance — Werkzeug safe path helper

- Upstream project: https://github.com/pallets/werkzeug
- Upstream commit: `48d43973bb934b4dd918a071f88c59deea84fdf0`
- Upstream source file: `src/werkzeug/security.py`
- Upstream source Git blob SHA: `0da7f242ba4187c7d2fd5e5880d9f9211ef5d741`
- Imported source: the original `_os_alt_seps` and `_windows_device_files` constants and the complete `safe_join` function body, extracted without behavioral edits into `safe_path.py`. The original `os` and `posixpath` imports are retained.
- Upstream license: BSD-3-Clause, copied unchanged to `LICENSE.txt`; upstream license blob SHA: `c37cae49ec77ad6ebb25568c1605f1fee5313cfb`.
- Upstream test file inspected: `tests/test_security.py`, blob SHA `2688ad5350792325b3b1414334d416f7d068a644`. Not copied because it imports the full Werkzeug package and includes unrelated password-hashing tests. A focused local test module was authored instead.
- Runtime dependencies: Python standard library only.
- Scope: URL-style relative path joining. This does not inspect filesystem state, resolve symlinks, prevent TOCTOU races, or establish that the base directory is trusted. Do not use it alone as a filesystem sandbox or archive-extraction safety mechanism.
- Integration status: isolated vendor source only; not wired into ORION CORE. Local tests have not yet been executed.
