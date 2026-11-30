# Point 14 — Intégration générale, audit final et validation de livraison

Date de référence : 29 novembre 2026  
Branche : `architecture/adaptive-multiplatform-core-v2`  
PR : #12 — ouverte, brouillon, non fusionnée.  
Portée : intégration du CORE partagé, de l'application Android autonome et du runtime Termux optionnel.

> **Règle de vérité :** un fichier présent, une interface raccordée ou un test écrit ne constitue pas une validation. Seules les commandes réellement exécutées avec un résultat conservé peuvent être marquées PASS. Ce document est le registre de clôture du point 14; il ne transforme pas les validations manquantes des points 1 à 13 en réussites.

## 1. Objectif et résultat attendu

Le point 14 rassemble les composants construits dans les points précédents, recherche les ruptures entre eux et définit les portes de validation avant fusion ou livraison. Il doit garantir :

- une seule identité ORION et un seul CORE partagé, sans moteur concurrent ni mémoire parallèle;
- une application Android utilisable de manière autonome, sans Termux, serveur Python ou réseau obligatoire;
- un runtime Termux optionnel qui réutilise les contrats et le même dossier portable `data/`;
- des frontières explicites entre fonctions opérationnelles, adaptateurs abstraits et fonctions encore indisponibles;
- des données protégées, portables, vérifiables et non supprimées implicitement;
- une procédure reproductible de compilation, tests, validation appareil, reprise et publication.

## 2. Architecture cible et sens des dépendances

| Couche | Responsabilité | Dépendance autorisée |
|---|---|---|
| CORE Kotlin/JVM | contrats, politiques, conversation, planification, fédération, règles de sécurité | aucune API Android; interfaces injectées |
| Android | UI, cycle de vie, Keystore, Room/SAF, WorkManager, voix, JNI/llama.cpp | CORE + API Android |
| Termux | façade Python, CLI, pont historique opt-in, adaptateurs Termux | contrats Python + services locaux |
| Données `data/` | mémoire, connaissances, documents, réglages, sauvegardes, index | format versionné, migrations explicites |
| Transport/fédération | appairage, canal sécurisé, synchronisation | confiance épinglée + consentement + transport authentifié |

Les dépendances doivent pointer vers les contrats du CORE et non d'une interface graphique vers une autre. Le CORE ne doit pas importer Android, Termux, JNI ou un service réseau concret. Les adaptateurs doivent être injectés et testables avec des doubles.

**Règles non négociables :**
1. L'APK ne démarre pas un serveur Termux et ne dépend pas de Python.
2. Le runtime Termux ne devient pas une seconde identité ORION : il consomme les mêmes contrats et la même racine de données.
3. Une absence d'adaptateur signifie « indisponible », jamais une simulation de succès ni un repli silencieux vers une action différente.
4. Une donnée inconnue reste inconnue; aucune capacité matérielle, provenance de modèle ou identité de pair n'est inventée.
5. Toute action externe ou destructive exige permission explicite, confirmation proportionnée et journalisation sans valeurs privées.
6. Les migrations sont explicites, réversibles lorsque possible et n'effacent jamais les bases historiques par défaut.

## 3. Audit d'intégration des points 1 à 13

| Domaine | État du code connu | État d'intégration/validation |
|---|---|---|
| 1. Restauration transactionnelle | publisher et contrats de staging présents | tests/build complets non exécutés; adaptateurs Android SAF non validés |
| 2. GC sécurisé | inspection, aperçu, revalidation, quarantaine et garde-fous présents | activation destructive reste conditionnée à la confiance/ancre protégée; tests non exécutés |
| 3. Planificateur de sauvegardes | planner, worker et WorkManager présents | tests d'intégration WorkManager manquants ou non exécutés; appareil non testé |
| 4. Import/export `data/` | politique de chemins, manifeste, vérification, signature, chiffrement et stockage JVM présents | lecteur ZIP/SAF et scénarios Android à valider; ne pas assimiler les contrats au parcours complet |
| 5. Keystore | gestion de clés et primitives Android présentes | compatibilité appareil, rotation, récupération et cas matériels à tester |
| 6. Mémoire universelle | domaines, stockage Android/Termux et migration non destructive présents | cohérence réelle entre les deux hôtes et migration des anciennes bases non validées |
| 7. Intelligence conversationnelle | classification, contexte, clarification et collecte d'arguments présents | heuristiques bornées; pas de preuve de raisonnement sémantique général; tests non exécutés |
| 8. Recherche Web | orchestration, provenance, dates, cache et limites SSRF présentes | transport réel et validation réseau sur appareil à tester; aucune collecte silencieuse |
| 9. Documents/traduction | pipeline, chunks, adaptateurs PDF/OCR, dictionnaire et traduction présents | PDF/OCR concrets et parcours SAF à valider sur appareil |
| 10. Voix | politique d'activation, confirmation, service Android et adaptateur Termux présents | microphone, TTS, permissions et restrictions OEM non testés sur Infinix |
| 11. Compétences/automatisations | permissions, confirmations, audit, éditeurs et routines limitées présents | adaptateurs concrets et exécution périodique Termux à compléter/valider |
| 12. Fédération | protocole, preuves bilatérales, confiance, consentement, anti-rejeu et horloges présents | pas de transport réel, accord de clé de session ni synchronisation effective |
| 13. Expérience Termux | façade, CLI, pont opt-in, script de raccourci et racine commune présents | Qwen, Termux:API, Termux:Widget, automatisations et appareil réel non validés |

Ce tableau ne signifie pas que tous les sous-composants sont terminés. Les limites détaillées de chaque point dans ses documents respectifs restent applicables et prévalent sur toute formulation plus optimiste.

