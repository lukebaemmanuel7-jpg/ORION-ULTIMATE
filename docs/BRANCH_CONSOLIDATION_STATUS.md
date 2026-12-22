# ORION — état de consolidation des branches

Date : 2026-12-22 (mise à jour des raccordements Android/Termux)  
Branche canonique : `orion/unified-runtime-ai-studio-20261222`  
Commit de consolidation de référence : `affa8f66e0b9e78d57521cb8ef9acd1c75c9d853` (socle ; les corrections et raccordements ultérieurs sont conservés sur cette même branche).

## Résultat de l'inventaire

Le dépôt comptait **130 branches Git** lors du dernier inventaire. Elles couvrent des versions, architectures, fonctionnalités, correctifs, tests et prototypes. Le catalogue exhaustif est dans `docs/GITHUB_BRANCH_CATALOG.md`.

### Contenu actif rassemblé
- Socle architecture/contrats : branches `feat/orion-32-main-domains-v1-20261222`, `feat/orion-architecture-contracts-20261222`, `feat/orion-master-architecture-implementation-20261222` — leurs chemins de fichiers sont présents dans la branche canonique.
- CORE central et routage : `feat/orion-core-central-routing-20261219` — les fichiers de cette branche sont présents, avec les deux fichiers de l'extension agents désormais ajoutés.
- Runtime Android/Termux/Kotlin et Kiwix : `fix/orion-widget-kiwix-hardening-20261221` — les 587 fichiers distinctifs importés lors de la consolidation initiale sont conservés.
- Statistiques et tâches Android : moteur, capacités CORE, stockage chiffré et tests présents ; écrans Statistiques et Tâches raccordés. Les tâches acceptent une échéance relative et un rappel Android lié par une capacité CORE ; la clôture annule le rappel.
- Coordination lourde Android : coordinateur process-wide partagé par toutes ses instances ; modèle, extraction documentaire, sauvegarde/restauration manuelle, snapshots WorkManager et préparation/livraison sync y passent. Une tâche active et une en attente maximum ; pas de verrou distribué multi-processus.
- Extension d'agents Termux : code et test de concurrence présents ; admission locale au processus Python à une mission active et une en attente, avec timeout. Extension toujours inactive et non raccordée au CORE Termux ; aucun verrou inter-processus.
- Connaissances françaises : sept documents statiques inclus ; indexation automatique non garantie.
- Client Web secondaire : sous-projet présent, mais sans CORE ni endpoint ; prototype de présentation seulement.

### Sources historiques préservées séparément
Les fichiers distinctifs de dix branches de prototypes/capacités ont été copiés sous `archive/branch-snapshots/` (1 290 fichiers). Le dossier README identifie les branches sources et les exclusions. Les archives binaires, APK, ZIP, JAR, workflows Actions, dépendances vendoriées et fichiers d'environnement n'ont pas été copiés.

## Règles de consolidation

1. La branche canonique est le point de travail unique à partir de maintenant.
2. Les branches historiques ne sont ni supprimées ni fusionnées aveuglément.
3. Les sources sous `archive/` sont des références inactives et ne doivent pas entrer dans les builds.
4. Aucun second CORE, deuxième source de vérité mémoire ou orchestrateur concurrent ne doit être réactivé.
5. Les modules présents ne sont pas déclarés opérationnels sans raccordement réel.
6. Aucun test, lint, build, APK ou essai matériel n'a été exécuté par l'assistant ; AI Studio est l'environnement de validation prévu.

## Restes d'intégration

- Réconcilier les variantes Kotlin historiques avec les contrats actuels avant toute activation.
- Raccorder l'extension d'agents Termux au CORE/runtime après validation, en conservant son activation désactivée par défaut et en concevant un verrou inter-processus si plusieurs processus sont admis.
- Exécuter séparément le build du client Web secondaire ; il reste sans CORE.
- Connecter le client Web secondaire au contrat CORE réel ou le laisser prototype.
- Vérifier les adaptateurs lourds restants qui ne passent pas encore par le coordinateur ; sa portée actuelle est limitée au processus Android.
- Vérifier le chargement et l'indexation des ressources de connaissances.
- Exécuter les tests et builds dans AI Studio, puis les essais réels sur Android/Termux. Les rappels liés aux tâches, les snapshots et la synchronisation doivent être éprouvés sur appareil.

Ce document ne certifie pas que toutes les capacités sont terminées ; il identifie ce qui est rassemblé, actif, isolé ou restant à intégrer.
