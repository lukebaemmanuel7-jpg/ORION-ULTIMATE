# PARTIE III — Moteurs 23 à 33 : implémentation source et audit

Date : 29 novembre 2026  
Branche : `architecture/adaptive-multiplatform-core-v2`  
Portée : points 23 à 33 inclus. Le point 34 Multi-device Engine n'est pas inclus.

## Récupération du plan

Les intitulés ont été retrouvés dans l'historique du projet :
23 Plugin Engine; 24 Update Engine; 25 Backup Engine; 26 Resource Manager; 27 Notification Engine; 28 Event Engine; 29 Workflow Engine; 30 Identity Engine; 31 API Gateway; 32 Recovery Engine; 33 Evaluation Engine.

Les points 23 à 26 n'avaient auparavant qu'une spécification détaillée : aucune implémentation ni exécution de tests n'était attestée. Ils sont donc inclus dans le présent lot, et non considérés comme déjà terminés.

## Changements réels effectués

Fichier central ajouté : `orion-core/src/main/kotlin/com/orion/assistant/core/OrionPlatformEngines23To33.kt`

- **23 — Plugin Engine** : manifestes déclaratifs bornés, identifiants/version/entrypoint validés, registre déterministe, permissions strictement allow-listées et octroi conditionné à une approbation explicite. Aucun code téléchargé n'est exécuté.
- **24 — Update Engine** : validation du format de version, compatibilité plateforme/Core, blocage des downgrades, limite de taille, décision d'acceptation et vérification SHA-256 du contenu.
- **25 — Backup Engine** : plan de rétention déterministe, conservation prioritaire des snapshots épinglés, propositions de purge séparées de l'exécution, mise en quarantaine des sauvegardes non vérifiées.
- **26 — Resource Manager** : réservations mémoire bornées, budget calculé avec réserve système, refus sous pression mémoire/thermique, expiration et libération explicites.
- **27 — Notification Engine** : file bornée, priorité, expiration, déduplication et annulation.
- **28 — Event Engine** : canal d'événements typés en mémoire, taille bornée, validation des métadonnées et copie défensive des attributs.
- **29 — Workflow Engine** : validation de capacités allow-listées, détection de dépendances inconnues/cycles et ordonnancement topologique déterministe. Il ne lance pas lui-même les actions.
- **30 — Identity Engine** : matrice RBAC par rôle, vérification d'une session déclarée authentifiée, identité désactivée refusée et absence d'élévation implicite.
- **31 — API Gateway** : registre de routes locales, méthode/chemin bornés, permission par route, limite de corps, authentification requise et limitation de débit par identité.
- **32 — Recovery Engine** : plans de reprise selon la catégorie d'incident, repli hors ligne, réduction de charge, reconstruction d'index depuis la source, et arrêt/consentement pour les opérations sensibles. Aucune suppression automatique de données.
- **33 — Evaluation Engine** : score explicite de fraîcheur, pertinence, complétude, provenance et contradictions; toute absence de provenance ou contradiction impose une revue.

## Raccordement CORE

- Ajout de `OrionPlatformEngineHub`, façade unique regroupant les moteurs et leurs points d'entrée.
- `android-app/.../OrionCore.kt` expose `platformEngines` depuis l'instance CORE unique.
- Le CORE Android fournit `createResourceManager()`, qui collecte un profil matériel frais à chaque création au lieu de réutiliser une mesure RAM/température périmée.
- Aucun serveur central ni exécution arbitraire de commandes n'est introduit.

## Examen et corrections effectués pendant le lot

- Limitation de débit API corrigée : la fenêtre est indexée par identité, pas par identifiant de corrélation (qui pouvait être renouvelé pour contourner la limite).
- État de rate limiting borné à 1 024 identités et 120 requêtes/minute maximum.
- Réservation mémoire corrigée pour plafonner la RAM disponible à la RAM totale déclarée et refuser les expirations qui débordent.
- Snapshots de sauvegarde non vérifiés séparés des snapshots retenus et des candidats à la purge; ils sont mis en quarantaine, pas présentés comme restaurables.
- La taille maximale d'une mise à jour est réellement évaluée par le moteur; la validation du manifeste n'empêche plus d'atteindre le statut SIZE_LIMIT.
- La politique d'identité exige désormais un état de session authentifiée, en plus du rôle et de l'activation.
- Tests corrigés pour refléter la priorité des snapshots épinglés et les nouveaux contrôles d'authentification.