## 4. Cohérence du dépôt et de la configuration

Éléments vérifiés par lecture des fichiers de la branche au moment de la revue :

- `settings.gradle.kts` inclut `:orion-core`, `:desktop-runtime-jvm` et `:android-app:app`.
- Le CORE utilise Kotlin/JVM et Java 17; l'application Android utilise SDK 35, minSdk 26, Java 17 et ABI `arm64-v8a`.
- L'application Android dépend du projet `:orion-core`; le CORE n'est pas configuré comme module Android.
- Trois workflows sont maintenant définis : validation Kotlin/JVM du CORE, tests Python Termux avec audit structurel, et compilation Kotlin Android/tests unitaires/CMake-JNI sans livraison APK. Leur présence ne signifie pas que les runners les ont exécutés; les résultats CI du commit courant restent la preuve nécessaire. Voir `docs/POINT_14_CI_AND_STATIC_AUDIT.md`.
- Sur le HEAD `9c0dc0bbe01c0c704dc73a0d56a6952575374682`, les runs `46290435965` (CORE), `46290435992` (Python) et `46290435960` (Android) sont terminés en échec avec `steps=[]`. Ils se sont arrêtés avant toute étape; aucun test ni compilation n'a donc été exécuté. Ce constat indique un blocage d'infrastructure/runner, pas un échec démontré du code.
- Le README décrit encore des validations historiques et des versions antérieures. Les documents de validation datés et ce registre doivent être consultés avant de reprendre des nombres de tests ou des affirmations de réussite.

Aucune incohérence ne doit être corrigée par suppression massive ou réécriture d'historique. Toute correction ultérieure doit être ciblée, avec comparaison de la branche et conservation des sources originales.

## 5. Portes de validation obligatoires

Une livraison ne peut franchir une porte que si toutes les preuves requises sont archivées.

### Gate A — hygiène et intégrité du dépôt
- Vérifier branche, HEAD, base, état de la PR et liste des fichiers modifiés.
- Vérifier qu'aucun secret, jeton, clé privée, fichier de données utilisateur, modèle non autorisé ou artefact volumineux n'est commité.
- Vérifier les licences, notices, attribution et provenance des dépendances et assets.
- Vérifier les chemins sensibles, liens symboliques, permissions, quotas et absence de fichiers temporaires.
- Vérifier que les originaux, bases historiques et modèles n'ont pas été supprimés ou remplacés implicitement.

**Acceptation :** inventaire daté, diff relu et aucun secret/donnée personnelle dans le patch.

### Gate B — CORE Kotlin/JVM
Depuis la racine, avec JDK 17 et Gradle 8.9 disponibles :

```sh
gradle --no-daemon --stacktrace :orion-core:clean :orion-core:check
```

Puis vérifier les rapports JUnit, le nombre exact de tests exécutés, les tests ignorés et les erreurs. Une compilation isolée de quelques fichiers ou un test de fumée ne remplace pas cette commande.

**Acceptation :** compilation et tous les tests CORE passent; rapports conservés.

### Gate C — Python/Termux
Depuis la racine du dépôt :

```sh
PYTHONDONTWRITEBYTECODE=1 PYTHONPATH="$PWD/termux-runtime" \
  python -m unittest discover -s termux-runtime/tests -p "test_*.py" -v
```

Contrôler également la syntaxe de tous les modules Python avec `python -m compileall -q termux-runtime` dans un environnement de validation jetable (cette commande peut écrire des fichiers bytecode). Exécuter les tests depuis une copie de travail, jamais contre le dossier personnel `~/ORION_DATA/data`.

**Acceptation :** tous les tests découverts passent; aucun test n'est omis sans justification.

### Gate D — Android/Kotlin/Compose/JNI
Avec Android SDK 35, JDK 17, NDK 27.0.12077973 et CMake 3.22.1 configurés :

```sh
gradle --no-daemon --stacktrace :android-app:app:testDebugUnitTest
gradle --no-daemon --stacktrace :android-app:app:assembleDebug
```

L'assemblage APK n'est autorisé qu'au stade de validation/livraison expressément approuvé. Il ne prouve pas le fonctionnement du service vocal, de SAF, du Keystore ou du modèle natif. Exécuter les tests instrumentés sur émulateur/appareil séparément; relever les tests non disponibles.

**Acceptation :** compilation Kotlin, ressources, manifeste, CMake/JNI et tests unitaires passent; artefact signé/identifié par SHA-256 et conservé hors des données utilisateur.

### Gate E — intégration Android sur appareil
Sur l'Infinix X6725/Android 15, avec consentement et jeu de données jetable :
- installation, lancement à froid, redémarrage et mise à niveau;
- conversation texte avec et sans réseau, erreur du moteur local, moteur absent et mémoire vide;
- import/export de petits fichiers, document PDF, sélection d'extraits, espace insuffisant et interruption;
- permissions microphone/notifications, écoute ponctuelle, arrêt manuel, TTS, refus de permission et restrictions batterie;
- Keystore, verrouillage/déverrouillage, perte de clé, révocation et restauration;
- modèle GGUF absent, invalide, trop grand, charge mémoire/thermique, déchargement et reprise;
- WorkManager, redémarrage, contraintes batterie/réseau et exécutions dupliquées;
- absence de crash, gel, écran blanc, boucle de redémarrage ou fuite de données.

**Acceptation :** journal de test horodaté, modèle/empreintes identifiés, captures/logs expurgés de secrets et résultats par scénario.

