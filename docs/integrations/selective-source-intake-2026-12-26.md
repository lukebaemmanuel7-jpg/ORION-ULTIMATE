# ORION selective source intake — 2026-12-26

This record tracks source files copied unchanged from upstream projects into isolated vendor folders.
No copied component is wired into ORION CORE or declared production-ready.

| Upstream | Original path | Vendored path | Purpose | License |
|---|---|---|---|---|
| CowAgent | `voice/webm_opus.py` | `external/vendor/cowagent/voice/webm_opus.py` | WebM/Opus to Ogg/Opus remux | MIT |
| CowAgent | `agent/memory/chunker.py` | `external/vendor/cowagent/agent/memory/chunker.py` | Memory text chunking and section splitting | MIT |
| PersonalClaw | `src/personalclaw/knowledge/chunking.py` | `external/vendor/personalclaw/src/personalclaw/knowledge/chunking.py` | Knowledge/document chunking | MIT |
| PersonalClaw | `src/personalclaw/context_segmentation.py` | `external/vendor/personalclaw/src/personalclaw/context_segmentation.py` | Context-window segmentation | MIT |
| SenClaw | `src/memory/chunker.rs` | `external/vendor/senclaw/src/memory/chunker.rs` | Rust memory chunking alternative | MIT |

Each vendor folder contains its upstream license and provenance metadata with pinned source commit and original Git blob SHA.
The copied source contents were re-fetched from ORION after import and their Git blob SHAs matched upstream.
This confirms byte-identical source content for the listed files, not functional correctness.

## Relation avec l'architecture ORION existante

Cette intake reste une zone de conservation et d'étude : aucun fichier sous `external/vendor/` n'est directement raccordé à CORE.

L'architecture cible du serveur existe déjà dans `ORION_SERVER/ARCHITECTURE.md` : adaptateurs hôte, transport/API, CORE canonique, services de capacités, persistance et clients. La matrice opérationnelle est tenue dans `ORION_SERVER/CAPABILITY_INTEGRATION_MATRIX.md`, le plan par étapes dans `ORION_SERVER/INTEGRATION_PLAN.md`, et les domaines sources dans `ORION_SERVER/MODULE_MAP.md`.

En conséquence, il ne faut pas créer une seconde architecture parallèle ni ajouter des ponts arbitraires à côté de ces couches. Les futurs adaptateurs des sources vendored devront être évalués comme des implémentations internes de services de capacités, derrière les contrats et contrôles du CORE serveur déjà définis. Une capacité ne sera déclarée intégrée qu'après preuve du parcours API/CORE, de ses permissions, de sa persistance éventuelle et de ses tests. Les sources conservées ne sont pas présumées compatibles avec le serveur ou avec Android/Termux.

## Inventaire recalculé au commit bcb90df

Le Git tree récursif complet (`truncated=false`) donne 17 projets directement sous `external/vendor/`, 159 fichiers suivis et 15 modules de test Python sous des répertoires `tests/`. Les deux fichiers image/doc de test olefile sont des fixtures, pas des modules de test supplémentaires. Les comptes incluent sources, tests, fixtures, licences et provenance ; ils ne représentent pas 159 composants exécutables.

## Deliberately not imported in this pass

- Modules whose imports require substantial project-specific runtime or dependency graphs.
- Android/device-control and shell-execution tools, pending security and consent-boundary review.
- Components with overlapping behavior where the best implementation has not yet been selected.
- Projects or files whose licensing is unclear or incompatible with the intended use.

## Validation status

- Source identity and byte-level Git blob SHA: verified for the listed source files.
- License/provenance files: included.
- Syntax checks, unit tests, dependency resolution, platform compatibility and runtime integration: not yet performed.
- ORION CORE: unchanged.


## Additional selective imports (continued)

