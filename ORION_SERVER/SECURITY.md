# ORION SERVER — security and permission baseline

## Non-negotiable boundaries
- CORE is the sole policy and orchestration authority.
- One active top-level request and at most one waiting request; no unreviewed parallel task execution.
- Bind the local service to loopback by default. Remote access requires an explicit, authenticated configuration.
- Never expose arbitrary shell execution, arbitrary filesystem paths, raw proxying or unrestricted process control through the API.
- Personal memory is opt-in and only written after explicit user intent plus the relevant setting.
- Large offline-library downloads require a confirmation gate, allowlisted sources, size limits, resumability and integrity verification.
- Microphone/camera, automation, sync, exports and other side effects remain disabled until separately authorized.
- Treat web results, documents, plugins, imported archives and agent outputs as untrusted input.
- Keep secrets and encryption keys outside source control; host adapters provide protected key custody.

## Operational controls to implement and test
- Authentication token lifecycle, constant-time comparison and rotation.
- Request size/time/concurrency limits and safe shutdown.
- Path canonicalization, symlink resistance, atomic writes and rollback.
- SSRF controls, DNS/IP validation, redirect revalidation and allowlists.
- Audit events without leaking personal content or secrets.
- Backup/restore drills and schema migration rollback.
- Permission checks at CORE and again at the capability boundary.

This document is a design baseline. It does not certify every preserved implementation or the new server as secure.