### Gate F — Termux réel
Sur une copie isolée de la racine de données :
- lancer `start_orion_termux.py` et vérifier `/status`;
- vérifier le contrat réel du serveur Qwen sur loopback (`/health`, `/v1/chat/completions`), avec serveur arrêté, délai dépassé et réponse malformée;
- vérifier conversation, recherche, sélection d'extraits, documents, traduction et mémoire;
- vérifier Termux:API pour reconnaissance ponctuelle et TTS, puis désactiver la voix;
- installer le raccourci uniquement après approbation explicite et vérifier Termux:Widget;
- tester `ORION_RUNTIME_V2=1` puis revenir au mode historique sans migration automatique;
- vérifier que les automatisations ne tournent pas sans appel explicite de l'hôte et que les grants révoqués sont respectés.

**Acceptation :** procédures et résultats reproductibles sur l'appareil réel; anciennes bases inchangées.

### Gate G — portabilité, fédération et reprise
- exporter puis importer un bundle de test signé et chiffré;
- rejeter manifeste altéré, mauvaise clé, mauvais tag, chemin invalide, doublon, quota dépassé, entrée supplémentaire et archive tronquée;
- interrompre l'import à chaque étape et vérifier la reprise/rollback;
- appairer deux appareils de test avec vérification d'empreinte indépendante;
- refuser pair non approuvé, preuve manquante, rejeu, version inconnue, consentement expiré et suppression non autorisée;
- transférer un lot de test, interrompre le transport et reprendre sans doublon ni écrasement silencieux;
- révoquer un pair et vérifier le refus des sessions suivantes.

**Acceptation :** transfert réel chiffré et authentifié, reprise vérifiée et journal sans contenu privé. Tant que le transport n'existe pas, la fédération reste **NON OPÉRATIONNELLE**.

### Gate H — performance, stabilité et sécurité
Mesurer sur l'appareil cible :
- RAM au repos et pendant chargement GGUF, CPU, stockage libre, température et batterie;
- latence conversation, temps d'import/export, recherche, indexation et démarrage;
- durée de tâches périodiques, reprise après arrêt Android et pression mémoire;
- trafic réseau et destinations, permissions, logs et données persistées.

Effectuer une revue des entrées non fiables (ZIP, JSON, HTML, documents, URL, réponses modèle, synchronisation), des limites de taille, du traitement des erreurs, du stockage des clés et de l'effacement des buffers. Aucun test d'intrusion destructif sur appareil ou réseau réel sans environnement de test autorisé.

**Acceptation :** seuils documentés, aucune fuite/écriture hors racine, aucun crash reproductible bloquant.

## 6. Matrice de validation — état actuel

| Élément | Source présente | Exécution confirmée dans cette revue | Verdict |
|---|---:|---:|---|
| Revue de configuration Gradle/Android/CORE | oui | lecture statique | PASS statique seulement |
| Workflow CORE JVM | oui | non | BLOCKED / run arrêté avant la première étape |
| Workflow Python Termux | oui | non | BLOCKED / run arrêté avant la première étape |
| Workflow Android Kotlin + CMake/JNI | oui | non | BLOCKED / run arrêté avant la première étape |
| Audit structurel en lecture seule | oui | non | ADDED / NOT RUN |
| Tests fédération Kotlin/Python | oui | non | ADDED / NOT RUN |
| Tests runtime Termux | oui | non | ADDED / NOT RUN |
| Tests Android instrumentés | oui | non | ADDED / NOT RUN |
| Build APK / NDK | configuration présente | non | NOT TESTED |
| Qwen/Termux:API/Widget réels | adaptateurs présents | non | NOT TESTED |
| Transport fédération réel | contrat seulement | non | NOT IMPLEMENTED |
| Validation Infinix X6725 | scénario défini | non | NOT TESTED |
| APK de livraison | aucun nouvel artefact généré | non applicable | NOT GENERATED |

Pour les points 12–13, l'inventaire connu est de 27 tests source (9 Kotlin CORE, 1 Android instrumenté, 11 Python fédération, 6 Python runtime), tous **ADDED / NOT RUN**. Ne pas extrapoler ce nombre au dépôt entier.

## 7. Dépendances bloquantes et travaux hors de portée immédiate

1. **CI/runner** : rétablir une exécution GitHub Actions ou un environnement local contrôlé. Les échecs avant steps ne permettent pas de diagnostiquer le code.
2. **Android complet** : exécuter les tâches Gradle/SDK/NDK et les tests instrumentés.
3. **Infinix** : essais physiques indispensables pour les restrictions OEM, le service vocal, la RAM et le comportement thermique.
4. **SAF/PDF/OCR** : terminer et valider les adaptateurs concrets et les parcours documentaires.
5. **Termux** : vérifier le serveur Qwen existant, les composants Termux:API/Widget et le lancement réel.
6. **Fédération** : implémenter le transport chiffré authentifié, l'accord/confirmation de clé de session, les lots, la reprise et la synchronisation métier avant toute annonce de sync active.
7. **Automatisation Termux** : définir un mécanisme hôte explicite et observable; pas de daemon caché ni d'écoute permanente.
8. **Migration** : préparer une migration contrôlée des bases historiques vers `ORION_DATA_ROOT`; aucune migration automatique.
9. **Desktop** : les profileurs/contrats JVM/Python ne sont pas des applications PC livrées. Aucun installateur ni validation desktop n'est revendiqué. Ce chantier n'est pas un substitut à l'objectif prioritaire Android + Termux.

## 8. Politique de correction

Tout défaut démontré doit être corrigé directement dans la branche de travail indépendante si la correction est sûre et localisée. Avant correction :
- relire le fichier et son historique immédiat;
- vérifier qu'aucun commit plus récent n'a modifié le même chemin;
- conserver les originaux et éviter les réécritures globales;
- ajouter un test de régression ciblé;
- ne pas élargir les permissions ou supprimer une protection pour faire passer un test.

