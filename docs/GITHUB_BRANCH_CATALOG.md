# ORION — GitHub repository catalogue

Date d'inventaire : 2026-12-22  
Dépôt : `lukebaemmanuel7-jpg/ORION-ULTIMATE`

## Règles de classement

- Une version publiée ou identifiable conserve son propre historique Git et sa branche de référence.
- Les branches de fonctionnalités, correctifs, tests et prototypes ne sont pas renommées en versions.
- Aucun code n'est fusionné entre branches.
- Aucune branche historique n'est supprimée dans cette phase.
- Les suppressions de fichiers ne seront faites qu'après identification précise, contrôle des références et vérification qu'ils ne sont pas les seules archives d'une version.
- Le catalogue décrit les branches repérées ; il ne certifie pas à lui seul qu'une branche constitue une version publiée, stable ou installable.

## Branche canonique unifiée

- Branche de rassemblement : `orion/unified-runtime-ai-studio-20261222`.
- Dernier commit de consolidation inventorié : `affa8f66e0b9e78d57521cb8ef9acd1c75c9d853`.
- Cette branche rassemble le socle Web/CORE, Android, Kotlin partagé et Termux, ainsi que les intégrations complémentaires décrites dans `docs/INTEGRATION_BRANCH_MANIFEST.md`.
- Les variantes historiques et prototypes distinctifs sont conservés sous `archive/branch-snapshots/` lorsqu'ils ont été sélectionnés pour l'archivage ; les branches Git sources restent intactes.
- Une source archivée n'est pas un composant actif. Les collisions de code, anciens CORE, stockages et orchestrateurs ne doivent pas être fusionnés sans réconciliation.
- Les validations sont confiées à AI Studio et aux environnements matériels dédiés ; aucun workflow GitHub Actions n'est utilisé pour cette campagne.

## Référence historique à préserver

- Branche : `fix/orion-widget-kiwix-hardening-20261221`
- Commit : `d527f5702e81874479cddc8c7177b89abdc9a12f`
- Cette référence ne doit pas être modifiée par les opérations de rangement.
- La présente organisation est préparée sur une branche distincte : `maintenance/repository-catalog-20261221`.

## Branches représentant explicitement des versions ou des jalons nommés

Ces branches sont des candidates de versions historiques. Leur contenu et leur statut exact doivent être vérifiés avant de les qualifier de versions publiées.

- `integration/orion-0.7.0`
- `integration/orion-0.7.0-upload`
- `integration/orion-0.8.1-local-voice-notifications`
- `integration/orion-0.8.2-startup-diagnostics`
- `integration/orion-0.8.3-draw-crash-fix`
- `integration/orion-0.8.4-calm-planetary-halo`
- `integration/orion-0.8.7-bottom-status`
- `integration/orion-0.8.8-messaging-hud-tabs`
- `integration/orion-0.8.9-local-generation-keyboard-theme`
- `orion-0.8.2-dev-build-20261120-191025`
- `orion-0.8.2-dev-build-20261121-084-dev`
- `orion-0.8.4-stability-review`
- `orion-2.4-2.6-final`
- `orion-3.1-cosmic-core`
- `orion/consolidated-ultimate-20261127`
- `orion/integration-preserve-features-20261127`
- `orion/merge-legacy-termux-20261128`

## Consolidation, reconstruction et architecture

