# ORION Termux launch readiness

Branch: `architecture/adaptive-multiplatform-core-v2`  
PR: #12 (draft; do not merge before validation)

A source implementation is not considered operational until its tests run and
its behaviour is checked on the target Infinix X6725.

## P1 — Consolidate installation
- [x] Shared `ORION_DATA_ROOT` convention is used by the Termux launcher and shortcut.
- [x] Provide an atomic, idempotent Widget shortcut installer that refuses to overwrite an unrelated shortcut (runner test added; NOT RUN).
- [x] Add opt-in, idempotent dependency installer for Python, Termux:API, sync crypto, optional PDF/OCR; it never downloads/replaces a GGUF or migrates user data (Bash syntax check added; NOT RUN on device).
- [x] Implement explicit preview/confirmation migration; source files are retained (device migration execution still pending).
- [x] Exercise installer twice in temporary HOME and prove unrelated shortcut preservation (development smoke test PASS; device install pending).

## P2 — Local model launcher
- [x] Explicit environment-based llama.cpp executable and model paths.
- [x] Require model SHA-256; hash in 1 MiB blocks and reject mismatches before spawning.
- [x] Bounded context/thread settings, single inference slot, 128/64 batch limits, and loopback bind.
- [x] Bounded health wait, GGUF checksum verification, refusal of unmanaged port-8080 services, and graceful terminate/kill for the owned process.
- [ ] Verify actual llama.cpp build compatibility and model startup on the Infinix.
- [ ] Measure peak RAM, storage use and temperature on the Infinix X6725.

## P3 — ORION API
- [x] Retire the legacy 8002 server from the active launch path; keep its reference source untouched.
- [x] Establish one authoritative loopback API + JARVIS UI on 127.0.0.1:8002, backed by the same Termux runtime.
- [x] Expose `/health`, status, chat, history, skills, document import/save, voice and translation routes.
- [ ] Run real API failure, timeout and unavailable-model tests on Termux.

## P4 — JARVIS interface
- [x] Responsive loopback-only web console with status and conversation.
- [x] Bounded JSON request handling and local-origin checks.
- [x] Launcher supports `--web`; Widget requests the web interface.
- [x] Widget reads only dedicated `~/.orion-env`, not interactive `~/.bashrc`.
- [x] Optional conversation persistence and bounded `/api/history` restore in the UI.
- [ ] Run all web-console tests in Termux.
- [ ] Verify browser launch, mobile layout and history restoration on Android.
- [x] Add a skills catalog panel with explicit grant/revoke and enable/disable controls outside the conversation.
- [x] Add browser file-picker document import, explicit OCR opt-in and selected-excerpt save.
- [ ] Complete memory, automations, settings and remaining voice screens.

## P5 — Shared memory
- [x] Verify portable Kotlin contract: `<root>/data/<area>/<domain>/`.
- [x] Correct Termux default root to `$HOME/ORION_DATA` to prevent `data/data/`.
- [x] Apply 0700 to Termux memory directories and 0600 to its lock file.
- [x] Route skills, automation, trust records and sync stores under the same `data/` tree.
- [x] Place skills, automation, trust records and sync journals under the same `data/` tree.
- [x] Give repeated identical conversation turns unique record identities.
- [x] Add restart/layout/permissions/repeated-turn tests (source added; execution pending).
- [x] Add explicit preflight + confirmation migration from legacy `data/data/` to `data/`; copy-only, collision-safe and resumable, source retained.
- [ ] Run migration against the actual Infinix data directory and inspect the resulting report.
- [ ] Add corruption recovery, quota, snapshot and rollback acceptance tests.

## P6 — Feature adapters
- [x] Optional bounded PDF text extraction through `pypdf`.
- [x] Explicit PDF OCR through Poppler/Tesseract; max 8 pages, 1600-pixel render and bounded command timeout.
- [x] CLI requires `/document --ocr PATH` before OCR can run.
- [x] Local Qwen FR/EN translation with quality warnings; dictionary fallback reports quality and coverage as partial.
- [ ] Run real Web provider tests and verify explicit selection before memory save.
- [x] Add concrete grant-gated handlers for memory search, Web search, selected-document reading, model/device status, TTS and Android app launch; local-change skills still require explicit confirmation.
- [x] Add explicit personal-memory opt-in; default remains disabled.
- [x] Implement persistent reminder create/cancel handlers with explicit skill grant and per-reminder confirmation.
- [x] Attempt Termux:API notifications while ORION is running; due reminders remain visible when the API is unavailable.
- [ ] Validate real Android notification permission and delivery on the Infinix; reminders are not independent Android alarms.
- [ ] Verify document import, permissions, corruption handling and quotas on-device.