Après correction : relire le diff, vérifier les appels et contrats voisins, lancer le test ciblé si l'environnement le permet, puis consigner le résultat. Si un SDK, runner, appareil ou adaptateur manque, marquer **BLOCKED** ou **NOT TESTED**, sans simuler le résultat.

## 9. Conditions de fusion et de publication

La PR #12 doit rester en brouillon et non fusionnée tant que :
- les gates B, C et D n'ont pas passé;
- les tests instrumentés critiques et les gates E/F n'ont pas été exécutés;
- les risques des gates G/H ne sont pas fermés ou explicitement exclus du périmètre de la version;
- les documents d'état, le README et la liste des capacités ne promettent pas de fonctions non opérationnelles;
- une revue finale du diff, des licences, secrets et artefacts n'a pas été réalisée.

La fédération réelle peut rester une capacité future, mais elle doit être présentée comme non disponible dans cette version. Une livraison Android autonome peut être évaluée indépendamment du transport Termux/fédération, à condition que les fonctions non raccordées soient désactivées et clairement signalées.

## 10. Procédure de clôture et rapport

Chaque exécution doit produire un rapport contenant :
- date/heure UTC, commit SHA, branche, machine/OS et versions JDK/Gradle/SDK/NDK/Python;
- commande exacte, code de sortie et durée;
- tests découverts, exécutés, passés, échoués, ignorés;
- artefacts générés et SHA-256;
- scénarios appareil/Termux et logs expurgés;
- anomalies, sévérité, correction/commit et statut.

Statuts normalisés :
- **PASS** : contrôle exécuté et réussi;
- **FAIL** : contrôle exécuté et échoué;
- **BLOCKED** : contrôle impossible à lancer pour une dépendance identifiée;
- **NOT RUN** : contrôle disponible mais non exécuté;
- **NOT TESTED** : validation réelle requise et non effectuée;
- **NOT IMPLEMENTED** : fonctionnalité absente, contrat seul ou adaptateur manquant.

Aucun « point terminé » ne signifie « version prête à livrer » tant que les gates applicables ne sont pas passées.

## 10 bis. Évolution transversale — journal de synchronisation durable

Cette évolution complète les points 1–14 sans les remplacer et renforce particulièrement les exigences de persistance, sécurité, intégration et validation.

- CORE/JVM : `FileOrionSyncJournalStore`, snapshot versionné, borné, checksum, remplacement atomique obligatoire et restauration fail-closed.
- Android : `AndroidEncryptedOrionSyncJournalStore`, SQLite transactionnel sous `data/sync`, AES-GCM via Android Keystore, métadonnées chiffrées, contraintes de taille et rejet des liens symboliques.
- Tests : scénarios JVM et instrumentés couvrant restauration, idempotence, corruption, suppression, et absence de métadonnées sensibles en clair.
- Revue corrective : contrôle du chemin racine avant canonicalisation dans le stockage fichier; surcharge SQLite par chemin texte pour compatibilité avec le minSdk 26.
- Corrections de régression : tests Android pointant vers `filesDir/data/sync/orion-sync-journal.db` et nettoyage garanti de la ligne corrompue; stockage fichier aligné sur la limite maximale configurable de lots, avec test à 65 éléments.

Statut exact à cette révision :
- Sources et tests ajoutés : **IMPLEMENTED IN SOURCE / ADDED**.
- Exécution des tests : **NOT RUN**.
- Build Kotlin/Android : **NOT VERIFIED**.
- Transport fédéré, adaptateur Termux/desktop et synchronisation de bout en bout : **NOT IMPLEMENTED**.

Les adaptateurs ne sont pas encore raccordés à un cycle de synchronisation réseau. Cette évolution ne valide donc pas à elle seule les points 1–14 ni une livraison ORION.


### Extension — persistance durable du journal de synchronisation Termux (30/11/2026)

- Ajout de `termux-runtime/orion_sync_journal.py` : stockage SQLite durable, transactions immédiates, WAL, synchronisation complète, suppression sécurisée SQLite, capacité bornée et validation stricte des entrées.
- Les contenus de ligne sont chiffrés via deux fonctions AEAD obligatoirement injectées. Sans fournisseur, l'initialisation échoue; aucun repli en clair n'est prévu.
- Ajout de quatre tests Python : réouverture/persistance, contrôle des colonnes chiffrées, corruption, capacité et refus d'absence de fournisseur.
- Les tests utilisent un codec factice non cryptographique uniquement pour tester le contrat de stockage. Il ne doit jamais être utilisé en production.
- Statut : **SOURCE ADDED / TESTS ADDED / NOT RUN**. Aucun fournisseur AEAD Termux de production, gestionnaire de clés protégé, raccordement au runtime, ni transport réseau n'est encore livré. La synchronisation multi-appareils reste non opérationnelle.


### Extension — chiffrement authentifié AES-GCM du journal Termux (30/11/2026)

- Ajout de `termux-runtime/orion_sync_aead.py` : AES-256-GCM avec nonce aléatoire de 96 bits, authentification du ciphertext et AAD liant le contenu à l'identifiant du lot. Le numéro de version de clé permet de relire les entrées chiffrées avec une ancienne clé lors d'une rotation.
- Le composant ne génère, ne conserve et ne dérive aucune clé. Un résolveur externe doit fournir les clés AES-256 et identifier la version active. La gestion des clés protégées Android/Termux reste donc à réaliser.
- Dépendance déclarée dans `termux-runtime/requirements-sync.txt`.
- Tests ajoutés : nonce distinct, aller-retour, altération, mauvaise AAD, rotation, intégration au magasin SQLite; correction complémentaire du rejet d'identifiants d'éléments mal typés.
- Ajout d'une fabrique `open_encrypted_sync_journal(...)` reliant le chiffreur AES-GCM au magasin SQLite sans clé par défaut. Le workflow Termux installe maintenant explicitement la dépendance déclarée avant les tests.
- Statut : **SOURCE ADDED / TESTS ADDED / NOT RUN**. Pas de résolveur de clés de production, pas de raccordement au runtime, pas de transport réseau, pas de synchronisation opérationnelle.