- `architecture/adaptive-multiplatform-core`
- `architecture/adaptive-multiplatform-core-v2`
- `brain`
- `build/orion-1.0-apk`
- `build/orion-1.0-consolidation`
- `convergence/orion-unified-20261208`
- `integration/all-capabilities-core-bridge-20261202`
- `integration/intelligence-memory-evidence-20261202`
- `integration/master-agent-orion-20261204`
- `integration/orion-all-capabilities-20261202`
- `integration/orion-completion-foundations-20261202`
- `integration/orion-consolidation-20261213`
- `integration/orion-consolidation-20261217`
- `integration/orion-core-reconstruction-20261217`
- `integration/orion-finalization-20261212`
- `integration/orion-foundation-capabilities-20261202`
- `integration/orion-jarvis-fusion`
- `integration/orion-nine-workstreams-final-20261214`
- `integration/orion-reference-interface-20261210`
- `integration/orion-selective-web-fusion-20261219`
- `reconstruction/orion-a-z-20261218`
- `repair/orion-systematic-stabilization-20261218`
- `fix/orion-final-runtime-consolidation-20261219`
- `fix/orion-systematic-stabilization-20261218`
- `main`

## Fonctionnalités et extensions

- `feat/adaptive-reasoning-budget-20261217`
- `feat/android-encrypted-reminders-20261215`
- `feat/android-offline-bilingual-voice-20261215`
- `feat/android-portable-data-snapshots-ui-20261215`
- `feat/android-statistics-core-integration-20261216`
- `feat/orion-core-central-routing-20261219`
- `feat/orion-knowledge-french-private-20261217`
- `feat/orion-live-activity-indicators-20261219`
- `feat/orion-offline-book-libraries-20261217`
- `feat/termux-agent-swarm-widget-20261216`
- `feat/trusted-bounded-research-20261217`
- `feature/agent-ecosystem-collaboration-20261213`
- `feature/android-native-gguf-20261213`
- `feature/android-native-runtime-20261213`
- `feature/gguf-model-manager-20261213`
- `feature/gguf-model-manager-integration-20261213`
- `feature/orion-agent-autonomy-runtime-20261215`
- `feature/orion-agent-history-export-20261215`
- `feature/orion-agent-orchestrator-mvp-20261215`
- `feature/orion-agent-task-memory-bridge-20261215`
- `feature/orion-blocked-mission-suspension-20261215`
- `feature/orion-complex-mission-supervision-20261215`
- `feature/orion-controlled-blocked-retry-20261215`
- `feature/orion-controlled-failed-task-retry-20261215`
- `feature/orion-controlled-github-gateway-20261215`
- `feature/orion-data-vault-foundation`
- `feature/orion-durable-task-transition-history-20261215`
- `feature/orion-encrypted-mission-archive-20261215`
- `feature/orion-github-audit-export-20261215`
- `feature/orion-mcp-governed-adapter-20261214`
- `feature/orion-memory-isolation-20261214`
- `feature/orion-observability-chat-termux-ui-20261214`
- `feature/orion-operational-readiness-20261214`
- `feature/orion-qa-verdict-lifecycle-20261215`
- `feature/orion-reference-interface-20261210`
- `feature/orion-task-history-supervision-ui-20261215`
- `feature/prototype-engines-integration-20261213`
- `feature/seshat-knowledge-intelligence-20261213`
- `feature/thoth-scientific-engine-20261213`

## Correctifs et stabilisation

- `fix/android-gguf-memory-admission-20261215`
- `fix/android-native-gguf-generation-deadline-20261215`
- `fix/android-reminder-cancel-race-20261215`
- `fix/audit-csv-formula-injection-20261214`
- `fix/encrypted-preferences-atomic-replace-20261214`
- `fix/gguf-import-atomic-validation-20261214`
- `fix/gguf-import-atomic-validation-pr17`
- `fix/kotlin-compile-blockers-20261209`
- `fix/orion-finalization-hardening-20261216`
- `fix/orion-github-gateway-hardening-20261215`
- `fix/orion-legacy-migration-test-bytebuffer-20261215`
- `fix/orion-local-generation-timeout`
- `fix/orion-offline-book-runtime-regressions-20261217`
- `fix/orion-personal-memory-recall-routing-20261217`
- `fix/orion-task-recovery-transition-audit-20261215`
- `fix/orion-task-store-legacy-migrations-20261215`
- `fix/orion-termux-core-regressions-20261219`
- `fix/orion-widget-deploy-safety-20261219`
- `fix/orion-widget-kiwix-hardening-20261221`
- `fix/termux-http-framing-hardening-20261214`
- `fix/termux-jarvis-ui-parity-20261216`
- `fix/termux-qwen-gateway-loopback-20261216`
- `fix/termux-runtime-shutdown-core-20261216`