## P7 — Voice
- [x] Microphone remains disabled by default; one-shot listening requires explicit enablement.
- [ ] Verify Termux:API app/package pairing and Android microphone permission.
- [ ] Test one-shot French speech recognition and French TTS on device.
- [ ] Test clean fallback when Termux:API is missing.

## P8 — Service supervisor
- [x] Qwen subprocess lifecycle has bounded startup and cleanup within the launcher session.
- [x] Add a kernel-managed exclusive instance lock; duplicate starts are rejected and stale ownership is released automatically after process exit.
- [ ] Add explicit stop/restart/status commands for the whole runtime.
- [ ] Test force-stop, process crash and device restart behaviour.

## P9 — One-touch shortcut
- [x] Widget installer creates a private `~/.shortcuts/ORION.sh`.
- [x] Shortcut starts managed Qwen, conversation persistence and the unified API/JARVIS UI on port 8002.
- [x] Temporary-HOME installer generation and Bash syntax smoke test PASS in the development container.
- [ ] Verify Termux:Widget installation, permissions and direct browser opening on Android.
- [x] Reject concurrent Widget/CLI starts and recover stale lock ownership after process death.

## P10 — Device acceptance
- [ ] Run the complete Termux Python test suite on the target installation.
- [ ] Run all sync/federation tests.
- [ ] Test cold start, relaunch, force-stop, low-memory and model failure.
- [ ] Verify persistence after restart and safe shutdown.
- [ ] Record RAM, storage, temperature, ports and logs from the Infinix X6725.
- [ ] Do not declare Termux release-ready before all acceptance checks pass.

## Current validation truth
- Four isolated PDF/OCR adapter checks: PASS in the development container.
- Five isolated legacy-layout migration checks: PASS in the development container.
- Three isolated single-instance lock checks: PASS in the development container.
- Six isolated Qwen supervisor checks: PASS in the development container.
- Six isolated reminder-store checks: PASS in the development container.
- Widget installer repeated-install and foreign/symlink protection smoke tests: PASS in the development container.
- Real pypdf extraction smoke test: PASS.
- Real Poppler rendering + Tesseract OCR smoke test: PASS.
- Widget installer and generated shortcut Bash syntax: PASS in temporary HOME.
- New repository unit tests: ADDED; NOT RUN as a complete suite.
- Focused isolated harnesses: PDF/OCR 4 PASS; migration 5 PASS; instance lock 3 PASS; Qwen supervisor 6 PASS; cleanup 2 PASS. These harnesses do not replace the repository test runner.
- `run_termux_checks.sh`: ADDED; NOT RUN in Termux.
- llama.cpp/Qwen actual startup, browser, Widget, voice and Android lifecycle: NOT TESTED on device.
- Android APK build and Infinix acceptance: NOT TESTED.
- No claim is made that the Termux build is fully launch-ready.

## Latest development notes
- The Termux data root now matches the portable Kotlin path contract and no longer nests `data/data/`; skills, automation, trust records and sync stores are also routed under `data/`.
- Added an explicit migration command for old `data/data/` records; it previews, requires the exact confirmation `OUI`, checks collisions before copying and never deletes the source.
- Conversation history is persisted as unique turns and can be restored by the local JARVIS console when enabled.
- PDF/OCR support is optional and bounded; missing dependencies produce an unavailable extraction path rather than an invented result.
- The Qwen supervisor requires `ORION_GGUF_SHA256` and refuses a mismatched model before process creation.


## Latest implementation pass — document pipeline and startup integrity
- Connected the existing optional Termux PDF/OCR adapters through the runtime. Missing pypdf is reported as unsupported rather than a fabricated extraction failure.
- Hardened OCR output handling: Tesseract writes into the private temporary directory; ORION validates the output file and caps its size before reading it. Subprocess diagnostics are discarded to avoid unbounded stderr capture.
- Added PDF/OCR input validation (non-empty bytes, 12 MiB input ceiling, 500,000-character ceiling).
- Qwen startup now requires a 64-hex SHA-256 value in ORION_GGUF_SHA256, recalculates the GGUF digest in 1 MiB blocks, and rejects mismatches before reusing an existing local /health endpoint or starting a process.
- The Widget preflight and quick-start guide now require and explain the GGUF checksum.
- The web console serializes concurrent chat requests to protect the shared dialogue/runtime state.
- Added concurrency, PDF/OCR bound and Qwen checksum tests. Focused Qwen and PDF/OCR harness checks have PASS results; the full repository suite remains NOT RUN.