## 11. Verdict du point 14

- **Développement documentaire/intégration :** PASS — architecture cible, inventaire des raccordements, gates, commandes et conditions de livraison définis.
- **Audit statique :** PARTIEL — configuration Gradle, modules, workflows et documents clés relus; audit exhaustif de chaque ligne des 228 fichiers non réalisé.
- **Corrections et compléments :** ajout d’un audit structurel en lecture seule, d’un workflow Android sans génération/livraison APK et d’un complément documentaire CI. Aucun défaut de compilation ne peut être affirmé sans exécution.
- **CORE/Termux/Android tests :** NOT RUN.
- **Build Android/NDK/APK :** NOT TESTED / NOT GENERATED.
- **Validation Infinix :** NOT TESTED.
- **Fédération réseau réelle :** NOT IMPLEMENTED.
- **PR #12 :** ouverte, brouillon, non fusionnée.

**Conclusion :** le point 14 est développé au niveau de l'intégration documentaire et du protocole de validation. La validation technique finale du projet reste bloquée par l'absence d'exécution CI/build et de tests sur les environnements réels. Il serait incorrect de déclarer ORION entièrement validé ou prêt à installer à ce stade.


### Extension — trousseau de clés Termux pour le journal de synchronisation (30/11/2026)

- Ajout d'un trousseau logiciel versionné déverrouillé par phrase secrète utilisateur, dérivation Scrypt et chiffrement AES-256-GCM du journal SQLite.
- Les secrets ne sont pas persistés; le trousseau expose explicitement `lock()`. Les anciennes versions restent accessibles après rotation pour permettre la lecture des entrées existantes.
- Tests ciblés ajoutés, y compris la composition SQLite; ils restent **NOT RUN**.
- Ce mécanisme ne remplace pas Android Keystore/StrongBox et ne protège pas un processus Termux compromis pendant le déverrouillage. L'interface utilisateur de déverrouillage et le raccordement au runtime restent à réaliser.
- Le transport, l'appairage et la synchronisation réelle restent **NOT IMPLEMENTED**. Aucun test Infinix ni build Android n'a été exécuté.


### Extension — commandes de cycle de vie du journal Termux

- Le runtime Termux et son entrée CLI interactive raccordent désormais le journal SQLite chiffré : initialisation/déverrouillage, rotation de clé et verrouillage explicites.
- La phrase secrète est demandée par saisie masquée; aucune phrase n'est fournie dans les arguments shell. La fermeture du runtime verrouille le trousseau.
- Tests runtime ajoutés pour le cycle de vie; ils sont **ADDED / NOT RUN**.
- Le journal ne crée pas encore de lots depuis les données métier et ne communique avec aucun pair. La synchronisation reste **NOT IMPLEMENTED**.


### Extension — préparation de lots depuis le runtime Termux

- Ajout d'un préparateur de lots avec consentement temporel, confiance de clé exacte et filtrage strict des domaines exportables.
- Les données personnelles, conversations et données système ne sont pas exportables par cet adaptateur.
- Les payloads sont reconstruits et leur empreinte est contrôlée avant toute remise à un futur transport.
- Tests ciblés ajoutés; ils restent NOT RUN. Aucun transfert réseau n'est implémenté.


### Extension — protocole signé et cycle de vie des lots Termux

- Ajout d'enveloppes de synchronisation signées, contrôles d'intégrité, identité du destinataire, fenêtre anti-rejeu et validation des enregistrements portables avant acceptation.
- Ajout d'accusés de réception signés liés à l'identifiant et au digest exacts du lot.
- Le journal SQLite gère maintenant les transitions atomiques et les délais de reprise; le runtime ne passe un lot à ACKNOWLEDGED qu'après vérification du pair, de sa signature, de la session/sequence et du digest.
- Tests ciblés ajoutés mais **NOT RUN** : GitHub Actions continue d'échouer avant l'initialisation des étapes (steps null, aucun journal disponible).
- Les fournisseurs de signature sont injectés et non encore raccordés à Ed25519/Android Keystore. Aucun socket/TLS, transport réseau, échange de session ou import distant n'est livré. Pas de validation Android ni Infinix.


### Extension — réception et import contrôlé des lots vérifiés

- Ajout d'un importateur de mémoire portable qui n'accepte que les messages vérifiés par le protocole ORION et exige une approbation explicite.
- Les données PERSONAL, CONVERSATION et SYSTEM restent exclues. Les doublons identiques sont idempotents; les conflits sont rejetés avant toute écriture et aucune suppression distante n'est appliquée.
- Les tests d'import sont ajoutés mais non exécutés. Les écritures restent individuelles, donc un incident disque peut encore produire un résultat partiel.
- Le transport réseau, le fournisseur Ed25519/Keystore réel, l'import Android et la validation physique restent bloqués/non implémentés.

### Point 34 — progression de l'adaptateur crypto multi-appareils (30/11/2026)
- Le runtime Termux dispose maintenant d'un adaptateur Ed25519 réel pour signer les enveloppes et accusés ORION-SYNC, et vérifier les signatures des pairs épinglés.
- La clé privée reste fournie par un callback externe; le module valide la preuve de possession contre la clé publique de l'identité avant d'autoriser la signature.
- Tests ciblés ajoutés mais non exécutés. Cette avancée ne clôt pas le point 34 : custody de clé protégée, transport TLS, négociation de session, endpoints de réception, approbation d'import et tests Android/Termux restent à raccorder ou valider.

