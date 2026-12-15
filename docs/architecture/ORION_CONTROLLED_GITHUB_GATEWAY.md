# ORION controlled GitHub gateway

## Implemented layers

The CORE contract defines a narrow host-injected boundary for reading an allowed source file, reading workflow-run metadata, submitting a single-file replacement, creating a work branch, and opening a draft pull request.

The Android module contains `AndroidGitHubRestBackend` for the fixed repository `lukebaemmanuel7-jpg/ORION-ULTIMATE`. It uses HTTPS, disables redirects, applies connect/read timeouts, bounds response/request sizes, rejects unsafe branch/path forms, and does not expose GitHub error bodies.

`AndroidGitHubSecurityComponents.kt` adds three host-side primitives:
- `AndroidKeystoreGitHubCredentialProvider`: AES-GCM encryption with an Android Keystore key; explicit store/revoke methods; no token hardcoded in the app.
- `AndroidHumanGitHubApprovalStore`: short-lived, single-use approvals fingerprinted against the exact run, agent, operation, branch, path, patch, title, and body.
- `AndroidFileGitHubAuditSink`: app-private JSONL append with fsync; metadata only, no patch or file content.

## Critical wiring and trust boundary — incomplete

These primitives are not yet wired into `OrionApplication`, a trusted settings/mission UI, or the agent runtime. The backend must remain unavailable to agents until the app:
- provisions a least-privilege, repository-scoped token through a trusted user-only surface (prefer a broker-issued short-lived credential); never accepts it from model output, task data, logs, or source;
- exposes credential provisioning/revocation only through a protected settings surface;
- calls `issueAfterHumanConfirmation` only after showing the exact operation and payload to the user and receiving an explicit confirmation;
- injects the approval store as the verifier and the file sink as the audit sink;
- enforces runtime permission checks and revocation before each operation;
- adds tests for Keystore persistence/revocation, approval binding/expiry/replay, audit failure, HTTP behavior, and a controlled GitHub test repository.

The local JSONL audit file is append-only through this interface and fsynced, but is not tamper-proof against a compromised/rooted device and is not a remote immutable ledger. Production deployment should add a trusted broker-side audit record.

## Patch envelope

For safety, the Android adapter does not accept a general unified diff. `REPLACE_FILE_AND_COMMIT` expects a single-file JSON replacement envelope:

    {
      "format": "ORION_FILE_REPLACEMENT_V1",
      "path": "orion-core/src/main/kotlin/example/Example.kt",
      "expectedBlobSha": "40-character-blob-sha",
      "content": "complete replacement file content"
    }

The path must exactly match the gateway request path. Existing files require the expected blob SHA for optimistic concurrency; omit it only when creating a new file. The adapter writes the approved content to the specified work branch using GitHub's Contents API. This is a direct commit after approval, not a dry-run proposal.

The run/path key is included in the commit message for traceability; durable idempotency and automatic retry reconciliation are not implemented. A network timeout after GitHub accepted a write must be reconciled by reading branch/file state before retrying.

## Authorization model

- Every request carries a validated runId and declared agentId.
- Reads are restricted to safe work branches and source/test/documentation extensions.
- main, master, release/production branches, hidden paths, CI workflows, Gradle configuration, secrets, credentials, keystores, and binary key material are denied.
- QA-01 is read/review-only and cannot write repository content.
- Patch, branch-creation, and PR operations require a one-time approval bound to the exact request.
- An approval ID supplied by a model is not proof of approval.
- If the pre-operation audit write fails, the backend must not be called.
- The adapter always opens pull requests as drafts. It exposes no merge, release, deployment, branch deletion, Actions administration, or secret-management method.

## Remaining limitations

The adapter and security primitives are code-present but not active: no credential provisioning UI, runtime binding, protected mission-approval UI, or end-to-end tests are implemented. The gateway's post-operation audit can fail after GitHub has already accepted a write; the host must reconcile this state. There is no UI mission-control surface yet.