## Limites qui restent explicitement ouvertes

Ces composants constituent une base de contrats/politiques CORE, pas encore onze fonctionnalités finales raccordées à tous les écrans et services :

- **23** : pas de format de paquet signé ni d'installateur/sandbox de plugins; le registre n'exécute aucun plugin.
- **24** : `signatureVerified` doit être fourni par un vérificateur cryptographique de confiance; aucun vérificateur Ed25519 ni installateur atomique/rollback OS n'est raccordé ici. Le SHA-256 seul ne prouve pas l'authenticité.
- **25** : le moteur planifie la rétention, mais n'effectue ni création d'archive, ni planification périodique, ni restauration.
- **26** : réservations en mémoire seulement; pas encore d'arbitrage CPU/GPU/NPU, de mesure de consommation réelle ou de préemption dynamique des tâches.
- **27** : file en mémoire; aucun adaptateur Android NotificationManager, permission POST_NOTIFICATIONS ou canal système n'est branché.
- **28** : bus en mémoire au sein d'un processus; pas de journal durable ni de transport interprocessus.
- **29** : planificateur DAG uniquement; aucun exécuteur durable, reprise, timeout ou compensation de workflow.
- **30** : matrice RBAC et contrat de session uniquement; pas de coffre d'identités, d'authentification biométrique/PIN, de cycle de session ni de persistance.
- **31** : politique de passerelle locale uniquement; pas de serveur HTTP, TLS, jetons signés, transport réseau ou intégration Termux.
- **32** : classification et planification de reprise uniquement; les actions nécessitent des adaptateurs et une vérification après exécution.
- **33** : score heuristique transparent; ce n'est ni une preuve de vérité, ni une évaluation sémantique indépendante, ni un banc de benchmark modèle.

Les composants Android, Termux, PC Windows/Linux, les flux réseau et les interfaces utilisateur doivent être raccordés et validés séparément avant d'être déclarés opérationnels.

## Validation — état honnête

| Vérification | État |
|---|---|
| Source Kotlin ajoutée | IMPLEMENTED IN SOURCE |
| Façade CORE Android ajoutée | IMPLEMENTED IN SOURCE |
| Tests unitaires ciblés ajoutés | ADDED / NOT RUN |
| Compilation Kotlin/JVM | BLOCKED — quota GitHub Actions épuisé; aucun build local indépendant exécuté |
| Tests JUnit | NOT RUN |
| Compilation Android/Gradle/NDK | BLOCKED / NOT RUN |
| Adaptateurs Android réels | NOT TESTED |
| Runtime Termux | NOT TESTED |
| Windows/Linux | NOT TESTED |
| Infinix X6725 / Android 15 | NOT TESTED |
| Installation APK / scénario utilisateur bout en bout | NOT TESTED |

Les tests ajoutés couvrent les permissions plugin, les décisions d'update, la rétention et la quarantaine des backups, les réservations de ressources, les notifications, les événements, les graphes de workflow, les rôles d'identité, les limites API, la préservation des données en reprise et l'évaluation de provenance/contradictions.

Aucun statut PASS n'est attribué aux tests ou compilations non exécutés. Le blocage Actions est un blocage de quota, pas un diagnostic d'erreur Kotlin.

## Prochaine boucle obligatoire

1. Réexamen statique des contrats et de leurs appels depuis le CORE.
2. Raccordement des adaptateurs persistants/Android/Termux manquants.
3. Tests de contrat et tests d'intégration; exécution dès que l'environnement de build est disponible.
4. Corrections des anomalies découvertes, puis réexécution.
5. Garder chaque fonction PARTIAL/BLOCKED tant que son scénario réel n'a pas été exécuté.
