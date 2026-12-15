# ORION controlled GitHub gateway

## Scope of this slice

The CORE now defines a narrow, host-injected contract for:
- reading an allowed source/documentation file;
- reading CI status for an allowed branch;
- proposing a bounded patch to one approved path;
- creating a work branch;
- opening a pull request.

The CORE contract does **not** contain a GitHub token, HTTP client, shell executor, or credentials. A trusted host adapter must implement `OrionGitHubBackend`. The adapter must be bound to the single ORION repository and must independently validate every patch before creating Git objects.

## Authorization model

- Every request carries a validated `runId` and declared `agentId`.
- Reads are restricted to safe work branches and source/test/documentation extensions.
- `main`, `master`, release/production branches, hidden paths, CI workflows, Gradle configuration, secrets, credentials, keystores, and binary key material are denied.
- QA-01 is read/review-only and cannot write repository content.
- Patch, branch-creation, and PR operations require an approval identifier.
- The host-supplied `OrionGitHubApprovalVerifier` must verify that the approval was issued by the human owner and is bound to the exact run, agent, operation, branch, and payload. An approval ID supplied by the model is not proof of approval.
- The audit sink must be durable and append-only. If the pre-operation audit write fails, the backend is not called. Patch contents and file contents are deliberately excluded from audit entries.
- Patch idempotency is scoped to run ID and target path.

## Required host adapter safeguards

Before implementing `OrionGitHubBackend`, the host must:
1. keep credentials outside model context and outside CORE;
2. use a repository-scoped credential with the minimum required permissions;
3. parse patches and reject multi-file or path-mismatched changes;
4. re-apply the protected-path and branch rules server-side;
5. enforce diff-size limits, secret scanning, and optimistic concurrency against the expected base SHA;
6. create commits only on dedicated work branches;
7. never expose merge, release, deployment, branch deletion, Actions administration, or secret-management methods;
8. return immutable GitHub references and record the resulting commit/PR IDs.

## Current limitations

This is the policy and interface layer, not a functioning GitHub network adapter. It cannot yet read or write GitHub from the Android app. The approval verifier, durable audit sink, backend implementation, mission UI, and end-to-end tests remain to be integrated. Do not register this gateway as an active capability until those host components are implemented and verified.

## Validation status

Unit tests are added for branch/path denial, traversal, explicit approval, forged approval rejection, QA write denial, audit fail-closed behavior, patch bounds, and audit content minimization. Tests have not yet been executed; their presence is not evidence of a passing build.