- CowAgent `agent/tools/mcp/tool_retrieval.py` — vendored at `external/vendor/cowagent/agent/tools/mcp/tool_retrieval.py`; upstream commit `d174b6c5be77666b5433b650ad324803958062ca`; blob SHA `b8f65c9302aa891e0927f3ab8de21df756198bfe`. Pure-Python cosine-similarity ranking for MCP tool vectors, finite-value/dimension checks, top-k selection, and explicit safe fallback metadata. Optional NumPy acceleration with pure-Python fallback. MIT license retained at vendor root; per-file provenance added.
- PersonalClaw `src/personalclaw/acp/permission_authority.py` — vendored at `external/vendor/personalclaw/src/personalclaw/acp/permission_authority.py`; upstream commit `240ed3ea875452b6961424b0609a4730e8cae34a`; blob SHA `3e9a0cdcfe1aa12dedb437570e836a9ba2acfee8`. ACP-specific host permission authority: restrictive mode sanitization, command-aware tool screening, and explicit residual-gate coverage reporting. Uses Python standard-library imports only. MIT license retained at vendor root; per-file provenance added.

Both files are exact upstream copies. They are isolated source intake only: no CORE/runtime wiring, no ORION adaptation, and no ORION tests executed. The PersonalClaw module is ACP-specific and needs a dedicated behavioral/test audit before any reuse; CowAgent retrieval likewise needs unit tests and contract review before integration.


## Additional selective import: SenClaw context compression

- SenClaw `src/context_compress/` — imported the original `mod.rs`, `array.rs`, `json.rs`, `log.rs`, and `tests.rs` into `external/vendor/senclaw/src/context_compress/`. The module provides structure-aware compression for large MCP JSON responses, long arrays and log output. It retains important rows (including anomalous/error rows), supports a lossless minification tier, and preserves full content for lossy compression. The original tests are included. All five Git blob SHAs were checked against upstream before import. MIT license and per-module provenance retained. Dependencies include serde/serde_json; the upstream `apply` function also calls SenClaw-specific workspace/configuration APIs and tracing, so it cannot be connected directly to ORION. Treat the pure compression logic as a candidate for adaptation only; no ORION runtime integration or tests were performed.


## Additional selective import: OpenSelf access policy

- OpenSelf `src/context/access-policy.js` plus its required `src/context/schema.js` dependency — copied to `external/vendor/openself/src/context/`. Original MIT license copied. Upstream blob SHAs: policy `52b7fa6e370cff3ef0c3d66f4ee3ac17570550f3`, schema `6d82b0a71c2a28d7e79d46e056e1c92e23f117e5`, license `6b0dfaba4c19373c084720b69a718e7572087264`. The pair implements MCP capability allow-listing, memory sensitivity restrictions, requested budget clamping, source-trust ceilings, and explicit denial. It depends on Node.js built-ins and Zod; OpenSelf declares Node >=22.13.0. It is not directly compatible with ORION's current Python/Termux runtime. Imported as isolated source for security-policy study and possible porting only; no runtime integration or ORION tests performed.


## Additional selective import: SenClaw outbound egress guard

- SenClaw `src/security/egress.rs` and its required `src/security/replication.rs` dependency — copied to `external/vendor/senclaw/src/security/`. Upstream commit `37105cdca9a6ca6416a8c84e1a0f1578250aacf7`; blob SHAs: egress `94bd0bc8d848f106c4a90d8638fa2bfb30b8a1e0`, replication `f70b8dbb1079bc56ad5c6c430113d9c6286f022a`. The pair provides an outbound-message gate with inbound/outbound history, self-replication similarity scoring, deterministic fan-out limits, and per-recipient rate limits. SenClaw MIT license retained; module provenance added.

This is a promising candidate for ORION's future messaging/agent-output safety, but it is **not** a drop-in security boundary. It only works if every inbound source is recorded and every outbound route passes through the gate. The similarity weights are explicitly uncalibrated upstream and replication enforcement defaults to observation-only. Fan-out/rate policies and recipient identity semantics require ORION-specific review. The egress module requires Rust `tracing`; replication itself uses only the standard library. Both files remain isolated: no CORE/runtime wiring, no tests or compilation in ORION, and no Termux changes.


## Additional selective import: SenClaw browser HTML compressor

- SenClaw `src/browser/html_compressor.rs` — copied to `external/vendor/senclaw/src/browser/html_compressor.rs`. Upstream commit `37105cdca9a6ca6416a8c84e1a0f1578250aacf7`; blob SHA `93a88f37a1baaecd5e16fdef5401a42618e2af33`. It converts HTML into a compact semantic tree, preserves selected text/attributes and interactive-element metadata, and removes selected noise/hidden nodes. The source includes its upstream unit tests. MIT license retained; per-file provenance added.

