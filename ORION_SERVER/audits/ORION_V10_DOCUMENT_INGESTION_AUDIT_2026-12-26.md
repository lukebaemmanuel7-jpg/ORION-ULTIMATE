# ORION V10 — document-ingestion integration audit (2026-12-26)

## Scope and evidence

Static review at commit `6ca0430fb2bacf5bd0343a69c851d76c1a355df1` of:

- `workspace/core/orchestrator.py` and `workspace/core/coordinator.py`
- `workspace/services/capabilities.py` and `workspace/services/document_service.py`
- `workspace/api/http.py` and `workspace/server/app.py`
- `source/termux-runtime/orion_documents.py`
- `source/termux-runtime/orion_termux_document_adapters.py`
- document-related source and workspace tests
- `workspace/README.md`, `CAPABILITY_INTEGRATION_MATRIX.md`, and `INTEGRATION_PLAN.md`

This is a source inspection, not a runtime security certification. No tests were executed as part of this audit.

## Verified current path

The document path is already connected through the canonical server CORE:

1. The authenticated HTTP API accepts `POST /v1/documents/parse`.
2. The request body is bounded to 17 MiB; decoded document bytes are capped at 12 MiB.
3. `OrionServerCore.parse_document()` admits the request through the single global `BoundedCoordinator` slot.
4. `CapabilityRegistry.parse_document()` delegates to `DocumentService`.
5. `DocumentService` calls the preserved `DocumentProcessor` with OCR disabled, 12 MiB input and 500,000-character output limits.
6. The response explicitly reports `persisted: false` and `execution: in_memory_read_only`.

Current supported formats declared by the capability manifest: TXT, Markdown, CSV, JSON, HTML, DOCX, ODT and optional PDF when `pypdf` is installed. OCR is disabled in this server path. The server manifest marks `documents.parse` as `ready`.

The workspace capability test exercises the registry with a TXT document. The HTTP test exercises the route using a fake capability object. The preserved Termux parser tests separately cover selected extraction behavior, including DOCX allowlisting, but these do not replace end-to-end tests of the actual server service.

## Findings

### D1 — Documentation status conflict (confirmed)

- `CAPABILITY_INTEGRATION_MATRIX.md` describes authenticated document parsing as integrated.
- `INTEGRATION_PLAN.md` marks the bounded in-memory document endpoint complete.
- `services/capabilities.py` reports `documents.parse: ready`.
- `workspace/README.md` still lists document parsing under “Not connected yet”.

The README is stale relative to the code and the integration matrix. Correct the documentation before using it as an operator-facing capability statement.

### D2 — Trusted-module origin check is bypassed for document imports (confirmed code path; exploitability not established)

`CapabilityRegistry` has a `_source_module()` helper that checks an already-loaded module's origin against the pinned source runtime. Calculator, knowledge and web-research imports use it.

The document path does not: `DocumentService._load_processor()` directly imports `orion_documents` and `orion_termux_document_adapters`. Since Python consults `sys.modules` before searching `sys.path`, placing the trusted runtime first in `sys.path` does not itself validate a module already loaded under either name.

Recommended correction: inject a trusted module loader or the resolved processor/adapter factories from `CapabilityRegistry`, and route both imports through the existing origin-checking helper. Add tests that pre-populate `sys.modules` with same-named modules from an untrusted path and assert that document parsing refuses them. Preserve the source mirror unchanged.

### D3 — No dedicated DocumentService contract tests (confirmed)

There is no `workspace/tests/test_document_service.py` in the inspected tree. Current workspace coverage includes a registry-level TXT happy path and HTTP route tests with a fake capability. It does not directly verify the actual service's MIME/filename validation, processor construction, PDF-optional behavior, output bounds, or non-persistence contract.

Recommended correction: add focused service tests using injected/fake source modules or factories, then add one real registry-to-CORE-to-service integration test and one actual HTTP-to-service test with a small TXT payload.

### D4 — File format is inferred from extension/MIME, not verified by content (confirmed)

`orion_documents._format()` selects a parser using the filename extension and/or caller-supplied MIME type. The inspected path does not use magic-byte detection before dispatch. This can cause misleading metadata or parser confusion when a filename/MIME declaration does not match the bytes.