## Latest audit — memory migration and Termux safety
- Legacy migration preview now checks every path component beneath its root and rejects symbolic-link parent directories, preventing a `data/` or `knowledge/` symlink from redirecting reads outside the selected legacy tree. Added a regression test; NOT RUN.
- Added bounded PDF adapter input validation and moved Tesseract output from captured stdout into a private temporary file with a strict output-size check. OCR remains explicit opt-in. Added tests; NOT RUN.
- Added serialized access to the shared dialogue runtime when concurrent browser requests arrive. Added a concurrency regression test; NOT RUN.
- Fixed the conversation-restart test to assert role tags rather than the unique subject identifier.
- Required GGUF SHA-256 verification before any local Qwen endpoint is reused. A healthy unrelated process on port 8080 cannot bypass the configured model checksum check.
- The full repository suite has not been executed in this development environment. Focused isolated harness results are listed in Current validation truth; run `bash run_termux_checks.sh` in Termux before first device launch.


## Latest iteration — voice controls and safe installer
- Added dedicated voice controls to the dashboard, outside the conversation composer: explicit microphone enable/disable, one-shot listen that fills the message field without auto-sending, and TTS for the latest assistant response.
- Added bounded JSON routes for voice enable/listen/speak. Listening is rejected unless the microphone has first been explicitly enabled. TTS is a separate user action.
- Added unit tests for microphone consent, transcription and speech output; the repository voice tests remain NOT RUN.
- Made the Widget installer atomic and idempotent for its own marked shortcut. It refuses to overwrite an unrelated existing ORION.sh.
- Expanded the Termux check runner to install twice in a temporary HOME and verify a foreign shortcut remains untouched; equivalent local smoke check PASS.
- The real Termux:API pairing, Android microphone permission and spoken French output still require device validation.


## Launch gate remains closed
The repository source is progressing, but the Termux runtime has not yet passed its own validation runner and has not been accepted on the Infinix X6725. Do not launch this branch as the daily ORION replacement until the runner reports PASS and the device checks in P7/P9/P10 are completed.

- Added explicit partial-document warnings when PDF text extraction or OCR reaches the configured page limit; callers can distinguish complete from partial content. Regression tests added; NOT RUN.


## Latest service lifecycle iteration
- Added an exclusive flock-based Termux runtime lock stored in `data/.orion-runtime.lock` with 0600 permissions. A second Widget/CLI launch is rejected; the kernel releases ownership after normal exit or process death.
- The launcher acquires the lock before migration or Qwen startup and releases it through nested cleanup guarantees, even if runtime close or Qwen stop raises.
- Added 3 lock tests and ran an isolated local harness: all 3 PASS. Qwen supervisor tests: 6 PASS. Launcher cleanup regression checks: 2 PASS.

- Widget installer idempotence, generated-script syntax and protection of a foreign ORION.sh were exercised in a temporary HOME: PASS.

- Qwen supervisor now refuses any unmanaged service already answering on port 8080, even after verifying the configured GGUF checksum. A focused regression test is added; NOT RUN.

- Connected the Termux translator to the local Qwen model. Text is chunked at whitespace boundaries; model output is labelled as model-generated with a terminology review warning. If the model is unavailable, ORION falls back to the clearly labelled partial offline dictionary. Unit tests added; NOT RUN.

- Audited the existing one-touch launcher, data-layout migration and concrete default skill handlers. Added a regression test for the migration destination-parent symlink preflight and a new test module for safe device status / Android app-launch handlers. Both NOT RUN.


## Latest skill integration iteration
- Added concrete handlers for memory search, Web search, the explicitly selected document, local model health, device resource summary, TTS, explicit personal-memory saving and Android app launch. No arbitrary shell execution or user-supplied script support was added.
- Every skill still requires a persistent per-skill grant. Local-change capabilities (personal memory save and app launch) also require the existing explicit confirmation gate. Personal memory remains disabled unless `ORION_ENABLE_PERSONAL_MEMORY=1` is set deliberately.
- Exact skill triggers and follow-up argument/confirmation turns now route through the skill runtime instead of falling back into ordinary chat.
- Added a skills panel outside the conversation with grant/revoke and enable/disable controls, plus loopback JSON routes that require an explicit `confirm: true` field and reject grants when an adapter is unavailable.
- Added runtime and web-console regression tests; the full repository test suite remains NOT RUN.

- Added a French ↔ English translation panel to the JARVIS web interface and a bounded `/api/translate` route. The response exposes quality, coverage and warnings; chat and translation share a model lock to prevent concurrent inference. API tests added; NOT RUN.

