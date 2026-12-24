# ORION SERVER — validation gates and current evidence

## Evidence available now
- Source branch base: `6bb2f41363919028c776d856934de81ce08c8295`.
- Dedicated branch exists: `orion-server-foundation`.
- 77 selected files are present under `ORION_SERVER/source/`.
- All 77 destination blob SHAs match the source commit exactly; zero mismatches.
- The source collection tree was read without truncation.
- Selected source excerpts confirm bounded sequential CORE admission, explicit memory-write gates, and Kiwix confirmation/integrity controls.

## Not yet verified
- No new server package has been built.
- No web, Kotlin, Android or Python test suite has been run against this new workspace.
- No end-to-end server/API/UI integration has been performed.
- No clean Termux or PC installation has been demonstrated.
- No complete dependency lock or SBOM exists.
- No exhaustive line-by-line audit of every preserved source file has been completed.

## Release checklist
- [ ] Static checks and import graph.
- [ ] Unit tests per capability.
- [ ] API contract tests and authentication/authorization tests.
- [ ] Sequential admission and queue saturation tests.
- [ ] Memory consent, encryption, backup and restore tests.
- [ ] Kiwix confirmation, resume, checksum and storage-budget tests.
- [ ] SSRF, path traversal, symlink, request-limit and secret-leak tests.
- [ ] Offline mode and degraded optional-dependency tests.
- [ ] Termux ARM64 clean install, upgrade, rollback and recovery.
- [ ] PC Linux x86_64 clean install, upgrade, rollback and recovery.
- [ ] Web and APK client contract compatibility.
