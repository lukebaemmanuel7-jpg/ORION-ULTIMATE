# ORION — validation gate des points 1, 2 et 3

Date de revue : 29 novembre 2026  
Branche : `architecture/adaptive-multiplatform-core-v2`  
PR : #12 — ouverte, brouillon, non fusionnée.

Ce document est le relevé faisant autorité pour la revue de fin des trois premiers points. Une présence de code ou de tests source ne vaut pas réussite d'exécution.

## Résumé exécutif

| Point | Revue statique des sources | Tests source présents | Compilation / tests exécutés | Validation appareil | Verdict |
|---|---|---:|---|---|---|
| 1. Publisher transactionnel de restauration | Effectuée sur les composants ciblés et leurs contrats | 8 | NOT RUN | NOT TESTED | NON VALIDÉ |
| 2. Nettoyage sécurisé objets/snapshots | Effectuée sur service, inspection, planification, épingles et confiance | 10 GC + 6 signature | NOT RUN | NOT TESTED | NON VALIDÉ |
| 3. Planificateur automatique de sauvegardes | Effectuée sur planner, worker, ordonnanceur et écran | 20 CORE; instrumentation WorkManager absente | NOT RUN | NOT TESTED | NON VALIDÉ |

## Point 1 — Publisher transactionnel de restauration

### Contrôles statiques observés
- Le publisher exige que chaque payload appartienne au batch de staging de restauration.
- Les opérations sont figées avant validation.
- Les chemins canoniques et empreintes sont contrôlés.
- Les préconditions CAS sont spécifiques à CREATE, REPLACE et KEEP_IDENTICAL.
- Les payloads externes, liens symboliques et contenus staged altérés sont refusés.
- La séparation de `.orion-restore-staging/` du staging des imports évite que le nettoyage de démarrage du stockage d'import supprime un batch de restauration actif.
- La publication s'appuie sur le stockage transactionnel et son journal de reprise.

### Couverture recensée
Huit tests source ciblent CREATE, REPLACE, état live périmé, précondition CAS forgée, payload extérieur, altération staged, rollback au milieu de la publication et régression de survie du batch.