## Tests, audits et validation

- `audit/foundation-0.5.0-integration-status-20261201`
- `fix/orion-independent-qa-all-deliverables-20261215`
- `integration/android-backup-runtime-port-20261216`
- `integration/kotlin-compile-fixes-20261209`
- `orion-bridge-bootstrap`
- `test/android-termux-loopback-contract-20261216`
- `test/bridge-auth-filesystem-hardening-20261214`
- `validation/orion-core-cleanup-20261219`
- `work/orion-operational-readiness-20261214`

## Prototypes, propositions et reconstructions expérimentales

- `proposal/jarvis-inspired-option`
- `prototype/orion-ultimate-complete`
- `rebuild/orion-ai-assistant-v1`
- `rebuild/orion-local-generation-timeout`

## Contrôle de couverture

Inventaire GitHub effectué sur deux pages de branches : 100 + 19 = 119 branches visibles. Certaines branches peuvent pointer vers le même commit ou être des étapes de travail, et non des versions distinctes. La prochaine étape consiste à comparer les arbres, les commits et les artefacts de chaque candidat de version, puis à identifier les fichiers isolés réellement supprimables.

## Éléments à ne pas supprimer sans inspection

À la racine de la référence validée se trouvent notamment :
- `ORION_ULTIMATE_0.6.2_GITHUB_FIX.zip`
- `ORION_ULTIMATE_0.7.0_INTEGRATION.zip`

Ce sont des archives de versions potentielles. Leur contenu doit être contrôlé avant toute décision. Les workflows, tests, scripts de build et fichiers de configuration ne sont pas des déchets par défaut.


## Résultat de contrôle des références Git

Après création de la branche de catalogue :
- 120 branches au total sont visibles.
- Les 119 branches d'origine sont répertoriées ci-dessus.
- La branche de rangement `maintenance/repository-catalog-20261221` est la 120e branche.
- 117 commits distincts sont pointés par les 120 branches.
- Trois groupes de branches partagent exactement le même commit :
  - `brain` et `convergence/orion-unified-20261208`
  - `fix/orion-local-generation-timeout` et `integration/orion-knowledge-response-1.13`
  - `integration/orion-core-reconstruction-20261217` et `repair/orion-systematic-stabilization-20261218`

Ces doublons de références ne justifient pas de suppression automatique : les noms peuvent représenter des jalons historiques différents. La décision de conserver ou retirer un alias de branche doit être prise après vérification de son rôle et de ses liens éventuels.

## Première inspection des fichiers de la référence validée

L'arbre Git de la référence validée contient 596 fichiers suivis. Le filtrage des noms suspects a fait ressortir des éléments de sauvegarde fonctionnelle Android (classes de sauvegarde et tests), qui sont du code produit et non des fichiers temporaires. Ils sont donc conservés.

Les deux ZIP présents à la racine correspondent à des archives de versions nommées 0.6.2 et 0.7.0. Ils sont classés comme archives historiques à examiner, pas comme fichiers inutiles. Aucun fichier n'a été supprimé lors de cette première inspection.


## Comparaison ciblée des jalons 0.7.x et 0.8.x

### 0.7.0
- `integration/orion-0.7.0` : 18 fichiers suivis dans l'arbre Git.
- `integration/orion-0.7.0-upload` : 21 fichiers suivis.
- Les deux branches contiennent des chemins C++/Kotlin imbriqués de manière inhabituelle sous `android-app/src/main/android-app/app/src/main/...`.
- La branche upload contient aussi `ORION_VISION_0.7.1.md` et deux fichiers `orion-overrides/`.
- Diagnostic : jalons historiques à préserver, mais structure potentiellement incomplète ou mal empaquetée. Les chemins inhabituels sont signalés pour audit, pas supprimés.