- Added a mocked Qwen launch test proving CPU-only startup uses one inference slot and bounded batch sizes. NOT RUN.


## Latest reminder integration iteration
- Added a private SQLite reminder store under `data/reminders/`, with bounded titles/delays, a 500-active-reminder quota, cancellation, due queries and idempotent notification marking.
- Added `reminder.create` and `reminder.cancel` concrete handlers. Both require per-skill permission; local changes also pass through the explicit confirmation gate.
- The dashboard now displays active and due reminder counts.
- The runtime checks due reminders during status refresh and attempts `termux-notification` only when available. If Termux:API is absent or notification delivery fails, the reminder remains due and visible in the dashboard.
- Added 6 reminder tests and ran an isolated local harness: all 6 PASS. Real Android notification delivery remains NOT TESTED.

## CI observation — 30 November 2026
- Latest observed Termux workflow run: `46362078462` (run 942), conclusion `failure`; its job reports `runner_id: 0` and `steps: []`.
- Latest observed Core JVM workflow run: `46362078532` (run 1308), conclusion `failure`; its job reports `runner_id: 0` and `steps: []`.
- Latest Android workflow run: `46362078503` (run 496), also failed with `runner_id: 0` and `steps: []`. All three latest jobs failed before a GitHub-hosted runner executed any step. They are infrastructure/billing-blocked observations, not evidence that the source tests passed or failed. The local Termux runner remains the executable validation path once the branch is available on the phone.

## Validation scope clarification
The focused PASS harnesses listed above belong to earlier isolated revisions of those components. Subsequent edits added further regression tests and changed several behaviours (notably PDF truncation reporting, OCR page ordering, Qwen port ownership and the translation/web routes); those newer tests have NOT RUN. The full 34-file Termux test suite has not run in this session.

- Added `install_orion_termux.sh` with read-only check mode and explicit `--install`, `--pdf`, and `--ocr` options. The script refuses non-Termux environments and does not provision model binaries or user data. The validation runner now syntax-checks it; execution remains pending in Termux.


## Latest unified API iteration
- Reassigned the active Termux API and JARVIS web interface to the established port 8002. The same loopback-only server now provides `/health`, `/api/status`, `/api/chat`, `/api/history`, `/api/skills`, document import/save, voice and translation. It uses one `OrionTermuxRuntime`; the older reference `server.py` is not started, so it cannot create a parallel brain or memory.
- Port 8002 conflicts fail closed; the launcher does not silently choose another port. The old service must be stopped cleanly before first launch if it still occupies 8002.
- Added API health and occupied-port regression tests. The repository web/API tests remain NOT RUN; JavaScript syntax check PASS in the development container.

- Document selections are now tied to a random per-import token (bounded to the eight most recent imports), so importing a second file cannot accidentally save excerpts from the wrong document. The web API serializes import/save operations and returns the token to the browser. Runtime and API regression tests added; NOT RUN.
- Web authority validation now parses the complete `Host` and `Origin` authorities, rejects credentials, malformed/empty authorities, non-loopback hosts, HTTPS origins and mismatched ports. Nine hostile-header cases are covered by the API regression test; the isolated URL-parsing harness passed 11 allow/deny scenarios, but the repository HTTP test remains **NOT RUN**.
- The optional `--voice` dependency path now rechecks all three Termux:API commands after package installation instead of assuming the package supplied them. An isolated shell harness passed both the all-present and missing-command cases; the actual installer remains **NOT RUN in Termux**.
- `LocalQwenClient` now rejects malformed ports, non-root endpoint paths, credentials, non-local schemes/hosts and out-of-range response limits. Six URL/configuration regression cases were added; an isolated harness accepted 3 valid local URLs and rejected 8 invalid configurations. Repository runtime tests remain **NOT RUN**.
- The three latest GitHub Actions jobs entered `failure` before any step was reported (empty step lists); their log downloads are unavailable (404). This does not identify a source-code failure, but it also provides no passing CI evidence.
- `reminder.list` is now a concrete Termux skill, with persistent-grant checks and a runtime integration test. The test is **ADDED / NOT RUN**.
- Current Termux Python suite: 34 test modules. Full repository suite and the newest web-security regression tests remain **NOT RUN**. No Termux/Android device validation has been performed.


