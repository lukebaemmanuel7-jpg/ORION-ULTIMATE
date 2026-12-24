# ORION Android & Termux Federated Revocation Specification (v0.5.0-remix1)

## Architecture Overview
The federated synchronization and revocation subsystem links Android clients with Termux execution environments through strict cryptographic and architectural controls:
1. **CORE Authority**: CORE acts as the sole central authority governing trust policies, permission approvals, and cryptographic validation.
2. **Revocation Pipeline**: Revocations are transmitted securely via HTTPS (`/api/federation/revocations`) with mutual authentication, Bearer tokens, and signature verification.
3. **Outbox & ACKs**: Android outbox stores encrypted sync events; ACKs are cryptographically signed and bound to exact event payload bytes with strict anti-replay protection.
4. **Fail-Closed Security**: Any missing manifest, corrupt key, or signature mismatch immediately triggers fail-closed rejection and tombstone persistence.
