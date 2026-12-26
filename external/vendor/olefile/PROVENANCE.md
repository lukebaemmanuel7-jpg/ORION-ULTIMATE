# Provenance — olefile OLE2 structured-storage reader

- Upstream: https://github.com/decalage2/olefile
- Upstream commit: `c35fb4277770ce437035cc6f1133a01f0c2a7d8a`
- Upstream release: olefile 0.47.
- License: permissive BSD-style license with retained Python Imaging Library (PIL) license terms; original `LICENSE.txt` copied unchanged. Review both license sections before redistribution.
- Runtime source copied byte-for-byte:
  - `olefile/__init__.py` — `72c91df7faaa7f71dbc1fca230f13b76b5ab7418`
  - `olefile/olefile.py` — `60f8963c19cb3b6f9b4ebfe570523f3951302d3f`
- No third-party runtime dependencies; standard-library only.
- Upstream tests copied: `tests/test_olefile.py` — `7e6b12f9e1aea7059ab41c315138dc6bb12881c6`.
- Required upstream fixtures copied unchanged:
  - `tests/images/flower.jpg` — `933719d1cf71cfe3e1794e258eb56a2c15c6fa40`
  - `tests/images/test-ole-file.doc` — `07a1ff4e4dd41f919c482cecdb455526b4354418`
- Upstream `SECURITY.md` copied unchanged (blob `9009fa87677a301bb0d094432cdb8c6152a484e1`).
- Read-only use: construct `OleFileIO(path, raise_defects=olefile.DEFECT_INCORRECT, write_mode=False)`, use it as a context manager, inspect `listdir()` and `openstream()`, and impose external file-size, time, memory and extracted-stream limits.
- Important risk: the library also exposes write operations when write mode is enabled. ORION must keep it in read-only mode and must not expose or invoke write APIs for untrusted documents. Even with strict defect handling, it is a complex binary parser, not a sandbox or a guarantee against malicious input. Process untrusted documents in a constrained worker with resource limits.
- Test status: upstream unittest module and its two binary fixtures are copied; tests have not been executed in this import step.
- Integration status: isolated vendor source only; not wired into ORION CORE.
