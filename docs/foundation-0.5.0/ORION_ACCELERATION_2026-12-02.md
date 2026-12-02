# ORION — Acceleration tranche (2026-12-02)

## Git safety
- Working branch: `integration/orion-completion-foundations-20261202`
- Base audited before edits: `c5059845afdf9d33799fa117d56b1738422637f5`
- `main` audited and preserved at `d5bae466f3e79552ff897716027e38326d1d59ac`

## Implemented in this tranche
- Added `AndroidEncryptedOrionMemoryRepository`.
- Structured memory journal now uses AES-256-GCM with a non-exportable Android Keystore key.
- Every persisted snapshot uses a fresh 96-bit nonce and authenticated format marker.
- Writes are staged to a temporary file, fsynced, and atomically replaced where supported.
- On first launch, the previous Base64/TSV structured-memory journal is migrated to encrypted storage; plaintext is deleted only after successful encrypted persistence.
- Failed writes restore the in-memory snapshot rather than leaving unpersisted facts visible as saved.
- MainActivity now injects the encrypted repository into OrionCore.
- Portable migration remains supported separately through the existing passphrase-based encrypted backup manager; Android Keystore keys are intentionally not exported.

## Commits
- `4f92c42f903baf7564c2d281bceab40980a8d8bd` — add Android Keystore encrypted structured memory.
- `1fcf4594061425e03dc191c08da23789e75fbb67` — connect encrypted memory repository to MainActivity/CORE.

## Validation and limitations
- PASS: repository writes were accepted by GitHub on the audited integration branch.
- NOT RUN: Gradle/JUnit/Android compilation; this execution environment has no Android SDK or Gradle installation.
- NOT TESTED: Keystore behavior, migration, tamper rejection, process restart, backup/restore, or performance on the Infinix X6725.
- IMPORTANT: this encrypts the structured `memory/facts.tsv` journal after migration. It does NOT yet encrypt the entire DATA tree: conversation history, general memory/knowledge TSV files, imported documents, and other files may remain plaintext.
- No claim is made that any of the other eleven unfinished domains became operational in this tranche.

## Security notes
- Loss/clearing of the Android Keystore key makes this device-bound encrypted journal unreadable. Users must create and safely retain portable encrypted DATA backups before device reset or app-data clearing.
- Keystore encryption is not a substitute for authenticated device lock, app-level access control, or encrypted backups.