## Latest web authority hardening — 30 November 2026
- Tightened the loopback API request guard: `Host` authorities containing a path, query or fragment are now rejected; `Origin` values must be a pure HTTP origin with no path, query or fragment. This closes malformed-authority cases that were not covered by hostname/port checks alone.
- Added 5 HTTP regression inputs: Host path/query and Origin path/query/fragment (the test suite now includes these alongside the earlier hostile cases).
- Source and test edits were re-fetched from the active branch and checked for the expected guards/cases. An isolated `urlsplit` harness passed 3 valid local combinations, rejected 6 hostile Host values and rejected 7 hostile Origin values.
- The isolated harness is not the repository HTTP test. `test_orion_termux_web.py` and the full 34-module Python suite remain **NOT RUN**; Termux and Infinix validation remain **NOT TESTED**.


## Exact-port enforcement for local API — 30 November 2026
- The local web guard now requires the effective port in both `Host` and `Origin` to equal the actual bound API port. An omitted port is treated as HTTP default port 80, not as a wildcard; this prevents an authority for another port from being accepted merely because its hostname is loopback.
- Added two regression inputs for an omitted-port Host and Origin. Combined current hostile-header coverage is 7 Host values and 9 Origin values.
- Re-fetched source and tests from the active branch. A local isolated parser harness passed 3 valid loopback combinations and rejected all 7 hostile Host values and 9 hostile Origin values.
- The repository HTTP tests and full Python suite remain **NOT RUN**. The isolated harness does not substitute for those tests; Termux and Infinix validation remain **NOT TESTED**.


## Correctif de lecture documentaire — 30 novembre 2026
- `OrionTermuxRuntime.import_document()` ouvre maintenant le fichier sélectionné avec `O_NOFOLLOW` lorsque le système le prend en charge, vérifie le descripteur avec `fstat()`, refuse les fichiers non réguliers et applique le plafond de 12 Mio pendant la lecture.
- La taille réellement lue doit correspondre à la taille initiale du descripteur; une modification détectée pendant la lecture annule l'import.
- Deux tests de régression ont été ajoutés (refus d'un lien symbolique final et import d'un fichier régulier). Ils sont **ADDED / NOT RUN**; aucune validation Termux/Android n'est revendiquée.


## Audit runtime / automatisations / cycle de vie — 30 novembre 2026
- Le champ `runtime` de `/api/status` ne déclare plus `ready` si le contrôle de santé du moteur local échoue ou ne peut pas être confirmé : il passe à `degraded`, avec `readiness_reason`. Un test de régression correspondant a été ajouté (**ADDED / NOT RUN**).
- Le terminal Termux expose désormais la gestion des routines autorisées : ` /automation list`, `create device.status|model.status MINUTES`, `enable ID`, `disable ID`, `delete ID`, `run`, `history`. Seules les compétences de statut en lecture seule peuvent être planifiées; elles doivent aussi être accordées dans les permissions ORION.
- Limite importante inchangée : il n'existe pas de planificateur en arrière-plan. Les routines ne sont évaluées que lorsque l'utilisateur lance explicitement `/automation run`. L'interface Web JARVIS ne présente pas encore de panneau de gestion des routines; les commandes ci-dessus appartiennent à l'interface terminal.
- Les rappels ne constituent pas des alarmes Android indépendantes : leur remise dépend du runtime actif et de Termux:API. L'arrêt du runtime suspend leur remise.
- Les contrôles de cycle de vie restent partiels : le terminal possède `/status` et une fermeture ordonnée dans le flux principal, mais aucune commande unifiée dédiée `stop/restart/status` pour piloter un runtime déjà lancé depuis un autre processus n'est revendiquée.
- Les modifications ci-dessus sont présentes dans la branche, mais les tests Python, le parcours terminal, les notifications Termux:API et l'interface Web restent **NOT RUN / NOT TESTED** dans cet environnement.



## Audit complémentaire — mémoire, cycle de vie, permissions et interfaces (30/11/2026)