This is a useful browser-context compression candidate, not a browser automation or selector engine. Its custom lightweight parser is not HTML5-compliant, so malformed markup, quoted delimiters, entities, dynamic content and element-index correctness need independent tests. Never use its indices alone to authorize clicks or other actions; the browser adapter must verify the live target. Dependencies: Rust `serde` and `serde_json`. The source remains isolated and was not compiled or tested in ORION.


## Additional selective import: SenClaw pre-install security scanner

- SenClaw `src/security/scan.rs` plus its required `src/util/text.rs` helper — copied to `external/vendor/senclaw/src/security/scan.rs` and `external/vendor/senclaw/src/util/text.rs`. Upstream commit `37105cdca9a6ca6416a8c84e1a0f1578250aacf7`; blob SHAs: scanner `15de7ec6f14cd762f4803bca2d770c0de27d202d`, helper `198c286f632e9b861c88992680e54f7467d33437`. The scanner statically triages staged plugin/skill/Space App files and manifests, returning structured findings and Allow/Warn/Block verdicts. The source includes 37 upstream inline tests. MIT license retained; provenance added.

This is a useful candidate for ORION's future extension/skill intake, but it is **not** a sandbox, malware detector, or guarantee of safety. Its caller must enforce the verdict before enabling or executing content; bypassing that gate defeats it. Obfuscation and unknown patterns can evade static rules. Requires Rust `regex`, `serde`, `serde_json`, and the copied UTF-8 truncation helper. No tests, compilation, fuzzing, dependency resolution, or integration were performed in ORION.


## Additional selective import: CowAgent bounded-output truncation

- CowAgent `agent/tools/utils/truncate.py` — copied to `external/vendor/cowagent/agent/tools/utils/truncate.py`. Upstream commit `d174b6c5be77666b5433b650ad324803958062ca`; blob SHA `4518ab3832e6115b422af0eb73053da4fb0cc4be`. Provides structured head/tail truncation under independent line and UTF-8 byte limits, human-readable byte formatting, and single-line truncation. The file uses Python standard-library imports only; MIT license retained and per-file provenance added.

This is a candidate utility for bounding tool/search/document output before it enters ORION context. No dedicated truncation test file was found in the inspected upstream tree. Edge cases such as zero/negative limits, trailing newlines, multibyte UTF-8 and oversized final lines need review. It remains isolated: no ORION tests, adaptation, runtime integration, Termux changes, Actions or APK build.


## Additional selective import: CowAgent text-diff and fuzzy-edit helpers

- CowAgent `agent/tools/utils/diff.py` — copied to `external/vendor/cowagent/agent/tools/utils/diff.py`. Upstream commit `d174b6c5be77666b5433b650ad324803958062ca`; blob SHA `b73a0fe1f392bf3ddbec23ff174a683ece5dfcf8`. Provides line-ending normalization, whitespace-tolerant match discovery/counting, newline trimming, indentation re-anchoring, copied line-number-gutter detection and unified diff generation. Standard-library imports only; MIT license retained and per-file provenance added.

This is a useful source candidate for ORION's future document/code editing pipeline, but it is not approved for direct execution on user files. The inspected upstream tree exposes only a small test file for first-changed-line reporting, not a comprehensive suite for fuzzy matching and replacement helpers. Any future adapter must add unique-match enforcement, fresh-read checks, diff review and transactional writes. Source remains isolated; no ORION tests or runtime integration performed.


## Additional selective import: CowAgent in-process syntax checker

- CowAgent `agent/tools/utils/syntax_check.py` — copied to `external/vendor/cowagent/agent/tools/utils/syntax_check.py`. Upstream commit `d174b6c5be77666b5433b650ad324803958062ca`; blob SHA `7927f71fd6008f57c812ab81cdb959524f1adf41`. Performs in-process syntax triage for JSON/JSONC, YAML, TOML and Python, distinguishing blocking structured-data failures from warnings for source code. Standard-library core with optional PyYAML; MIT license retained and per-file provenance added.

