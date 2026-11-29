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
2. Les manifestes de snapshots ne sont pas encore signés par une clé Android Keystore. La confiance de signature et l'ancre anti-retour arrière dépendent du point 5.
3. Le moteur de snapshot effectue un scan complet des fichiers à chaque capture. Les objets identiques sont réutilisés par SHA-256, mais le planificateur incrémental n'est pas encore connecté comme pipeline explicite.
4. La politique de rétention est enregistrée et son aperçu est affiché, mais aucun effacement automatique n'est lancé. Le GC reste soumis aux exigences du point 2 et à la confiance cryptographique du point 5.
5. Aucun export ZIP, import de sauvegarde, synchronisation multi-appareil ou copie vers un emplacement choisi n'est encore déclenché par ce worker.
6. Les garanties de reprise sont renforcées par la réconciliation des snapshots publiés, mais les scénarios d'arrêt brutal, de stockage saturé et de panne matérielle doivent encore être éprouvés sur Android.
7. WorkManager n'est pas une horloge exacte : Doze, économie d'énergie et politiques du constructeur peuvent retarder l'exécution.
8. La notification peut être masquée si l'utilisateur n'a pas autorisé les notifications ORION.

## Tests et validation

Les tests JUnit du planificateur couvrent les fréquences, la désactivation, la réussite, les timestamps de fin postérieurs au début, les contraintes, le backoff et les entrées invalides. Ils ne sont pas PASS tant qu'ils n'ont pas été exécutés.

État de validation de cette branche :
- Code CORE et Android écrit : PASS (présence des fichiers et commits GitHub vérifiés).
- Compilation Kotlin/JVM et Android : NOT RUN.
- Tests JUnit / instrumentation WorkManager : NOT RUN.
- Exécution réelle et notifications sur Infinix X6725 : NOT TESTED.
- CI GitHub : BLOCKED avant les étapes de job, sans logs exploitables; cause exacte non confirmée.

## Prochaine étape pour finaliser le point 3

- Tests WorkManager : configuration, remplacement, désactivation, redémarrage, reprise, chaîne unique et worker manuel.
- Tests de panne/crash autour de la publication du manifeste et de la persistance d'état.
- Pipeline incrémental explicite avec audit préalable et authentification de la baseline.
- Connexion au fournisseur de clés protégé et à l'ancre antirollback du point 5.
- Rétention planifiée mais strictement non destructive tant que le point 2 et le point 5 n'ont pas validé toutes les conditions de confiance.
- Tests sur appareil réel et mesure de l'impact batterie/RAM/température.