### Mémoire portable et reprise après interruption
- Les enregistrements .ormem restent indépendants et vérifiés par checksum; une écriture validée utilise un fichier temporaire privé, fsync, remplacement atomique puis synchronisation du répertoire.
- Le verrou du dépôt utilise maintenant flock (au lieu de verrous POSIX par processus) pour sérialiser aussi les accès concurrents entre instances du dépôt dans un même processus, ainsi qu'entre processus coopérants.
- La lecture d'un enregistrement refuse les fichiers non réguliers, les liens symboliques finaux, les tailles supérieures à 64 Kio et les changements de taille pendant la lecture.
- Ajout de inspect_integrity() et recover_corrupt_records(): les enregistrements endommagés sont signalés individuellement; les fichiers réguliers corrompus peuvent être déplacés atomiquement dans data/security/quarantine/, sans supprimer leurs octets. Les liens symboliques et fichiers non réguliers sont signalés mais ne sont pas déplacés.
- CLI: /memory check et /memory recover (confirmation exacte OUI). API locale: GET /api/memory/health et POST /api/memory/recover avec confirm: true; le panneau JARVIS expose les mêmes contrôles.
- Le statut runtime devient degraded si le moteur local ou le dépôt mémoire ne peut pas être confirmé opérationnel. Une conversation peut continuer sans injecter de souvenirs si la recherche mémoire échoue; l'indisponibilité est annoncée dans la réponse.
- La persistance des conversations demeure opt-in (--save-conversations). Les souvenirs personnels demeurent soumis au réglage et à la demande explicite.
- Limites: le format .ormem n'est pas chiffré au repos; la quarantaine est une récupération conservatrice, pas une réparation du contenu corrompu; les liens symboliques/non-réguliers exigent une intervention manuelle. Les garanties de coupure électrique dépendent toujours du système de fichiers et du matériel.

### Cycle de vie du runtime et de la console
- La fermeture du runtime tente toujours d'annuler les compétences en attente même si la fermeture du journal de synchronisation échoue.
- La fermeture de la console JARVIS garantit server_close() même si shutdown() lève une exception; l'instance reste marquée active jusqu'à la fermeture du socket, ce qui évite une course avec un redémarrage concurrent.
- Tests de non-régression ajoutés pour l'arrêt idempotent et le redémarrage de la console, et pour le nettoyage du runtime en cas d'erreur de fermeture.
- Toujours non implémenté: commande de contrôle externe unifiée stop/restart/status pour piloter un runtime déjà lancé depuis une autre session. Le flux courant se termine par Ctrl+C, /quit ou arrêt du processus; les notifications de rappels cessent avec le runtime.

### Permissions et cohérence des compétences
- Le catalogue Termux renvoie maintenant toutes les compétences intégrées, y compris les compétences désactivées, avec états séparés: enabled, registered, granted, adapter_available, platform_available et available.
- Le CLI /skills, l'API /api/skills et le panneau JARVIS utilisent le même catalogue d'état. Une compétence désactivée reste visible et peut être réactivée.
- Un accord de permission est refusé si l'adaptateur concret ou l'autorisation de plateforme est indisponible; la vérification de permission est toujours répétée à l'exécution/confirmation.
- Les contrôles de compétences restent limités aux adaptateurs intégrés; aucune exécution de shell ou de code fourni par l'utilisateur n'est exposée.

### Automatisations et parité CLI/API/JARVIS
- Les routines autorisées device.status et model.status sont désormais exposées par CLI, API locale /api/automations et panneau JARVIS: création, activation/désactivation, suppression, consultation et lancement manuel.
- Les intervalles sont bornés de 15 minutes à un an; seules les compétences de statut en lecture seule sont acceptées.
- L'API exige confirm: true pour les mutations et le lancement manuel. L'exécution reste soumise aux permissions des compétences.
- Aucun planificateur en arrière-plan n'est créé: l'interface indique explicitement « exécution manuelle uniquement ». Les rappels restent dépendants du runtime actif et de Termux:API.

### Contrôles ajoutés et état d'exécution
- Régressions ajoutées: interruption avant remplacement atomique, taille mémoire excessive, verrouillage entre instances, quarantaine non destructive, catalogue de compétences désactivées, disponibilité avant attribution de permission, dégradation/récupération mémoire, arrêt du runtime en erreur, arrêt/redémarrage de console, endpoints HTTP de mémoire et d'automatisation.
- Tous ces tests sont ADDED / NOT RUN dans cette session. Le runner run_termux_checks.sh couvre compilation Python, syntaxe Bash, installateur de raccourci en HOME temporaire et découverte complète des tests unitaires.
- Aucun test Termux, aucune suite complète, aucun test de coupure réelle, aucun lancement Qwen et aucune validation sur Infinix n'ont été exécutés ici.
- La porte de lancement reste fermée jusqu'à un PASS du runner complet sur Termux et aux contrôles d'acceptation sur l'Infinix X6725.