The upstream `tests/test_syntax_gate.py` was inspected but not copied because it exercises CowAgent's full Write/Edit integration and imports non-standalone modules. If PyYAML or `tomllib` is unavailable, the corresponding checker returns no error; therefore an unchecked format can look successful. This source is a candidate for comparison/adaptation, not a complete validator or sole write-safety barrier. It remains isolated; no ORION tests or runtime integration performed.


## Selective import: Memind context compiler (Apache-2.0)

- Memind `memind-integrations/claude-code/scripts/lib/context_compiler.py` — copied to `external/vendor/memind/memind-integrations/claude-code/scripts/lib/context_compiler.py`. Upstream commit `7536460664228a7b48e41c4ed61f2a75af244b17`; blob SHA `6785c24c70092b266d020f8ffc474f44b67a21a0`. Standard-library-only context compiler for session, memory retrieval and tool context: normalizes entries, deduplicates, applies category ordering/priority and per-section/per-entry/total character budgets, and renders bounded context with truncation notices.

- Its upstream unit test `memind-integrations/claude-code/tests/test_context_compiler.py` is copied byte-for-byte to the corresponding vendored test path (blob SHA `181ca4d4793ea78dd3f885e8d3507aa274a7de50`). It covers context ordering, deduplication and budget behavior. Apache-2.0 license copied to `external/vendor/memind/LICENSE`.

This source is a candidate context-formatting component, not ORION's memory policy. Its categories, priority tables, character budgets, wrapper tags and metadata assumptions are Memind-specific; adaptation to ORION's CORE/memory contract is required before integration. The copied tests have not been executed in ORION. No runtime wiring, Termux changes, Actions or APK build performed.


## Additional selective intake batch — Agno, smolagents and Mem0

### Agno — Apache-2.0
Upstream commit: `9e592534ac610099476f37b0f8a1a7fd3332a54f`.
- `external/vendor/agno/agno/utils/markdown.py`: byte-identical copy of upstream `libs/agno/agno/utils/markdown.py`, blob `f746f57b11a3e23aae70bdd2752b48b78e21ca47`. Dependency-free Markdown code-fence state tracker.
- `external/vendor/agno/agno/knowledge/chunking/page_helpers.py`: pure helper section extracted from upstream `libs/agno/agno/knowledge/chunking/page.py`, blob `7124cf187c22265ac07fde325bdf2cd3e276424b`: heading cleanup, intro extraction, section splitting, page-kind classification and long-section splitting. The complete Agno chunker class, Document/embedder coupling and base strategy were not imported.
- Upstream fence tests copied byte-for-byte: `external/vendor/agno/tests/unit/utils/test_markdown_fences.py`, blob `f89249381125899fd4efda68f94b393784a4e534`. Local helper tests added separately.
- Apache-2.0 license and per-project provenance retained.

### Hugging Face smolagents — Apache-2.0
Upstream commit: `e31bf18292d54d7708759a6b026f88f7cf06b6cc`.
- `external/vendor/smolagents/smolagents_utils/sanitize_for_rich.py`: original `sanitize_for_rich` function extracted from upstream `src/smolagents/utils.py`, blob `281594a9db1662e7138e5fe9856e9f46f908c3f3`. It converts bytes and renders ASCII control characters visibly. Its upstream docstring claims Rich markup escaping, but the implementation does not escape bracket markup; it must not be treated as a markup-injection or security sanitizer.
- Isolated intake test added. Broader utility module not copied because it imports Jinja2 and contains unrelated agent helpers. Apache-2.0 license and provenance retained.

### Mem0 — Apache-2.0
Upstream commit: `01e71093f862b7a76d83384433f7be3a955da06e`.
- `external/vendor/mem0/mem0_cli_utils/redact_key.py`: original API-key display-redaction function extracted from `cli/python/src/mem0_cli/config.py`, blob `cc513ce4d084c06bd470defb498fc3fe3816ed77`.
- `external/vendor/mem0/mem0_cli_utils/sanitize_agent_data.py`: original command-specific API-response projection extracted from `cli/python/src/mem0_cli/output.py`, blob `dc1524d330eedb943cf49db8aa47f99b02195cdb`, with only the `Any` typing import added. It is not general data-loss prevention; pass-through branches remain pass-through.
- Local intake tests added. Full Mem0 CLI files not copied because of CLI/configuration and Rich dependencies. Apache-2.0 license and provenance retained.

