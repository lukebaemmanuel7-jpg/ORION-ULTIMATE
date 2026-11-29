# ORION — planificateur automatique de sauvegardes (point 3)

## État réel de l'implémentation

Le point 3 dispose maintenant d'un planificateur CORE, d'un premier worker Android WorkManager et d'un centre de contrôle Compose intégré à la navigation ORION. Cette livraison reste une première version fonctionnelle du pipeline local; elle n'est pas encore certifiée par compilation, tests Android ou essai sur appareil.

La sauvegarde automatique est **désactivée par défaut**. L'utilisateur doit enregistrer explicitement un planning activé. Le bouton de sauvegarde immédiate ne l'active pas et ne crée pas de récurrence à lui seul.

## Planificateur CORE

- Fréquences : intervalle de 15 minutes à un an, quotidienne ou hebdomadaire.
- Heure locale et fuseau IANA explicites; les règles java.time gèrent les transitions d'heure.
- Validation des timestamps, limites, heure, fuseau, jour ISO, seuils et compteurs.
- Contraintes : Wi-Fi, charge, batterie minimale, pression mémoire et gravité thermique.
- Les capacités inconnues bloquent lorsqu'elles sont nécessaires à une décision sûre.
- Backoff exponentiel après échec, plafonné à 24 heures.
- La politique est pure : elle ne lit ni ne modifie data/.

Un défaut découvert durant l'intégration a été corrigé : l'heure de réussite est naturellement postérieure à l'heure de début d'une tentative. Le CORE accepte désormais cet ordre normal, tout en refusant les timestamps futurs.

## Adaptateur Android

- WorkManager avec travail unique différé, sans service permanent.
- Chaîne unique pour les tâches automatiques et manuelles afin d'éviter deux captures concurrentes pilotées par ce scheduler.
- Réseau WorkManager UNMETERED lorsque Wi-Fi uniquement est demandé; le CORE vérifie encore le transport réel.
- Contraintes système de charge et de batterie faible, puis vérification exacte dans le CORE.
- Les états inconnus de batterie, RAM ou température provoquent un refus prudent lorsque le seuil correspondant s'applique.
- Configuration et état de run persistés dans SharedPreferences avec commit synchrone.
- Un état persistant mal formé est marqué invalide et bloque la récurrence au lieu d'être silencieusement remplacé par un état vide.
- Le worker vérifie que data/ existe et n'est pas un lien symbolique.
- Scan préalable borné des fichiers et du volume, refus des entrées non régulières/liens symboliques, réserve de stockage libre de 128 Mio.
- Capture via PortableDataSnapshotStore : objets adressés par SHA-256, déduplication des contenus identiques, manifeste publié atomiquement après les objets.
- Après interruption entre la publication d'un snapshot et l'écriture de l'état, le worker recherche un snapshot récent, vérifie ses objets et peut réconcilier l'état avant de recommencer.
- Notifications locales de résultat via le canal Android « Sauvegardes ORION ». Elles restent soumises aux autorisations de notification de l'appareil.
- Les captures s'exécutent sur l'exécuteur de fond WorkManager; aucun modèle GGUF n'est chargé.

## Centre de contrôle ORION

Nouvelle page « SAUVEGARDES » :
- activation/désactivation du planning;
- choix intervalle, quotidien ou hebdomadaire;
- heure locale, fuseau et jour ISO;
- contraintes Wi-Fi, charge, batterie, mémoire et température;
- déclenchement manuel immédiat;
- état de la dernière tentative, réussite, erreurs et identifiant du snapshot;
- historique récent des manifestes;
- vérification explicite de l'intégrité des cinq derniers snapshots;
- aperçu de rétention calculé avec les pins persistants, sans suppression.

L'historique affiché automatiquement ne re-hashe pas les objets toutes les dix secondes : il affiche les métadonnées des manifestes. Le contrôle cryptographique complet des cinq derniers snapshots est déclenché seulement par l'action explicite de l'utilisateur.

## Limites importantes restantes

1. Le snapshot store Android utilisé ici travaille actuellement à partir de `context.filesDir/data/`, donc dans le stockage privé de l'application. Le dossier `data/` doit déjà exister; le worker ne fabrique pas un dossier vide pour simuler une sauvegarde. Le choix d'un emplacement portable/externe et SAF appartient au pipeline du point 4.
2. Le worker Android signe maintenant les manifestes et avance l'ancre anti-retour arrière après vérification de la chaîne complète. Cette intégration reste non certifiée par test Android réel.
3. Le moteur effectue un scan complet pour détecter les changements et suppressions; le planificateur incrémental classe les copies, réutilisations et suppressions logiques, tandis que le store réutilise les objets identiques par SHA-256.
4. La politique de rétention est enregistrée et prévisualisée. Le GC d'objets orphelins est accessible par une action manuelle avec aperçu, confirmation distincte et vérification cryptographique; aucun effacement automatique n'est lancé.
5. Aucun export ZIP, import de sauvegarde, synchronisation multi-appareil ou copie vers un emplacement choisi n'est encore déclenché par ce worker.
6. Les garanties de reprise sont renforcées par la réconciliation des snapshots publiés, mais les scénarios d'arrêt brutal, de stockage saturé et de panne matérielle doivent encore être éprouvés sur Android.
7. WorkManager n'est pas une horloge exacte : Doze, économie d'énergie et politiques du constructeur peuvent retarder l'exécution.
8. La notification peut être masquée si l'utilisateur n'a pas autorisé les notifications ORION.