### Derniers correctifs du cycle de vie et de la conversation
- Les réponses de conversation courtes qui retournent directement depuis l'orchestrateur (salutations, réponses déterministes ou refus contrôlés) sont maintenant persistées elles aussi lorsque l'historique est activé; auparavant, ce chemin court-circuitait la sauvegarde.
- La fermeture du journal de synchronisation tente maintenant de fermer boîte de réception, replay guard, store et keyring même si une étape échoue; la fermeture du runtime annule ensuite les compétences en attente dans tous les cas.
- La console HTTP utilise des délais de lecture de 30 secondes et attend la fin des gestionnaires HTTP déjà engagés avant de terminer son socket; les requêtes en cours ne sont donc pas abandonnées volontairement pendant la fermeture.
- Le panneau JARVIS reflète désormais l'état dégradé réel dans son titre et ses indicateurs mémoire/moteur, au lieu d'afficher systématiquement « assistant opérationnel ».
- Tests de régression supplémentaires ajoutés pour la persistance des réponses courtes et le drainage des requêtes HTTP en cours. Ils restent ADDED / NOT RUN.


### Clarification du catalogue Termux
- Le catalogue Termux contient 11 compétences intégrées. La compétence reminder.list est une extension locale Termux; le contrat Kotlin partagé de cette branche en définit actuellement 10. Le test Python a été corrigé pour vérifier explicitement l'extension Termux au lieu de prétendre que les deux catalogues sont numériquement identiques.
- La parité demandée dans cet audit est assurée entre les surfaces Termux CLI, API Web et JARVIS pour ce catalogue Termux; l'équivalence stricte avec le catalogue Android/Kotlin reste un travail multiplateforme distinct.


- Ajustement de portabilité: les fichiers mis en quarantaine sont désormais conservés dans data/security/quarantine/ (zone SECURITY du contrat portable), et non dans un répertoire staging exclu des sauvegardes data/. Les contenus restent inchangés et peuvent être exportés avec le dossier data/.


### Vérification CI après cette passe
- HEAD courant: c9241b2ebbd20c1b2e3b282248a65caeb141931f. Aucun workflow n'est associé à ce HEAD dans la dernière lecture GitHub.
- Sur le commit précédent contrôlé, le workflow Termux (run 46379405238) et le workflow Kotlin/JVM (run 46379404711) ont échoué avant toute étape: listes de steps vides. Le téléchargement des logs a répondu BlobNotFound.
- Ces échecs ne constituent ni un PASS ni un échec des tests source: les commandes de compilation et de tests ne sont pas confirmées comme exécutées. Aucun résultat CI valide n'est disponible pour les derniers correctifs.


### Dernière observation CI — HEAD 570db88b6363d60adee42d148b9e5d41664a0ad5
- Les trois workflows ont bien été déclenchés: Termux Python run 46379727469, Kotlin/JVM run 46379727686 et Android compile/unit tests run 46379727732.
- Les trois jobs ont conclu failure avec steps vides (aucune étape de checkout, compilation ou test publiée). Les trois archives de logs sont introuvables (BlobNotFound).
- Il n'existe donc toujours aucune preuve d'exécution des tests sur ce HEAD. Il faut traiter ce résultat comme un blocage du runner/CI, pas comme un résultat de test source. Aucun PASS n'est attribué.


## Contrôle externe du cycle de vie — extension 30/11/2026

Le lanceur Termux expose maintenant un contrôleur local basé sur le verrou flock privé déjà utilisé par le runtime:
- `python start_orion_termux.py --control status --data "$ORION_DATA_ROOT"`: indique running/stopped et le PID propriétaire du verrou.
- `python start_orion_termux.py --control stop --data "$ORION_DATA_ROOT"`: authentifie le PID par sa ligne de commande `/proc`, envoie SIGTERM uniquement au lanceur ORION vérifié, puis attend la libération du verrou (60 s max).
- `python start_orion_termux.py --control restart --data "$ORION_DATA_ROOT"`: arrête proprement la session puis remplace le processus de contrôle par une nouvelle session ORION au premier plan, en restaurant les arguments de lancement et les variables ORION_LLAMA_SERVER, ORION_GGUF_MODEL, ORION_GGUF_SHA256, ORION_QWEN_PORT, ORION_DATA_ROOT et ORION_ENABLE_PERSONAL_MEMORY.
- Le gestionnaire SIGTERM du lanceur déclenche la sortie contrôlée du flux CLI ou Web; le finally existant ferme la console, le runtime, le superviseur Qwen et le verrou.
- Aucun service caché n'est installé: restart reprend au premier plan dans le terminal appelant. Les contrôles utilisent le même dossier data/ et le même verrou que la session active.
- Tests ajoutés pour état actif/inactif, métadonnées de redémarrage et métadonnées corrompues. ADDED / NOT RUN.
- Limite importante: l'authentification du processus s'appuie sur /proc/<pid>/cmdline; si Android/Termux ne permet pas de lire cette entrée, le contrôleur échoue fermé et refuse d'envoyer le signal.