Recommended correction: add bounded content-based identification as a separate signal (the preserved `filetype` source is a candidate), compare it with extension/MIME, and define explicit mismatch behavior. Detection must not be treated as proof that a file is safe. Keep a narrow allowlist and test mismatched extension/MIME/content combinations.

### D5 — PDF work has page and byte bounds but no explicit execution deadline (confirmed)

The optional `pypdf` adapter caps input at 12 MiB, rejects encrypted PDFs and files over 500 pages, and extracts at most eight pages / 500,000 characters. However, the synchronous `PdfReader` construction and page extraction do not have a wall-clock deadline or a separate worker/resource budget in this adapter. The OCR adapter has subprocess timeouts, but OCR is not enabled by `DocumentService`.

Recommended correction: before enabling PDF more broadly, define a host-level execution boundary with enforceable timeout/cancellation and memory/resource limits. Do not claim that a page-count limit is equivalent to a time or memory limit. Add slow/malformed PDF regression cases where practical.

### D6 — Office XML extraction is intentionally narrow but not a structured XML parse (confirmed)

The DOCX/ODT path reads only allowlisted ZIP members and bounds entry count and expanded content; it does not extract archive paths to disk. It then strips markup with a regular expression rather than parsing XML. This avoids enabling entities through a general-purpose parser, but can mishandle valid XML text/markup and does not provide structural validation.

Recommended correction: evaluate the preserved `defusedxml` parser behind a small adapter with DTD/entities/external access forbidden and explicit input/depth/size limits. Retain the ZIP member allowlist and expansion bounds. Do not use global parser monkey-patching.

### D7 — CORE route wording and uploaded-document endpoint are separate (confirmed)

Natural-language prefixes such as “lis le document” and “analyse ce document” are classified as unavailable in `OrionServerCore._unavailable_domain()`. Actual document parsing is exposed through the authenticated upload endpoint, not by an automatic document attachment path in `POST /v1/tasks`.

This is not necessarily a defect: the API requires clients to upload bytes explicitly. Client documentation must make that distinction clear, and attachment transport/parity remains a separate integration item.

## Dependency and vendor disposition for this slice

- Current document processing relies primarily on Python standard-library modules in `orion_documents.py` and the workspace service.
- `pypdf` is optional and is not declared in the workspace's empty dependency list; PDF remains unavailable unless the host supplies it.
- The existing PDF/OCR host adapter is Termux-oriented because it uses `shutil.which`, subprocesses and temporary files. It should remain behind a host-adapter contract rather than being treated as a portable cross-platform service.
- Candidate preserved sources for a future narrow adaptation: `filetype` for content identification, `charset_normalizer` only if a deliberate non-UTF-8 policy is approved, and `defusedxml` for bounded Office XML parsing.
- No vendored package is considered integrated by this audit. No direct vendor import into CORE is recommended.

## Recommended implementation order

1. Resolve D2 first: make document module loading use the same trusted-origin check as other preserved capabilities.
2. Add direct DocumentService tests and a real server-path integration test (D3).
3. Reconcile the stale workspace README with the already-connected upload endpoint (D1).
4. Add content-vs-extension/MIME mismatch handling (D4), keeping detection advisory and bounded.
5. Evaluate a defused, bounded XML adapter for Office formats (D6).
6. Design a portable, enforceable PDF execution boundary before enabling PDF in more host profiles (D5).
7. Only then select a small vendor adaptation for the first document-ingestion vertical slice and update the capability matrix when tests prove it.

## Current evidence status

| Area | Status |
|---|---|
| Authenticated document upload endpoint | Present in source |
| Canonical CORE admission | Present in source |
| In-memory TXT/Markdown/CSV/JSON/HTML/DOCX/ODT parsing | Present in source; limited workspace integration coverage |
| Optional PDF text extraction | Present; host dependency and execution-boundary gaps remain |
| OCR through server DocumentService | Disabled |
| Document persistence/indexing/export | Not connected |
| Vendor components adapted into this path | None confirmed |
| Full service/API hostile-file validation | Incomplete |
| Runtime tests in this audit | Not run |

Do not mark this capability as fully validated or release-ready based only on the current static integration.
