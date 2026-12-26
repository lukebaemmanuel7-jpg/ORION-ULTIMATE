# defusedxml source provenance

- Upstream repository: https://github.com/tiran/defusedxml
- Upstream commit: c7445887f5e1bcea470a16f61369d29870cfcfe1
- License: Python Software Foundation License Version 2 (PSF-2.0), retained verbatim in `LICENSE`.
- Scope: standard-library XML parser adapters and shared exceptions only.

## Byte-identical upstream files

| Upstream path | Vendored path | Upstream Git blob SHA |
|---|---|---|
| `defusedxml/__init__.py` | `external/vendor/defusedxml/__init__.py` | `72f37346e6250c316ab19717e0fba84a57d0bcf7` |
| `defusedxml/common.py` | `external/vendor/defusedxml/common.py` | `fd935f9cd437be829ba97b0c1886b2fb03f46791` |
| `defusedxml/ElementTree.py` | `external/vendor/defusedxml/ElementTree.py` | `15c179f9a42dd24c3374003e75c5bf7f9e914afe` |
| `defusedxml/cElementTree.py` | `external/vendor/defusedxml/cElementTree.py` | `bf4bcd8324d13e0a7e5cfa91f190bf691a878d45` |
| `defusedxml/expatbuilder.py` | `external/vendor/defusedxml/expatbuilder.py` | `7bfc57e4f9971426f5e41974cd52940bfc4b1028` |
| `defusedxml/expatreader.py` | `external/vendor/defusedxml/expatreader.py` | `6b175594054de3a1411ee5a7ed209820c06d7831` |
| `defusedxml/minidom.py` | `external/vendor/defusedxml/minidom.py` | `78033b6cebbcb3bdeedd558f44d0e56fc12a722c` |
| `defusedxml/pulldom.py` | `external/vendor/defusedxml/pulldom.py` | `e3b10a467599f09291b22db733115bd0adcbc87e` |
| `defusedxml/sax.py` | `external/vendor/defusedxml/sax.py` | `b2786f74f65e26b759ab6ce364faf1a6a2c25dc0` |
| `defusedxml/xmlrpc.py` | `external/vendor/defusedxml/xmlrpc.py` | `39e9245cc521b443b9fa0f971fecd6b892fb77c2` |
| `LICENSE` | `external/vendor/defusedxml/LICENSE` | `311690c68fe4af37f8136cc05e62e9d51942b46a` |
| `SECURITY.md` | `external/vendor/defusedxml/SECURITY.md` | `26b409a01724c3d8b8adfbcd569d45a28a1d1f3e` |

## Exclusions and dependency review

- `defusedxml/lxml.py` was excluded: it is explicitly deprecated, requires the third-party `lxml` package, and its own module documentation says it does not protect against decompression bombs.
- Upstream monolithic `tests.py` and the XML fixture corpus were not copied. The test harness includes an opt-in entity-expansion test path and fixture cases that require careful isolated execution; importing the harness without its complete controlled environment would be misleading.
- The copied modules use Python standard-library XML facilities; no third-party runtime dependency is required for the selected adapters.
- `defuse_stdlib()` is an experimental global monkey-patching facility. ORION must not invoke it in the main process. Prefer explicit imports and parser instances with restrictive flags.
- For untrusted ORION XML, explicitly set `forbid_dtd=True`, `forbid_entities=True`, and `forbid_external=True`. The library's default `forbid_dtd=False` is not the strictest policy.
- This library mitigates selected XML entity/DTD risks; it is not a complete parser sandbox and does not replace input-size, CPU, memory, decompression, timeout, or downstream validation limits.

## Validation status

All selected source and license files are copied byte-identically according to upstream Git blob IDs. No tests, syntax checks, dependency installation, runtime integration, CORE wiring, Termux changes, GitHub Actions, or APK build were performed for this intake.