## Préparation de la validation Infinix X6725 — 30/11/2026

Un script d'acceptation non destructif est ajouté: `termux-runtime/orion_infinix_acceptance.py`.
Il collecte le modèle Android, la RAM disponible, le stockage, les températures accessibles, la batterie Termux:API, l'intégrité mémoire, l'état du verrou runtime et exécute par défaut `run_termux_checks.sh`. Il écrit un rapport JSON privé dans `data/reports/`.

Options de tests nécessitant un ORION/Qwen déjà démarré:
- `python orion_infinix_acceptance.py --model --web --data "$ORION_DATA_ROOT"`: génération Qwen avec marqueur attendu + API et page JARVIS.
- `python orion_infinix_acceptance.py --voice --notifications --model --web --data "$ORION_DATA_ROOT"`: ajoute une écoute microphone ponctuelle (autorisation Android requise), TTS et notification de test.
- `--skip-tests` n'est réservé qu'à une collecte diagnostic; ne constitue jamais un PASS de validation.

Le script ne migre/supprime aucune mémoire et n'installe aucun paquet. Les tests vocaux et notifications sont opt-in. Les résultats de l'acceptation Infinix sont **NOT RUN** tant que le script n'a pas été exécuté sur le téléphone.


### État d'exécution après ajout du contrôleur externe et du script Infinix (30/11/2026)
- Nouveau contrôleur `orion_termux_control.py`: status/stop/restart externe, verrou flock privé, PID authentifié via `/proc/<pid>/cmdline`, refus fermé si le processus n'est pas vérifiable, arrêt SIGTERM contrôlé, redémarrage au premier plan avec arguments/environnement mémorisés et racine data/ imposée. Aucun daemon caché.
- Tests lifecycle ajoutés: état actif/inactif, verrou corrompu, permissions du verrou, arrêt simulé avec libération du verrou et refus d'un PID non authentifié. ADDED / NOT RUN.
- Test mémoire ajouté: un vrai sous-processus de test est terminé par `os._exit(77)` exactement au point où le remplacement atomique aurait lieu; le test vérifie que l'ancien enregistrement validé reste lisible après réouverture. ADDED / NOT RUN.
- Script `orion_infinix_acceptance.py` ajouté: suite Python, inventaire RAM/stockage/température/batterie, intégrité mémoire, état du verrou, Qwen health/génération optionnelle, JARVIS Web optionnel, écoute/TTS et notification explicitement opt-in. Rapport JSON privé sous `data/reports/`. ADDED / NOT RUN sur appareil.
- Les workflows ont été rafraîchis pour déclencher une nouvelle validation sur les changements de scripts. À la dernière interrogation du HEAD, aucun run ni statut CI n'était encore retourné par l'API du connecteur. Les derniers runs effectivement inspectés (HEAD antérieur) échouaient avec `steps=null`, et les logs répondaient `BlobNotFound`; aucun checkout, compile ou test n'est confirmé.
- Limite d'exécution de cette session: le dépôt est accessible via le connecteur GitHub, mais aucun shell/runner de build local, aucun Android SDK/NDK local, aucun environnement Termux et aucun canal ADB vers l'Infinix ne sont disponibles. Par conséquent, il est impossible de revendiquer une suite Python PASS, une compilation Kotlin/Android PASS, un test Qwen réel ou un test microphone/notification sur le téléphone depuis cette session.
- Statut de lancement: **BLOCKED / NOT READY** jusqu'à résultats réels du runner Python, Gradle JVM, Gradle Android/NDK et du script d'acceptation sur Infinix.


### Résultat final CI sur HEAD 11e5588a7ed1de24b478fd10abc9f984a1f9983e
- Termux Python: run 46381225392 — FAILURE; job 141720537375 — steps=null.
- Kotlin/JVM CORE: run 46381225302 — FAILURE; job 141720537827 — steps=null.
- Android/NDK: run 46381225361 — FAILURE; job 141720537761 — steps=null.
- J'ai relancé une fois chacun des trois jobs via l'API GitHub. Les trois nouvelles tentatives ont également terminé en FAILURE avant toute étape (steps=null). Les logs ne contiennent pas de trace récupérable de commande; les tentatives précédentes ont répondu BlobNotFound.
- Conclusion: aucune des suites, aucune compilation Kotlin/Android et aucun build NDK n'a réellement été confirmé comme exécuté. Ce blocage est côté exécution GitHub Actions/runner, pas un résultat de test source. Les workflows sont présents et correctement configurés, mais la validation reste BLOCKED.