All newly imported code remains isolated in `external/vendor/`; no CORE/runtime wiring was done. Intake tests have not been run. No dependency installation, integration, Termux change, GitHub Actions run or APK build is claimed.


Additional smolagents helper: `external/vendor/smolagents/smolagents_utils/extract_code_from_text.py` extracts the original regex-based `extract_code_from_text` function from `huggingface/smolagents/src/smolagents/utils.py` at commit `e31bf18292d54d7708759a6b026f88f7cf06b6cc` (upstream blob `281594a9db1662e7138e5fe9856e9f46f908c3f3`). A local test was added. This only extracts delimited text; it does not validate, sandbox or authorize code.


## Additional selective import: Unstructured text extraction helpers

- Unstructured `unstructured/cleaners/extract.py`, its required `unstructured/nlp/patterns.py` dependency, and upstream `test_unstructured/cleaners/test_extract.py` copied under `external/vendor/unstructured/`. Upstream repository `Unstructured-IO/unstructured`, commit `385b316ec2b8da4c7ae5fedbf467aa1c46f094df`, Apache-2.0. These provide pattern-based extraction before/after matched text and extraction of selected email, IP, date/time and phone-number fields. The source uses standard-library functionality plus the copied regex-pattern module; tests require pytest. Several patterns are region-specific, notably US phone formats. License and exact blob provenance are retained. No ORION-side tests, adaptation or runtime integration performed.


## Additional selective import: json_repair text-stream wrapper

- `mangiucugna/json_repair` — copied `src/json_repair/utils/string_file_wrapper.py` and its upstream `tests/utils/test_string_file_wrapper.py` to `external/vendor/json_repair/`, with the original MIT license. Upstream commit `d4df60d653c3ce5e39046de3f8d350a87d4009e4`; source blob SHAs: helper `748f71d3ff2d4ee6f95dab80ccb517cffc5ed8e5`, tests `87511e52f132946907d99b5fe6c3c9173f395a69`, license `9c43a360883dec4b3eea052d08b58fdf70cfbe21`. The helper provides chunk-cached, string-like indexing and slicing over seekable text streams, including multibyte text cases. It is not a JSON repair engine. It has a mutating `__setitem__` method; ORION must not use that method without a separate write-authority review. Imports are standard-library-only; copied tests require pytest. Source remains isolated and no ORION tests or integration were run.


## Additional selected helpers: Python-Markdown

- `Python-Markdown/markdown` — extracted the original `parseBoolValue` and `code_escape` function bodies from `markdown/util.py` (upstream commit `48f9be52ca0fb33b69d9e5ee57bf1a9c5a959711`, source blob `29ffa247de8a6432653f26abb235d669093c232f`). Added local intake tests and copied the original BSD-3-Clause license (blob `6249d60ce6f8a9a2a48a0314150cf0997a4a9962`). Both helpers use built-ins only. The boolean parser handles common textual values and invalid-input modes; the escaping helper is for code text only, not a general HTML sanitizer. The function bodies were extracted unchanged, not the full utility module. No ORION tests or integration were performed.


## Additional selective import: json_repair tolerant parser core

- `mangiucugna/json_repair` — imported the 16-file dependency closure for its `JSONParser` core: array/object/string/number/comment parsing, parser metadata and context/lookahead helpers. All source files are byte-identical to upstream commit `d4df60d653c3ce5e39046de3f8d350a87d4009e4`; their blob SHAs are recorded in `external/vendor/json_repair/parser-core.PROVENANCE.md`. Three empty package initializers were added as local glue. The MIT license was already retained. The public wrapper and schema-repair module were deliberately excluded because they add broader file/CLI and dynamic schema-model loading behavior. Upstream tests were not copied because the selected tests depend on the excluded wrapper API; no tests or syntax checks were run. Treat parser output as untrusted and validate it against ORION-owned schemas/policies before consequential use. No CORE integration.


