# Unstructured source provenance

- Upstream repository: https://github.com/Unstructured-IO/unstructured
- Upstream commit: 385b316ec2b8da4c7ae5fedbf467aa1c46f094df
- License: Apache-2.0; upstream LICENSE.md copied.
- Source files copied byte-for-byte:
  - `unstructured/cleaners/extract.py` -> `external/vendor/unstructured/unstructured/cleaners/extract.py` (upstream blob `ad6c4762716f2a8208b66e820245d986fa8584a9`)
  - `unstructured/nlp/patterns.py` -> `external/vendor/unstructured/unstructured/nlp/patterns.py` (upstream blob `10a1407927e926f6369bd56f87b1e488355c22b1`)
  - `test_unstructured/cleaners/test_extract.py` -> `external/vendor/unstructured/tests/test_extract.py` (upstream blob `b2575f8807a95f0c2456ca5677488c6700efda4a`)
  - `LICENSE.md` -> `external/vendor/unstructured/LICENSE.md` (upstream blob `b807bcb4281598fdb402807621127fad312b3f74`)
- Purpose: pattern-based text extraction around matches and extraction of selected email, IP, date/time and phone-number fields, with shared regex constants.
- Dependencies: Python standard library and the copied patterns module; upstream tests require pytest.
- Caution: several extraction patterns are region-specific, notably US phone-number formats; do not treat them as universal.
- Validation: source blob identities recorded; ORION-side tests, syntax checks, dependency checks and runtime integration have not been run.
- Status: isolated vendor source only; not wired into ORION CORE.