## Tests et validation

20 tests JUnit du planificateur couvrent les fréquences, la désactivation, les timestamps de réussite postérieurs au début, les reconfigurations, le rattrapage après plusieurs périodes manquées, le jour ISO, les fuseaux, le passage à l'heure d'été, les contraintes inconnues, le backoff plafonné à 24 h, la rétention et les états invalides. Ils ne sont pas PASS tant qu'ils n'ont pas été exécutés.
- Une modification matérielle du planning redémarre sa fenêtre de cadence à l'instant de sauvegarde. Une réussite issue d'un ancien planning ne peut plus déclencher immédiatement le nouveau.
- Si le planning est inchangé, son ancre d'origine est conservée. Le CORE applique max(createdAt, lastSuccess) pour les cadences intervalle/quotidienne/hebdomadaire.
- Les heures locales inexistantes lors d'un saut DST suivent la résolution java.time vers le premier instant local valide; les heures ambiguës suivent l'offset antérieur choisi par ZonedDateTime. Le test ajouté couvre le saut de printemps.

État de validation de cette branche :
- Code CORE et Android écrit : PASS (présence des fichiers et commits GitHub vérifiés).
- Compilation Kotlin/JVM et Android : NOT RUN.
- Tests JUnit / instrumentation WorkManager : NOT RUN.
- Exécution réelle et notifications sur Infinix X6725 : NOT TESTED.
- CI GitHub : BLOCKED avant les étapes de job, sans logs exploitables; cause exacte non confirmée.

## État de finalisation et dépendances restantes

Le scheduler local et le worker de capture forment une première chaîne opérationnelle, mais le point 3 ne peut pas être déclaré certifié/finalisé tant que les validations Android et les dépendances de confiance/portabilité ne sont pas terminées.

- Tests WorkManager/instrumentation : configuration/désactivation et rejet d'une configuration invalide ajoutés; redémarrage, reprise, chaîne unique et exécution worker restent à couvrir. Tous **ADDED / NOT RUN**.
- Tests de panne/crash automatisés autour de la publication du manifeste et de la persistance d'état — **PARTIAL** : la réconciliation existe dans le worker, mais les scénarios Android réels ne sont pas validés.
- Le moteur de snapshot réutilise les objets immuables identiques par SHA-256, mais effectue encore un scan/hachage complet; le PortableDataIncrementalBackupPlanner pur n'est pas raccordé au worker comme plan d'exécution explicite.
- Le stockage cible reste filesDir/data/, non partagé directement avec Termux. Le pipeline SAF/portable du point 4 doit fournir le vrai emplacement commun.
- La signature des snapshots, la clé privée protégée et l'ancre monotone antirollback dépendent du point 5. Aucune suppression automatique n'est activée; la rétention reste un aperçu non destructif jusqu'à validation du point 2 + point 5.
- Tests sur appareil réel et mesure de l'impact batterie/RAM/température — **NOT TESTED**.
- WorkManager reste volontairement inexact : Android/Doze et les politiques constructeur peuvent retarder une tâche. Aucun mécanisme ne peut promettre une heure exacte sur un téléphone en veille.

**Décision honnête :** la logique CORE du planning a été renforcée et dispose de 20 tests source; la chaîne Android est implémentée mais non certifiée. Le point 3 reste dépendant des points 4/5 et de l'exécution des tests avant d'être marqué « terminé ».


## Correctif incrémental — 29/11/2026

Le pipeline de `PortableDataSnapshotStore.createSnapshot()` est maintenant raccordé à `PortableDataIncrementalBackupPlanner` :
- vérification SHA-256 de tous les objets du dernier snapshot avant de l'accepter comme base;
- plan path-level exécuté avant la publication du nouveau manifeste;
- nouveau snapshot refusé si la base ou le plan est invalide;
- plan inclus dans `PortableDataSnapshotResult.incrementalPlan`;
- réutilisation des objets adressés par contenu sans réécriture dans un fichier temporaire lorsque le hash existe déjà;
- tests ajoutés pour la réutilisation, les suppressions logiques et le refus d'une base corrompue.

Le manifeste de chaque version reste complet; la déduplication concerne les objets immuables. Aucun objet n'est supprimé par ce pipeline. Les tests Gradle restent NOT RUN tant que le runner GitHub Actions ne démarre pas.


## Correctifs de clôture inter-points — 29/11/2026

- Le worker WorkManager ne déclare plus un snapshot réussi avant d'avoir signé ou vérifié chaque manifeste de la chaîne, puis enregistré la chaîne complète dans l'ancre anti-retour arrière protégée par Keystore. Si la signature ou l'ancre échoue, le snapshot reste présent mais l'état du travail est signalé en échec; aucun succès n'est annoncé.
- Le plan incrémental est bien calculé par le store de snapshots lors de chaque capture; le scan des sources reste complet pour détecter les suppressions et changements.
- L'interface Sauvegardes permet maintenant de prévisualiser le GC et de lancer une collecte uniquement après un second clic et un dialogue de confirmation. Le service exige les signatures et l'ancre; seuls les objets orphelins sont collectés. Les manifestes de snapshots ne sont jamais supprimés.
- Deux tests instrumentés WorkManager ajoutés (configuration/désactivation et rejet d'une configuration invalide) : ADDED / NOT RUN.
- La chaîne WorkManager, les signatures Android Keystore, les notifications, les délais Doze et les effets thermiques restent NOT TESTED sur appareil.
