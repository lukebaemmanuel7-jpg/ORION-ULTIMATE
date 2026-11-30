# Point 3 — rapport de finalisation et validation

Date : 29 novembre 2026  
Branche : `architecture/adaptive-multiplatform-core-v2`  
PR : #12 (ouverte, brouillon, non fusionnée)

## Développement réalisé dans cette itération

- Raccordement réel de `PortableDataIncrementalBackupPlanner` à `PortableDataSnapshotStore.createSnapshot()`.
- Vérification de tous les objets référencés par le dernier snapshot avant d'utiliser son manifeste comme baseline.
- Refus fermé si la baseline contient un objet absent, symbolique, de taille incorrecte ou dont le SHA-256 diverge.
- Exécution du plan incrémental sur l'index obtenu après capture, avant publication atomique du manifeste.
- Exposition du plan dans `PortableDataSnapshotResult.incrementalPlan`.
- Le manifeste reste complet et autonome; les objets physiques sont dédupliqués par SHA-256.
- Optimisation : hash source en lecture seule d'abord; si le blob existe et est vérifié, aucun fichier temporaire n'est créé. Les nouveaux blobs sont recopiés dans un temporaire et re-hachés; le hash doit correspondre au premier passage.
- Les suppressions de chemins sont consignées comme `RECORD_REMOVAL`; elles ne suppriment aucun objet.
- Tests ajoutés pour le snapshot complet, la réutilisation incrémentale, le tombstone logique et le refus d'une baseline corrompue.

## Comptage des tests source

- Planificateur de cadence : 20 tests.
- Planificateur incrémental : 5 tests.
- Snapshot store : 8 tests.
- Total ciblé point 3 : 33 tests source.

Ces nombres désignent des tests écrits, pas des tests exécutés.

## Validation réellement effectuée

| Contrôle | Résultat |
|---|---|
| Relecture statique des sources modifiées | PASS |
| Vérification des points d'intégration par lecture GitHub | PASS |
| Smoke harness Kotlin/JVM isolé de l'algorithme de capture optimisé | PASS |
| Création d'un objet dans le harnais | PASS |
| Réutilisation d'un objet sans fichier temporaire | PASS |
| Nouveau contenu après modification source | PASS |
| Objet existant corrompu | PASS — rejet |
| Compilation complète `:orion-core:check` | BLOCKED / NOT RUN |
| JUnit complet | NOT RUN |
| Tests WorkManager/instrumentation Android | NOT WRITTEN / NOT RUN |
| Build Android/APK | NOT RUN — hors demande |
| Essai sur Infinix X6725 | NOT TESTED |

### Blocage CI observé

Dernier workflow JVM : run #124, SHA `0bf75cba7458f9290edc7a795c84598d998aa7cd`.

L'API GitHub indique :
- job terminé en échec;
- `runner_id = 0`;
- `steps = []`;
- aucun runner nommé;
- aucun log téléchargeable.

La compilation n'a donc pas commencé. Le message d'annotation du check n'a pas pu être récupéré par l'intégration disponible; la cause exacte du refus pré-runner n'est pas certifiée. Ce n'est pas un échec Kotlin démontré.

## Dépendances qui restent hors du périmètre autonome du point 3

- Le dossier utilisé est encore `filesDir/data/`; son transfert vers le dossier portable commun relève du point 4.
- Keystore, clés protégées et ancre anti-retour arrière relèvent du point 5.
- Le GC/rétention reste non destructif dans le scheduler; aucune suppression automatique.
- WorkManager et le matériel Infinix exigent une validation d'exécution ultérieure.

## Verdict

**Développement du pipeline incrémental : PASS (revue statique + smoke harness isolé).**  
**Validation du module complet : BLOCKED / NOT RUN.**  
**Point 3 : amélioré et presque complet fonctionnellement, mais NON CERTIFIÉ et NON DÉCLARÉ TERMINÉ.**

La clôture définitive exige une compilation et les 33 tests exécutés, les tests d'intégration Android, puis l'essai matériel lorsque l'utilisateur sera prêt. PR #12 reste en brouillon et non fusionnée.


### Nouvelle tentative CI après l'audit

- Relance du job échoué du run #124 via l'API GitHub.
- Tentative #2 : job `141336267952`, terminé FAILURE en environ 2 secondes.
- Métadonnées confirmées : `runner_id=0`, `runner_name=""`, `steps=[]`.
- Aucun runner n'a pris le travail; compilation et JUnit n'ont pas démarré.
- La relance confirme que le blocage pré-runner persiste; elle ne démontre pas une erreur du code Kotlin.