### 0.8.2 / 0.8.4
Trois branches ont été comparées fichier par fichier :
- `orion-0.8.2-dev-build-20261120-191025` : 420 fichiers.
- `orion-0.8.2-dev-build-20261121-084-dev` : 421 fichiers.
- `orion-0.8.4-stability-review` : 421 fichiers.

Résultats :
- Les deux branches 0.8.2 et 0.8.4 partagent 420 chemins ; 415 blobs sont identiques dans la comparaison entre la première 0.8.2 et chacune des deux autres.
- Entre la seconde 0.8.2 et la 0.8.4, 418 blobs sur 421 sont identiques ; les différences portent notamment sur `MainActivity.kt` et les artefacts de `recovered-apk/`.
- La branche 0.8.4 contient un APK de débogage récupéré et son fichier de sommes de contrôle.
- Diagnostic : ces branches sont des états distincts mais très proches ; elles restent toutes séparées. Les APK et sommes de contrôle sont des artefacts de preuve/récupération, pas des fichiers à supprimer automatiquement.

## Fichiers suspects : verdict provisoire

Aucun fichier n'a encore été qualifié de déchet supprimable avec un niveau de preuve suffisant.
- Les noms contenant `Backup` repérés dans la version validée désignent des classes de sauvegarde et leurs tests : code fonctionnel.
- Les ZIP 0.6.2 et 0.7.0 sont des archives historiques potentielles.
- Les chemins imbriqués du jalon 0.7.0 sont suspects sur le plan de l'organisation, mais ils appartiennent à une version historique et doivent être comparés aux archives avant toute suppression.


## Jalons 2.4–2.6 et 3.1

- `orion-2.4-2.6-final` : 25 fichiers suivis.
- `orion-3.1-cosmic-core` : 33 fichiers suivis.
- Les deux arbres partagent la base Android et les chemins C++/JNI profondément imbriqués.
- La branche 3.1 ajoute des composants d'interface cosmique, de tableau de bord et des ressources graphiques.
- Ce sont des instantanés historiques distincts, mais beaucoup plus réduits que les branches 0.8.2/0.8.4 et la référence Termux actuelle. Les conserver comme jalons séparés, sans les qualifier de distributions complètes validées.

## Version 0.6.2

Aucune branche portant explicitement le nom 0.6.2 n'a été repérée dans les 119 branches d'origine. L'archive `ORION_ULTIMATE_0.6.2_GITHUB_FIX.zip` est toutefois présente à la racine de plusieurs états du dépôt. La considérer comme archive historique potentielle jusqu'à extraction et contrôle de son contenu ; ne pas la supprimer.


## Branches complémentaires recensées le 2026-12-22

Les branches suivantes étaient absentes de la première liste et ont été ajoutées après comparaison avec l'API GitHub :

### Architecture et complétion
- `feat/orion-32-main-domains-v1-20261222`
- `feat/orion-95-completion-20261222`
- `feat/orion-architecture-contracts-20261222`
- `feat/orion-master-architecture-implementation-20261222`

### Correctifs et intégrations
- `fix/orion-pr83-audit-20261222`
- `integration/orion-github-gateway-recovery-20261215`
- `integration/orion-knowledge-response-1.13`
- `integration/orion-v0.4.1-runtime-connectors`
- `integration/orion-v4-extended`

### Historique et consolidation
- `archive/orion-termux-version-validee-20261221`
- `maintenance/repository-catalog-20261221`
- `orion/unified-runtime-ai-studio-20261222` — branche canonique de rassemblement
- `orion-unified-build`

Le dépôt comptait **130 branches** lors de cette vérification. Les fichiers ZIP cités dans certaines listes historiques sont des artefacts, pas des branches Git.
