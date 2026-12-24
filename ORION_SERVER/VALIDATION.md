# ORION SERVER — validation gates and evidence

## Verified repository state
- Dedicated branch: `orion-server-foundation`.
- Source commit: `6bb2f41363919028c776d856934de81ce08c8295`.
- Source mirror contains 103 non-test files and 59 preserved tests (162 files total).
- No historical archive snapshots are present in `ORION_SERVER/source/`.
- Initial 77 selected files were independently verified by exact Git blob SHA equality.
- Subsequent dependency closure, build manifests and tests were sourced by exact paths/blob IDs from the same source commit tree.
- Static inspection discovered and added direct internal imports initially omitted: keyring, voice, skill config, federation, sync HTTPS/trust, Termux runtime, sync inbox/protocol/replay/batch/journal, conversation, language profile, calculator and voice adapter.

## Not performed
- No build or test command was run against this branch.
- No API/server end-to-end integration is complete.
- No clean Termux or PC installation has been demonstrated.
- No complete dependency lock/SBOM or exhaustive dynamic import scan exists.
- No exhaustive line-by-line review of every preserved file has been completed.

## Release checklist
- [ ] Complete static/import scan, including dynamic imports and native modules.
- [ ] Python import smoke tests and selected Termux tests.
- [ ] Shared Kotlin unit tests and web TypeScript tests.
- [ ] API contract, auth, permission and request-bound tests.
- [ ] CORE one-active/one-waiting admission and failure-recovery tests.
- [ ] Memory consent, key custody, encryption, backup/restore tests.
- [ ] Kiwix confirmation, resumability, SHA-256 and storage-budget tests.
- [ ] SSRF, path traversal, symlink, concurrency and secret-leak tests.
- [ ] Offline and optional-dependency degradation tests.
- [ ] Termux ARM64 clean install, upgrade, rollback and recovery.
- [ ] PC Linux x86_64 clean install, upgrade, rollback and recovery.
- [ ] Browser and APK client contract compatibility.