### Point 34 — transport HTTPS/mTLS ajouté (30/11/2026)
- Client et serveur HTTPS Termux ajoutés avec TLS mutuel obligatoire côté serveur, validation du certificat et du nom côté client, TLS 1.2 minimum et limites de taille/framing HTTP.
- Serveur opt-in uniquement : aucune écoute automatique; boucle locale par défaut et activation LAN explicite.
- Le callback de réception doit vérifier l'identité Ed25519 et mettre le lot en attente d'approbation. Le transport ne modifie pas la mémoire.
- Code et tests ajoutés; exécution CI et essais réels : **NOT RUN / NOT TESTED**.


### Revue corrective Termux — raccordements, dépendances et lancement (30/11/2026)

Cette revue a identifié puis corrigé trois défauts concrets avant toute déclaration de disponibilité :

- **Recherche Web automatique** : une seconde définition de `should_fallback_to_web` écrasait la première et neutralisait les exclusions de sécurité. La définition redondante a été supprimée; des régressions couvrent les requêtes sensibles et les résumés.
- **Entrée du lanceur** : le bloc `if __name__ == "__main__"` précédait les définitions de `cleanup_resources`, `json_status` et `OfflineProvider`. En exécution directe, les fonctions appelées par `main()` pouvaient donc être indisponibles (notamment au nettoyage). Le bloc a été déplacé à la toute fin et un test d'ordre des définitions a été ajouté.
- **Dépendance Python** : l'installateur et le lanceur de tests refusent désormais Python inférieur à 3.10.
- **OCR Termux** : le paquet Tesseract Termux de base fournit les données anglaises, sans garantir les données françaises. L'installateur ne bloque plus tout l'OCR si `fra` est absent; l'adaptateur détecte les langues réellement installées et choisit `fra+eng`, `fra` ou `eng`, en refusant proprement l'absence totale de données. Tests de sélection ajoutés.

État après ces corrections :
- Relecture des fichiers modifiés et de leurs appels directs : effectuée.
- Harnais isolé de sélection des langues OCR : **4/4 PASS** (fra+eng, eng, fra, aucune langue).
- Suites unitaires Python du dépôt : **NOT RUN** dans cette session; l'environnement de travail n'a pas de clone exécutable du dépôt.
- Workflows sur le nouveau HEAD : aucun statut de réussite disponible à la dernière interrogation; les précédentes tâches CI avaient échoué avant leurs premières étapes (`steps=[]`, journaux `BlobNotFound`). Ne pas interpréter cela comme un échec de tests exécutés.
- Installation et exécution sur Termux/Android, chargement GGUF, navigateur, Termux:API/Widget et validation Infinix : **NOT TESTED**.

**Décision de lancement : BLOCKED pour une déclaration de mise en service.** Le code du lanceur a été corrigé, mais il faut encore une exécution complète des 34 modules de tests Termux, une validation CI/build disponible et un essai contrôlé sur l'appareil avec le chemin du modèle et son SHA-256 vérifiés. La PR #12 reste ouverte, en brouillon et non fusionnée.


### Revue complémentaire des tests OCR et CI — 30/11/2026
- Relecture des tests de l'adaptateur OCR après le changement de détection des langues : deux défauts dans les tests eux-mêmes ont été identifiés et corrigés. Les fixtures « fra seul » et « aucune langue » contenaient des séquences \\n littérales au lieu de vrais retours à la ligne; l'assertion du test combiné inspectait la commande Poppler au lieu de la commande Tesseract.
- Correctif appliqué dans termux-runtime/tests/test_orion_termux_document_adapters.py : fixtures avec vrais retours à la ligne; vérification de la commande Tesseract et de l'argument -l fra+eng.
- Relecture après commit : les fixtures renvoient maintenant les lignes fra/eng attendues et l'assertion vise la troisième commande (Tesseract), après l'inventaire des langues et le rendu Poppler.
- Inventaire actuel : 34 modules de tests Python Termux dans termux-runtime/tests. Le nombre de modules ne constitue pas un nombre de tests exécutés.
- Trois workflows associés au HEAD b62af05a8590dc49a63b500414e7a4091b8f6f6c (Termux Python, Kotlin/JVM, Android) sont terminés en échec avec steps=[]. Aucune étape de checkout, installation, compilation ou test n'a démarré; ce n'est pas un échec de tests exécutés. Aucun statut de réussite n'est publié.
- Le correctif des tests OCR est poussé sur la branche isolée. Les suites Python complètes, JUnit/Gradle, compilation Android/NDK et validation sur appareil restent NOT RUN / NOT TESTED.

Décision inchangée : BLOCKED — ORION n'est pas encore déclaré prêt à être lancé sur Termux. La prochaine validation nécessaire est l'exécution effective de l'ensemble des tests sur un environnement Python/Termux disponible, puis l'essai contrôlé sur l'Infinix avec binaire llama-server, GGUF et empreinte SHA-256 confirmés.