## Additional selective import: striprtf (BSD-3-Clause)

- `joshy/striprtf` — imported the self-contained `striprtf/striprtf.py` parser, its package initializer/version module, the original BSD-3-Clause license, and the upstream string-only test file. Upstream commit `3bf7d94328f54381b68ca38fe8a296e496d27232`; source blob SHAs: parser `19c0b283a68fee541d1290c8aa911f9ecaef7b61`, initializer `8dee4bf82514a765d3b4052d8a8c9cc33a4114e1`, version `26bde01d2123bf536567f3b2877b705427985614`, test `1925f286e292a68f84bd8b86529e8837cf58d8a0`, license `35d2671c877f82cc7f17fb0f188134be471eb344`. The parser extracts plain text from RTF using Python standard-library modules; it is not a full-fidelity renderer/editor. The full upstream fixture-driven test suite was inspected but not copied because it carries a large corpus of binary and expected-text fixtures. The selected upstream test exercises in-memory strings. Source and test remain isolated; no ORION tests, syntax checks, runtime integration or CORE wiring were performed. Apply input-size/resource limits and validate extracted data independently.


## Additional selective import: defusedxml XML parser adapters (PSF-2.0)

- `tiran/defusedxml` — imported ten standard-library XML adapter/package files, the upstream PSF License Version 2, and its security policy into `external/vendor/defusedxml/`. Upstream commit `c7445887f5e1bcea470a16f61369d29870cfcfe1`; exact source blob SHAs and exclusions are recorded in `external/vendor/defusedxml/PROVENANCE.md`. The selected adapters expose explicit controls for DTD declarations, entity declarations, and external references. The deprecated `lxml` adapter was excluded because it requires an external dependency and explicitly lacks decompression-bomb protection. The monolithic upstream test harness and fixture corpus were not copied; no tests or syntax checks were run. Do not call the experimental global `defuse_stdlib()` in ORION's main process. For untrusted XML, explicitly enable all three restrictions (`forbid_dtd=True`, `forbid_entities=True`, `forbid_external=True`) and retain separate input/resource limits. This is a defensive parser component, not a complete sandbox or proof of XML safety.


## Additional selective import: Werkzeug safe path joining (BSD-3-Clause)

- `pallets/werkzeug` — extracted the complete upstream `safe_join` function and its two required platform constants from `src/werkzeug/security.py` into `external/vendor/werkzeug/safe_path.py`. Upstream commit `48d43973bb934b4dd918a071f88c59deea84fdf0`; source blob SHA `0da7f242ba4187c7d2fd5e5880d9f9211ef5d741`. The function rejects absolute paths and parent traversal, handles alternate platform separators, and blocks Windows device names. Only Python standard-library imports are required.

The original BSD-3-Clause license is retained at `external/vendor/werkzeug/LICENSE.txt` (upstream blob `c37cae49ec77ad6ebb25568c1605f1fee5313cfb`). The upstream security test module was inspected but not copied because it imports the full Werkzeug package and mixes unrelated password-hash tests; focused local tests were authored at `external/vendor/werkzeug/tests/test_safe_path.py`. These tests have not yet been executed.

**Limit:** this helper validates URL-style path components only. It does not resolve symlinks, inspect filesystem state, prevent TOCTOU races, or make an untrusted base directory safe. It is not, by itself, a secure archive extraction routine or filesystem sandbox. Source remains isolated; no CORE integration or Termux changes.

## Intake inventory snapshot

At parent commit `77359570086857bd6b28d462a6b684358b2fd0e4`, the recursive Git tree contained 13 vendor projects and 115 files under `external/vendor/`. Eleven paths were classified as test files by their path names. The snapshot includes licenses and provenance records as well as source and test files; these totals are inventory counts, not counts of independently reusable functions.


## Latest verified inventory after Werkzeug import

At commit `9e338ca3ab03635d0b729b164e96de8e74cde2b8`, the recursive Git tree contained 14 vendor projects and 119 files under `external/vendor/`. Eleven files are test modules. The recursive tree was complete (`truncated=false`). These counts include license, provenance and documentation-related vendor files; they are not a count of production-ready modules. No ORION runtime integration is implied.