### Validation
- Revue statique : PASS (lecture des sources et tests, pas une preuve d'exécution).
- Compilation Kotlin/JVM : NOT RUN.
- JUnit : NOT RUN.
- Injection de panne répétée : NOT RUN.
- Android SAF / stockage Android : NOT IMPLEMENTED / NOT TESTED.
- Infinix X6725 : NOT TESTED.

**Verdict : NON VALIDÉ.** Ne pas fusionner ni utiliser comme mécanisme de restauration certifié.

## Point 2 — Nettoyage sécurisé des objets et snapshots

### Contrôles statiques observés
- L'inspection inventorie les manifestes, l'historique, les références et les objets; elle détecte les entrées non canoniques, liens symboliques, objets absents/corrompus et incohérences.
- Le planificateur pur ne supprime rien et exclut les objets référencés, épinglés, trop récents ou de date inconnue.
- Le service exige un aperçu puis un jeton de confirmation lié à l'état inspecté et aux paramètres de politique; il refait une inspection sous le verrou avant exécution.
- Le GC cible les seuls objets orphelins vérifiés, utilise quarantaine, journal durable, marqueur COMMITTED et reprise idempotente.
- Les manifestes de snapshots ne sont pas supprimés : l'historique parent linéaire ne peut pas être tronqué sans compaction authentifiée.
- La suppression destructive reste bloquée si la clé publique n'est pas épinglée indépendamment ou si l'ancre monotone d'historique n'est pas fournie par une source protégée indépendante.
- Le point 5 (Keystore et ancre monotone protégée) reste donc une dépendance réelle avant activation du GC destructif dans l'application.

### Couverture recensée
Dix tests source dans `PortableDataSnapshotGcServiceTest` et six dans `PortableDataSnapshotManifestSignatureStoreTest`.

### Validation
- Revue statique : PASS (lecture ciblée des sources et tests).
- Compilation Kotlin/JVM : NOT RUN.
- JUnit : NOT RUN.
- Tests de récupération après interruption : NOT RUN.
- Tests Android SAF : NOT IMPLEMENTED / NOT TESTED.
- Infinix X6725 : NOT TESTED.
- Exécution destructive en production : BLOCKED par l'absence du fournisseur de clé protégée et de l'ancre monotone indépendante.

**Verdict : NON VALIDÉ.** Le garde-fou fail-closed doit rester en place; ne pas activer la suppression destructive.

## Point 3 — Planificateur automatique de sauvegardes

### Contrôles statiques observés
- Le planner CORE gère les cadences intervalle/quotidienne/hebdomadaire, fuseaux, périodes manquées, états invalides, contraintes et backoff plafonné.
- Le worker revalide les contraintes avant capture, vérifie l'arborescence et les quotas, vérifie l'espace libre et persiste le résultat.
- Une chaîne WorkManager unique sérialise les captures manuelles et automatiques; les sauvegardes automatiques sont désactivées par défaut.
- La récupération tente de réconcilier un snapshot publié dont l'état de run n'aurait pas été persisté.
- Les objets identiques sont réutilisés par contenu SHA-256 dans le snapshot store.
- Le planner incrémental pur n'est toutefois pas intégré comme plan d'exécution explicite du worker; la capture effectue encore un scan complet.
- Le stockage est actuellement `filesDir/data/`, non le dossier portable/SAF partagé avec Termux. Cette migration relève du point 4.
- La signature protégée et l'ancre anti-rollback relèvent du point 5.
- L'aperçu de rétention n'efface rien; aucune suppression automatique n'est activée.

### Couverture recensée
Vingt tests source dans `PortableDataBackupSchedulePlannerTest`. Les tests d'intégration/instrumentation WorkManager (configuration, désactivation, remplacement, redémarrage, reprise, contraintes et worker manuel) ne sont pas présents dans la suite inspectée.

### Validation
- Revue statique : PASS (lecture ciblée du planner, du worker, de l'ordonnanceur et de la documentation).
- Compilation Kotlin/JVM : NOT RUN.
- JUnit CORE : NOT RUN.
- Tests WorkManager / instrumentation : NOT WRITTEN / NOT RUN.
- Build Android : NOT RUN.
- Infinix X6725, notifications, consommation batterie/RAM/température : NOT TESTED.

**Verdict : NON VALIDÉ.** La chaîne est développée, mais elle n'est pas certifiée.

## Tentative réelle de validation CI

Le workflow `.github/workflows/orion-core-jvm.yml` est volontairement limité à Java 17 et à `:orion-core:clean :orion-core:check`; il ne compile pas l'APK et ne configure pas l'Android SDK/NDK.

- Run GitHub Actions #115, ID `46258466566`, associé au HEAD `334e6baf3e3600c32e0b7557f44af80f0b4dc6b6`.
- Le job a échoué avec `steps: null`, aucun runner attribué et aucun journal accessible.
- Une relance du job a été acceptée par l'API, puis le job a de nouveau terminé en échec sans steps ni logs.
- Conclusion : **CI BLOCKED BEFORE RUNNER / COMPILATION NOT STARTED / TESTS NOT RUN**.
- La cause exacte n'est pas exposée par les données accessibles. Il serait incorrect d'affirmer que le code Kotlin échoue ou que la facturation est définitivement la cause.

Une tentative de récupération du dépôt depuis l'environnement de validation local a également échoué faute de résolution réseau vers GitHub; aucun test local alternatif n'a donc pu être exécuté.

## Conditions obligatoires avant de déclarer un point validé

1. Rétablir un runner CI disponible ou fournir un environnement de build local avec JDK 17 et Gradle.
2. Exécuter `:orion-core:clean :orion-core:check` et corriger chaque erreur de compilation/test.
3. Ajouter et exécuter les tests WorkManager/instrumentation du point 3.
4. Effectuer des tests d'interruption/fault-injection sur les points 1 et 2, sans toucher aux données réelles.
5. Implémenter les adaptateurs Android SAF et tester les parcours Android lorsque les points 4/5 les rendent disponibles.
6. Valider sur Infinix X6725, avec un jeu de données de test isolé et sauvegardes vérifiées.
7. Mettre à jour ce tableau uniquement avec les résultats réellement observés.

## Règle de clôture appliquée aux prochains points

À la fin de chaque point et de chaque projet : revue statique complète, correction des défauts démontrés, compilation, tests unitaires, intégration, scénarios d'erreur/récupération, vérification des artefacts et rapport PASS / FAIL / BLOCKED / NOT RUN / NOT TESTED. Aucun point ne sera déclaré terminé sur la seule base de fichiers ajoutés ou de tests écrits.