### Raccordement complémentaire de l'import documentaire Web — 30/11/2026
- Le contrôle MIME de `/api/document/import` n'acceptait que `application/octet-stream`, `application/pdf` et `text/plain`, alors que l'interface annonce aussi Markdown, CSV, JSON, HTML, DOCX et ODT. Selon le navigateur Android, ces fichiers arrivent avec des types MIME spécifiques et étaient rejetés en HTTP 415 avant d'atteindre le processeur documentaire.
- Correctif : ajout d'une liste blanche MIME explicite correspondant aux formats documentaires pris en charge par l'interface et le processeur (Markdown, CSV, JSON, HTML, DOCX, ODT), sans ouvrir les types exécutables ou arbitraires.
- Tests de régression ajoutés : import des six types supplémentaires et rejet d'un type exécutable non autorisé.
- Relecture statique du flux : le nom de fichier reste contrôlé, la taille reste plafonnée à 12 Mio, le verrou documentaire est conservé et l'enregistrement d'extraits demeure soumis à confirmation et au jeton de l'import.
- Les tests ajoutés n'ont pas encore été exécutés dans la suite officielle; ils sont donc **ADDED / NOT RUN**.


### Alignement du port Qwen entre raccourci et client — 30/11/2026
- Revue du chemin de démarrage : le superviseur lisait ORION_QWEN_PORT depuis ~/.orion-env, mais le raccourci laissait le client LocalQwenClient sur son port par défaut 8080. Une configuration personnalisée du port pouvait donc lancer le serveur sur un port et envoyer les requêtes du client vers un autre.
- Correctif : le raccourci transmet maintenant explicitement `--model-url http://127.0.0.1:${ORION_QWEN_PORT:-8080}` au lanceur, en cohérence avec la configuration du superviseur.
- Test de régression statique ajouté pour empêcher une divergence future entre port du superviseur et URL du client. Test ajouté, suite complète non exécutée.


### État après la revue de raccordement — 30/11/2026
- Derniers correctifs de code poussés : liste blanche MIME alignée sur les formats proposés par l'interface; tests de régression d'import ajoutés; raccourci Termux synchronisé avec ORION_QWEN_PORT pour que le client et le superviseur ciblent le même port; test statique correspondant ajouté.
- Vérification du HEAD de la branche : les commits correctifs sont présents; PR #12 toujours ouverte, en brouillon et non fusionnée.
- Les workflows associés aux commits de correction Python, Kotlin/JVM et Android sont de nouveau en échec avant la première étape (`steps=[]`). Les tests, compilations et checkout n'ont donc pas été exécutés. Les journaux du runner ne sont pas disponibles via GitHub (`BlobNotFound`).
- Le dépôt contient toujours 34 modules de tests Python Termux. Les nouveaux tests MIME et port Qwen sont ajoutés mais non exécutés.
- Pas de validation de l'environnement matériel : modèle GGUF et SHA-256 réels, capacité mémoire disponible pendant le chargement, Termux:API, navigateur et widget doivent encore être vérifiés sur le téléphone.

**Décision : BLOCKED.** Les derniers raccordements détectés ont été corrigés au niveau du code, mais ORION ne peut pas encore être déclaré prêt à l'emploi sans exécution réelle des suites, compilation et essai sur le téléphone.


## 14. Revue complémentaire — port Qwen du lancement CLI manuel (30 novembre 2026)

Une seconde vérification du chemin de démarrage a identifié un cas non couvert par le correctif du raccourci d'accueil : lorsqu'un opérateur lançait directement `start_orion_termux.py --manage-model` avec `ORION_QWEN_PORT` personnalisé, le superviseur lisait ce port dans l'environnement, tandis que le client pouvait conserver son URL par défaut sur 8080.

Correction appliquée sur la branche de travail :
- l'URL par défaut du client est maintenant construite à partir de `ORION_QWEN_PORT` (8080 si absent);
- lorsque `--manage-model` est actif, le port effectif du client est comparé au port du superviseur avant le démarrage du processus Qwen;
- une URL non locale ou un port différent provoque un refus explicite avant le lancement du modèle;
- quatre tests de régression ont été ajoutés : port par défaut configuré, port différent refusé, port personnalisé concordant accepté et hôte non local refusé.

Fichiers modifiés :
- `termux-runtime/start_orion_termux.py`
- `termux-runtime/tests/test_orion_termux_launcher.py`

**État de preuve :** correction et tests ajoutés par commit source; tests non exécutés dans cet environnement. Le HEAD courant est `fd65d02fe2a5aa8ff646d5732d84a35afd26d4ec`. La consultation des runs associés à ce HEAD ne retourne aucun run de validation. Les trois workflows précédemment observés s'étaient arrêtés avant la première étape (`steps=[]`); aucune compilation ou suite de tests ne peut donc être déclarée PASS.

**Décision inchangée : BLOCKED.** La validation complète Python, Kotlin/JVM, Android/NDK, le démarrage réel de llama-server/GGUF et le test sur Infinix restent obligatoires avant le lancement utilisateur.


## 15. Revue complémentaire — validation stricte de l'URL Qwen avant lancement (30 novembre 2026)

La relecture du raccordement client/superviseur a confirmé que le client LocalQwenClient rejetait déjà HTTPS, les identifiants, les chemins, paramètres et fragments non autorisés, mais que le contrôle préalable du lanceur ne rejetait pas tous ces cas avant de démarrer le processus llama-server. Le nettoyage arrêtait ensuite le processus si la construction du client échouait, mais le lancement du modèle était inutile.

Correction appliquée :
- validation préalable limitée à HTTP sur loopback, sans identifiants, chemin applicatif, query ni fragment;
- validation de la plage du port superviseur;
- refus avant supervisor.start() pour les URL HTTPS ou malformées;
- ajout de tests de régression pour HTTPS, chemin, query et identifiants.

Fichiers modifiés :
- termux-runtime/start_orion_termux.py
- termux-runtime/tests/test_orion_termux_launcher.py