## Additional selective import: filetype.py binary signature recognizer (MIT)

- `h2non/filetype.py` — imported the complete 15-module runtime package under `external/vendor/filetype/filetype/` from upstream commit `3eae5cedad2dc65076a501a9374abafb1d700602`. The selected dependency closure uses only Python standard-library modules. It recognizes likely file formats from bounded magic-byte prefixes and provides MIME, extension, and category helpers across images, audio, video, archives, fonts, and office/document formats. All 15 source files were copied byte-for-byte; their upstream Git blob hashes are recorded in `external/vendor/filetype/PROVENANCE.md`.

The original MIT license is retained. Upstream tests were inspected; the broad type tests depend on a binary fixture corpus, which was not copied. Eight focused local tests were authored in `external/vendor/filetype/tests/test_identification.py`; they have not yet been executed.

**Security limits:** a magic signature is only a format hint, not proof that content is valid or safe. It can be spoofed; it must not authorize uploads, execution, extraction, or other consequential operations. Use hardened format-specific parsers and independent resource limits. The upstream Zstandard matcher recursively inspects skippable frames, so inputs must remain bounded. The matcher registry is mutable. Source remains isolated; no CORE integration or Termux changes.

## Latest verified inventory after filetype.py import

At the resulting branch head, the recursive Git tree contains 15 vendor projects and 137 files under `external/vendor/`, including 12 Python test modules. These totals include source, tests, licenses and provenance; they are not counts of production-ready ORION components.


## Additional selective import: olefile OLE2 reader (BSD-style + PIL terms)

- `decalage2/olefile` — imported the complete two-file Python runtime package from upstream commit `c35fb4277770ce437035cc6f1133a01f0c2a7d8a` (release 0.47). It reads Microsoft OLE2 / Compound File Binary Format containers used by legacy Office documents, VBA project streams, Outlook items and other structured-storage formats. The package has no third-party runtime dependencies. Both runtime source files were copied byte-for-byte.

The original `LICENSE.txt` is retained, including the upstream BSD-style terms and the inherited Python Imaging Library (PIL) license terms. The upstream `SECURITY.md` is retained. The original unittest module and both required binary fixtures were copied unchanged, including the small legacy Office document fixture.

**Operational restriction:** the library exposes write APIs. Any ORION use on untrusted files must instantiate it explicitly with `write_mode=False` and `raise_defects=olefile.DEFECT_INCORRECT`, use context management, and never expose write methods. It remains a complex binary parser, not a sandbox. Apply strict file-size, time, memory and stream-size limits and isolate processing of untrusted documents. The upstream tests have not yet been executed in this import step. Source remains isolated; no CORE integration.

## Latest verified inventory after olefile import

At the resulting branch head, the recursive Git tree contains 16 vendor projects and 145 files under `external/vendor/`, including 13 Python test modules. These totals include source, fixtures, tests, licenses, security and provenance files; they are not counts of production-ready components.


## Additional selective import: charset-normalizer encoding detector (MIT)

- `jawah/charset_normalizer` — imported the complete core Python package from upstream commit `0b45fe26ec06006533c4b038fe239a01957e9d71`. Nine runtime Python modules plus the typing marker were copied byte-for-byte. The command-line interface was deliberately excluded; the library API is the reusable part. It uses only Python standard-library runtime facilities.

The MIT license is retained. Two upstream test modules (`test_base_detection.py` and `test_utils.py`) were copied without modification. Other tests depend on upstream fixture corpora and were not included.

Use case: suggest likely text encodings for imported documents, distinguish likely binary payloads from text, and support multilingual document intake. **This is heuristic detection, not document validation or a security control.** Short or ambiguous samples can be misclassified. Preserve the original bytes, treat the result as a suggestion, and apply input-size/time limits. Tests have not yet been executed in this import step. Source remains isolated, with no CORE integration.

## Latest verified inventory after charset-normalizer import

The recursive Git tree at the resulting branch head contains 17 vendor projects and 159 files under `external/vendor/`, including 15 Python test modules. Counts include source, tests, fixtures, licenses and provenance—not production-ready component counts.
