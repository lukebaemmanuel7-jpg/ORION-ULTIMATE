# ORION controlled GitHub gateway

## Implemented layers

The CORE contract defines a narrow host-injected boundary for reading an allowed source file, reading workflow-run metadata, submitting a single-file replacement, creating a work branch, and opening a draft pull request.

The Android module now contains AndroidGitHubRestBackend for the fixed repository lukebaemmanuel7-jpg/ORION-ULTIMATE. It uses HTTPS HttpURLConnection, disables redirects, applies connect/read timeouts, bounds response/request sizes, rejects unsafe branch/path forms, and does not expose GitHub error bodies. It has no token persistence.

## Credential boundary — not yet wired

OrionGitHubCredentialProvider is an injected interface only. There is deliberately no default implementation and no credential is currently stored or fetched by the app. A production provider must use Android Keystore-backed encryption or a trusted broker that issues short-lived, repository-scoped credentials. Never place a token in source, BuildConfig, plaintext preferences, model context, task payloads, logs, analytics, or UI.

The backend must not be registered or exposed to agents until all of the following exist:
- a reviewed credential provider with rotation/revocation;
- a human approval verifier bound to the exact run, agent, operation, branch, and payload;
- a durable append-only audit sink;
- application/runtime wiring that supplies those dependencies;
- integration tests against a mock HTTP server and a controlled GitHub test repository.

## Patch envelope

For safety, the Android adapter does not accept a general unified diff. PROPOSE_PATCH expects a single-file JSON replacement envelope:

    {
      "format": "ORION_FILE_REPLACEMENT_V1",
      "path": "orion-core/src/main/kotlin/example/Example.kt",
      "expectedBlobSha": "40-character-blob-sha",
      "content": "complete replacement file content"
    }

The path must exactly match the gateway request path. Existing files require the expected blob SHA for optimistic concurrency; omit it only when creating a new file. The adapter writes the approved content to the specified work branch using GitHub's Contents API. This is a direct commit after approval, not a dry-run proposal. The caller must therefore obtain approval before invoking it and must inspect the resulting commit.

The run/path key is included in the commit message for traceability; this adapter does not yet provide durable idempotency or automatic retry reconciliation. A network timeout after GitHub accepted a write must be reconciled by reading the branch/file state before retrying.

## Authorization model

- Every request carries a validated runId and declared agentId.
- Reads are restricted to safe work branches and source/test/documentation extensions.
- main, master, release/production branches, hidden paths, CI workflows, Gradle configuration, secrets, credentials, keystores, and binary key material are denied.
- QA-01 is read/review-only and cannot write repository content.
- Patch, branch-creation, and PR operations require an approval identifier.
- The host-supplied approval verifier must independently bind approval to the exact request. An approval ID supplied by a model is not proof of approval.
- The audit sink must be durable and append-only. If the pre-operation audit write fails, the backend must not be called.
- The adapter always opens pull requests as drafts. It exposes no merge, release, deployment, branch deletion, Actions administration, or secret-management method.

## Remaining limitations

The adapter is code-present but not active: no secure credential provider, approval verifier, durable audit sink, or runtime binding is implemented. The gateway's post-operation audit can fail after GitHub has already accepted a write; the host must reconcile this state. The adapter's HTTP behavior and Android compilation have not been tested. There is no UI mission-control surface yet.

Do not report GitHub access as operational, or mark agents active, until the missing host components and end-to-end tests are completed.

## Validation status

CORE policy tests are present but have not been executed. No Android build, mock-server test, live GitHub integration test, or physical-device validation is claimed. Code presence is not evidence of a passing build.