Commits : 65a641267be15ce02777b7dbfb4f1e41a90ba44c (source), puis 8cbcb8a261e7f93589b385720cbb76a97b8b9b1f (tests). Le second commit est le HEAD observé à la mise à jour de cette section.

**Validation :** source et tests ajoutés, mais non exécutés localement. Les deux workflows déclenchés sur le dernier commit (Python Termux et Android) se sont terminés en échec sans aucune étape publiée (steps=[]); cela ne démontre ni un échec du code ni un PASS des tests. Les suites Kotlin/JVM, Python, Gradle/Android/NDK et le test matériel restent non validés.

**Décision : BLOCKED.** Ne pas lancer ORION sur le téléphone comme version prête à l'emploi avant l'exécution réelle des tests, la compilation requise et la validation sur Infinix X6725.


## 16. Alignement dépendances OCR français — 30 novembre 2026

La revue des dépendances facultatives a révélé une incohérence : l'adaptateur OCR accepte correctement les données linguistiques fra seules, mais l'installateur exigeait eng même lorsque fra était disponible. L'installateur pouvait donc bloquer une configuration OCR française pourtant prise en charge par le moteur.

Correction : l'installateur accepte désormais au moins l'une des langues fra ou eng et annonce clairement le mode disponible (fra+eng, français seul ou anglais seul). Un test de régression statique vérifie que le chemin fra seul n'est plus exclu.

Fichiers : termux-runtime/install_orion_termux.sh et termux-runtime/tests/test_orion_termux_document_adapters.py.
Commits : aad89b2d18f3c3dd4c26fca7c59728d8bd44ba9e (installateur), 9ee58a2bda70782d769f3314592d92f19068fa12 (test).

Validation : correction relue dans le code; test ajouté mais non exécuté. Aucun test global Termux, build Android/NDK ou essai matériel n'est confirmé PASS. Décision : BLOCKED jusqu'à exécution des validations requises.


## 17. Contrôle de cohérence après la correction OCR — 30 novembre 2026

La vérification de suivi a détecté une corruption introduite dans la modification précédente de l'installateur OCR et de son test de régression : un fragment de bloc shell s'était retrouvé au milieu de la commande grep, et le test Python contenait un ancien corps de test inséré dans une chaîne d'assertion. Ces défauts auraient empêché une validation correcte.

Corrections effectuées sur la branche :
- reconstruction du bloc OCR de l'installateur avec contrôle explicite de la présence de fra ou eng, puis messages distincts pour fra+eng, fra seul ou eng seul;
- reconstruction de la fin du module de tests OCR, en conservant les tests précédents et en ajoutant une vérification statique cohérente;
- alignement du guide Termux pour ne plus prétendre que fra et eng sont obligatoires simultanément.

Commits : 5f8da711c36a7bc5437fea55a0669d9cb1a142a6 (installateur), 35b43a96bd2f0b8e4b4f93fbc02ca17fcdd38c83 (tests), e374e8928d8e4b79c4c9c663fafce14b29c5ef1d (documentation).

**État de vérification :** relecture structurelle du contenu récupéré après correction effectuée. Le shellcheck/bash -n, la compilation Python et les tests unitaires n'ont pas été exécutés dans un environnement de dépôt. Les workflows GitHub doivent encore être examinés sur le HEAD final; aucune réussite de test n'est revendiquée.

**Décision : BLOCKED.** Cette revue a trouvé et corrigé un défaut introduit par le patch précédent; elle confirme qu'il faut continuer à inspecter le code après chaque écriture, puis exécuter les vérifications réelles avant de considérer la branche prête.


## 18. Cohérence du test de port Qwen et état CI final — 30 novembre 2026

La revue croisée du validateur et de son test a relevé que le nouveau message d'erreur générique ne correspondait plus à l'expression régulière du test existant pour un port client/superviseur différent. Le validateur distingue maintenant les URL mal formées/non autorisées (adresse invalide) d'un hôte/port ne correspondant pas au superviseur (message explicite de désaccord de port). Le test existant du port différent correspond de nouveau au contrat.

Fichier : termux-runtime/start_orion_termux.py. Commit : 41b13c14cc22d2c6769ec82c664dd394bf1f7f92.

Vérifications de suivi : les cinq fichiers critiques récupérés après correction ne contiennent plus les fragments de corruption OCR précédemment détectés; les expressions de test OCR et le bloc shell attendu sont présents. Cette inspection est statique, pas une exécution.

État du dernier HEAD : 41b13c14cc22d2c6769ec82c664dd394bf1f7f92. Les trois workflows (Termux Python, CORE Kotlin/JVM, Android/NDK) se sont terminés en échec avant la première étape publiée (steps=[]). Le dépôt contient 34 modules de tests Python Termux, 70 fichiers de tests Kotlin du CORE et 71 fichiers Kotlin de tests Android/instrumentation selon les chemins du PR; aucun de ces totaux ne signifie que les tests ont été exécutés.

Autres prérequis encore ouverts dans docs/TERMUX_LAUNCH_READINESS.md : tests HTTP et Python complets, tests Kotlin/Gradle, compilation Android/native, parcours navigateur/widget, commandes vocales et notifications Android, reprise après arrêt/crash, chargement réel du modèle et mesures RAM/température sur Infinix X6725. Le dépôt n'inclut pas le Gradle Wrapper; les workflows actuels installent Gradle 8.9 séparément, ce qui convient à la CI mais laisse le build local dépendant d'un Gradle installé.

**Décision finale de cette passe : BLOCKED — ORION n'est pas prêt à être déclaré lançable sur Termux.** Le code et les tests continuent d'être audités/corrigés; aucune date ne peut être promise tant que les runners ne démarrent pas et que l'essai sur le téléphone n'a pas été réalisé.