Do not report GitHub access as operational, or mark agents active, until the missing host components and end-to-end tests are completed.

## Validation status

Security components and adapter have not been compiled or executed in this environment. No Android build, unit test, mock-server test, live GitHub integration test, or physical-device validation is claimed. Code presence is not evidence of a passing build.


## User confirmation screen

The Android app now has a non-exported `OrionGitHubOperationReviewActivity`, reachable from Settings. A human can choose a read or write operation, inspect the exact request payload, and explicitly confirm before execution. For write operations, the activity creates a short-lived, single-use approval bound to the exact request and passes it to the CORE gateway. The activity is not registered as an agent tool, and the gateway is not registered in the agent provider registry.

This is a manually operated UI flow, not autonomous agent GitHub access. The user must provision a least-privilege token in the separate security screen. Reads also require a provisioned token. All write operations still pass the CORE authorization policy and audit gate. The UI uses the CONNECT-01 declared role as the operator identity for the manually submitted request; it does not claim that an autonomous CONNECT-01 agent performed the action.

The UI flow and Android components have not been compiled or tested yet. Do not provision a production token or use the write actions until code review, build, tests, and a controlled test-repository exercise have passed.


## Durcissement complémentaire — issue #41

### Écritures GitHub ambiguës
L'adaptateur Android utilise maintenant `AndroidGitHubWriteAttemptLedger`, un registre persistant via SharedPreferences :
- une empreinte de la requête est associée à la clé run/path;
- l'état `STARTED` est persisté avant le PUT GitHub;
- une opération déjà marquée `COMPLETED` renvoie sa référence sans refaire le PUT;
- une opération restée `STARTED` après crash/timeout est considérée comme résultat inconnu et toute relance est bloquée;
- une clé réutilisée avec un contenu différent est refusée;
- le registre est limité à 256 entrées et refuse les nouvelles écritures à capacité atteinte.

Cette stratégie est volontairement conservatrice : après un résultat réseau ambigu, une vérification humaine de GitHub est nécessaire. Elle ne prétend pas réconcilier automatiquement le commit distant.

### Journal de sécurité local
Le fichier JSONL est maintenant limité à 1 MiB. À la limite, l'ajout échoue et le gateway bloque l'opération (fail-closed). Aucune ancienne entrée n'est supprimée ni tournée automatiquement. Une procédure d'export/archivage contrôlée reste à définir; le journal refuse les nouvelles entrées à 1 Mio au lieu de supprimer silencieusement des preuves.

### Sémantique UI
L'action `REPLACE_FILE_AND_COMMIT` effectue un remplacement intégral via l'API GitHub Contents et crée un commit immédiatement après confirmation. L'écran l'indique explicitement. Le contrat CORE utilise désormais le nom explicite `REPLACE_FILE_AND_COMMIT`.

### Limites restantes
- L'approbation est désormais créée par le callback positif d'un dialogue détenu par `AndroidHumanGitHubApprovalStore`; aucune API d'émission ne reçoit de booléen `confirmedByUser`.
- Les trois écritures (remplacement de fichier, création de branche et ouverture de PR) passent par le même registre idempotent. Un résultat réseau ambigu reste bloqué en `OUTCOME_UNKNOWN` jusqu'à réconciliation humaine.
- Le registre de tentatives est limité à 256 entrées et échoue en mode fermé à capacité atteinte.
- Les nouvelles modifications n'ont pas encore été compilées ni testées.
- Aucun jeton réel n'est configuré et aucune opération GitHub n'a été exécutée depuis ORION.


### Correction complémentaire — empreinte canonique
L'empreinte d'une écriture est calculée à partir d'un objet JSON structuré (branche, chemin, contenu et SHA attendu), plutôt qu'une concaténation de champs avec séparateurs. Cela évite les collisions de délimitation lorsque le contenu contient lui-même ces séparateurs. La présence d'un jeton est vérifiée avant de réserver une entrée du registre; une fois la requête réseau engagée, toute issue ambiguë reste bloquée jusqu'à réconciliation humaine.
