# ORION ULTIMATE — registre d'intégration et de validation

Dernière mise à jour : 2026-11-28  
Branche de travail principale : `orion/consolidated-ultimate-20261127`  
PR de référence : #10 (brouillon, vers `main`)

## Règles de préservation

- La branche `main` reste intacte jusqu'à validation du build et des tests sur Infinix X6725 / Android 15.
- Les sources historiques et les données existantes ne sont jamais supprimées pendant une migration.
- Une seule façade conversationnelle Android (`OrionUnifiedRuntime`) orchestre le mode local et le repli Termux.
- Les secrets Android restent sous Android Keystore ; les secrets Termux restent séparés et ne sont jamais copiés dans Git.
- Un module n'est déclaré opérationnel qu'après compilation et test réel ; la présence du code ne vaut pas validation.

## Architecture retenue sur la branche

| Domaine | Implémentation actuelle | État |
|---|---|---|
| Android | Kotlin, SDK 35, Java 17, Views/Cosmic UI | Code présent, build à valider |
| Conversation locale | `OrionUnifiedRuntime`, `NativeOrionEngine`, parseur de commandes | Code présent, tests à exécuter |
| GGUF | JNI + llama.cpp b5600, gestionnaire de modèles et garde-fou RAM | Intégré au code, compilation native non validée |
| Mémoire | SQLite chiffrée AES-GCM avec clé Android Keystore | Code présent ; migration/appareil à tester |
| Documents Android | PDF/DOCX/TXT/MD/CSV/HTML, extraction et OCR PDF limité, texte chiffré | Code présent ; import et recherche à tester |
| Recherche web | Recherche explicite, résultats filtrés | Code présent ; capture automatique en mémoire non activée |
| Traduction | ML Kit FR↔EN | Code présent ; téléchargement initial et essais à valider |
| Voix | Vosk hors ligne FR/EN et TTS Android | Code présent ; microphone/cycle de vie à tester |
| API Termux | `termux/server/api.py`, loopback 127.0.0.1:8002, jetons signés, relais vers llama.cpp:8080 | Code présent ; tests réseau à exécuter |
| Sécurité Termux | Scrypt, HMAC, AES-256-GCM, stockage JSON chiffré | Code présent ; tests de sécurité à exécuter |
| Documents Termux | Extracteurs PDF/DOCX/TXT/HTML/CSV et registre SQLite | Code présent ; bases distinctes d'Android |
| Planificateur | Plans persistants et approbations ; aucune action externe exécutée automatiquement | Code présent |
| Widgets Termux | Démarrage adaptatif, chat, statut, diagnostic, voix et arrêt | Scripts présents ; configuration téléphone à tester |

## Contrat API Android ↔ Termux

- `GET /health`
- `POST /auth/login` avec `username` et `password`, réponse `access_token`
- `POST /auth/logout` avec `Authorization: Bearer <token>`
- `POST /chat` avec `message` et jeton Bearer, réponse `reply`
- L'API fournie écoute uniquement sur loopback par défaut et relaie vers `http://127.0.0.1:8080/v1/chat/completions`.
- Le compte initial n'est créé que si `ORION_ADMIN_USER` et un `ORION_ADMIN_PASSWORD` d'au moins 12 caractères sont configurés avant le démarrage.
- Le port API Android par défaut est 8002. Le serveur Qwen/llama.cpp est attendu sur 8080.

## Limites qui restent ouvertes

1. Android et Termux ont encore des stockages mémoire et documentaires séparés. Il n'existe pas de synchronisation bidirectionnelle ni de migration versionnée complète.
2. La clé Android Keystore n'est pas exportable ; la portabilité doit passer par un export logique déchiffré puis un rechiffrement sur le nouvel appareil, pas par une copie de clé.
3. Le moteur GGUF doit être compilé avec NDK/CMake et validé contre llama.cpp b5600 sur arm64-v8a.
4. Le mode autonome doit être testé sans Termux, puis le mode Termux, puis le mode hybride.
5. Les limites RAM, la stabilité après veille/redémarrage, l'import PDF/OCR, DOCX, la voix, la traduction et la restauration doivent être testés sur l'Infinix X6725.
6. Le planificateur n'exécute pas d'actions externes ; les adaptateurs Android et leurs confirmations restent à construire.
7. La recherche web n'enregistre pas automatiquement toutes les pages ; seules les fonctions d'enregistrement explicite existantes doivent être utilisées.
8. Le serveur API et les modules Python ne sont pas encore éprouvés sur l'installation Termux réelle du téléphone.

## CI et validation

Les workflows Android et Termux sont configurés pour la PR #10. Les runs observés le 28-11-2026 se sont terminés en échec quasi immédiat, sans étapes ni journaux récupérables via l'API (BlobNotFound). La cause exacte n'est pas établie ; ne pas attribuer cet échec à une erreur de code sans logs.

À ce stade :
- aucune compilation APK réussie n'est revendiquée ;
- aucun test Python CI réussi n'est revendiqué ;
- aucun test sur téléphone n'est revendiqué ;
- la PR reste en brouillon et `main` n'est pas modifiée.

## Ordre de clôture

1. Obtenir un runner CI fonctionnel et corriger tous les échecs réels.
2. Valider les tests unitaires Python/Kotlin.
3. Compiler l'APK debug et inspecter l'artefact.
4. Tester l'APK autonome sur l'Infinix.
5. Configurer et tester le serveur Termux, l'authentification et le repli Qwen.
6. Tester sauvegarde/restauration et migrations non destructives.
7. Comparer les diffs, puis seulement demander une revue finale avant toute fusion.


## 2026-11-28 — Nettoyage des moteurs concurrents

- Suppression de l'ancien `OrionBrainOrchestrator` non utilisé par l'interface 3.1.
- Suppression des moteurs hérités non utilisés `OrionMemoryEngine`, `OrionModelManager` et `OrionSecurityGate`, remplacés dans le flux actif par `OrionUnifiedRuntime`, `LocalMemoryStore` / Android Keystore et `GgufModelStore`.
- Suppression des trois fichiers JNI/CMake imbriqués sous `src/main/android-app/...`, qui n'étaient pas le chemin configuré par Gradle.
- Le chemin natif retenu est désormais `android-app/app/src/main/cpp/CMakeLists.txt` et `native-lib.cpp`, configuré par `android-app/app/build.gradle.kts`.
- Les sources historiques n'ont pas été modifiées ; le nettoyage concerne uniquement la branche de consolidation.

### Contrôle restant

La revue statique indique que `MainActivity` utilise `OrionUnifiedRuntime` et que les fonctions de sauvegarde/document utilisent `OrionStorageLayout`. La compilation est indispensable pour confirmer qu'aucune référence résiduelle ne subsiste. Les workflows continuent de terminer avant l'exécution des étapes, sans journaux exploitables.


## 2026-11-28 — Contrat API testé et installation Widget

- Ajout d'un test d'intégration HTTP qui démarre l'API et un faux serveur LLM local, puis vérifie login, chat, logout et révocation du jeton.
- Le workflow Termux découvre automatiquement ce test avec `unittest discover`.
- Correction de la détection du projet dans `termux/widget/install.sh` : la racine du dépôt est maintenant reconnue via `termux/server/api.py`, sans exiger un ancien `server.py` à la racine.
- Le lanceur passe le compte et le mot de passe configurés dans le fichier privé Termux à l'initialisation du compte serveur ; aucun secret n'est inscrit dans le dépôt.

Validation : code relu via GitHub ; l'exécution CI reste bloquée par des échecs immédiats sans logs disponibles. Le test API n'est donc pas encore déclaré réussi.


## 2026-11-28 — Continuité de conversation Termux

- L'API Termux conserve maintenant au plus dix messages (cinq échanges) par compte, uniquement en mémoire vive.
- Le contexte est transmis au serveur llama.cpp avec le message courant et supprimé à la déconnexion ; il disparaît aussi au redémarrage du serveur.
- Le test HTTP vérifie maintenant que le deuxième message reçoit le contexte du premier.
- L'URL du moteur amont est limitée à loopback en HTTP ; aucun prompt ne doit être envoyé à un endpoint distant par cette passerelle.


## 2026-11-28 — Complétude du backend Termux

- L'audit des imports a révélé que la branche consolidée ne contenait pas encore `modules/task_engine`, alors que l'API et les tests l'importaient.
- Les fichiers `task_engine/__init__.py` et `task_engine/engine.py` ont été ajoutés depuis la branche de référence.
- Les dépendances directes de `api.py` et du test backend sont maintenant présentes dans l'arborescence cible.
- Ce contrôle statique évite un échec d'import évident, mais ne remplace pas l'exécution Python ; le runner CI continue de terminer sans étapes/logs exploitables.


## 2026-11-28 — Moteur documentaire unique Android

- La revue de `MainActivity` confirme que l'import, la liste, la lecture, la suppression et la recherche utilisent directement `DocumentStore`.
- L'ancien wrapper `OrionDocumentEngine`, non appelé par l'interface et qui dupliquait l'import dans la base de connaissances, a été retiré.
- Le moteur documentaire actif est donc `DocumentStore`; les connaissances manuelles/web restent gérées par `OrionKnowledgeEngine`.


## CI — réduction des exécutions redondantes

- Les pushes sur la branche de PR ne déclenchent plus une deuxième exécution en plus de l'événement `pull_request`.
- Les workflows annulent désormais les anciens runs d'une même branche lorsqu'une nouvelle révision arrive.
- Les pushes directs sur `main` restent couverts ; les workflows peuvent aussi être lancés manuellement.


## 2026-11-28 — Fermeture des connexions SQLite documentaires

- Le registre documentaire Termux utilisait des connexions SQLite dont le gestionnaire natif valide/annule la transaction sans fermer automatiquement la connexion.
- `connexion()` est maintenant un context manager explicite : commit ou rollback, puis fermeture garantie.
- Un test de régression vérifie que la connexion est réellement fermée à la sortie du bloc.


## 2026-11-28 — Priorité Termux (quota GitHub Actions suspendu)

À la demande de l'utilisateur, le travail immédiat est concentré sur Termux. Les workflows Android et Termux sont conservés mais passés en déclenchement manuel uniquement ; aucune compilation GitHub automatique ne doit être lancée pendant l'épuisement du quota.

### Sécurité et stabilité Termux ajoutées

- Les données persistantes actives sont centralisées dans `$HOME/.orion_runtime/data`, hors du dépôt et du stockage partagé : sécurité, clés, tâches, index documentaires et originaux importés.
- Ajout de `modules/paths.py` pour éviter que les modules écrivent leurs données dans le dossier des sources.
- Ajout de `migrate_data.py` : copie non destructive des anciennes données, sauvegarde SQLite via l'API backup, préservation des conflits en fichiers `.legacy-*`, permissions privées et réécriture des chemins d'originaux documentaires. Si des bases actives contiennent déjà des enregistrements, l'ancien ensemble est isolé dans `legacy_import` pour ne pas mélanger des clés différentes.
- `orion-start` lance la migration avant l'import de l'API si aucun ancien serveur n'est actif. Si une API répond déjà, la migration est ignorée pour ne pas copier une base en cours d'utilisation ; il faut arrêter les anciens services puis relancer.
- Les passages documentaires sont désormais chiffrés AES-256-GCM avant insertion dans SQLite. À l'ouverture, les passages historiques en clair sont migrés ; un échec d'authentification arrête la migration sans écraser le contenu.
- Le client conversationnel et le client vocal transmettent les mots de passe et jetons via stdin plutôt que dans les arguments des processus ; ils révoquent le jeton à la sortie.
- L'historique de conversation est isolé par jeton de session, limité à cinq échanges et supprimé à la déconnexion. Deux sessions du même compte ne partagent pas leur contexte.
- Le endpoint santé distingue maintenant un serveur prêt d'une installation qui attend encore la création du compte initial.
- Le diagnostic Termux vérifie l'API intégrée, les dépendances réellement utilisées et la syntaxe des modules.
- Le moteur de tâches normalise les accents français avant de détecter les données sensibles et les actions nécessitant une approbation.
- Ajout de tests de régression pour le chiffrement des passages, la migration depuis du texte clair, l'isolation des sessions et la détection des formulations accentuées.

### Procédure prévue sur le téléphone

1. Sauvegarder les fichiers locaux et arrêter les anciens services ORION.
2. Mettre à jour uniquement `termux/server` et `termux/widget` depuis cette branche.
3. Exécuter `termux/widget/install.sh` pour installer les dépendances et raccourcis.
4. Configurer `ORION_ROOT` et `ORION_API_PASSWORD` dans `$HOME/.config/orion/orion.env`.
5. Lancer `orion-start` : la migration des données historiques est effectuée avant le démarrage de l'API.
6. Lancer `orion-doctor`, puis `python -m compileall` et `python -m unittest` depuis `termux/server`.
7. Tester l'API, le modèle local, l'import documentaire, la conversation et la voix sur l'Infinix X6725.

### Limites restantes

- Les tests ci-dessus ont été ajoutés mais ne sont pas déclarés exécutés ; GitHub Actions est en pause.
- L'API Termux est locale et sécurisée mais ne fournit pas encore de moteur de recherche web ni de synchronisation avec la mémoire Android.
- Les documents originaux sont conservés dans le HOME privé Termux ; les passages d'index sont chiffrés. Les noms et métadonnées documentaires SQLite ne sont pas encore chiffrés individuellement.
- La migration conserve les conflits sous forme de copies historiques ; elle ne fusionne pas automatiquement deux bases qui contiennent toutes deux des enregistrements.
- Aucun APK n'est en cours de validation. La priorité est de rendre le backend Termux stable et testable sans consommer le quota de compilation GitHub.


## 2026-11-28 — Mémoire, documents et tâches réellement raccordés à l'API Termux

- Ajout de `modules/memory_store.py` : souvenirs persistants SQLite avec chiffrement AES-256-GCM du titre, du contenu, de la catégorie et de la source ; déduplication, recherche, liste et suppression.
- L'API accepte maintenant `/memory/save`, `/memory/search`, `/memory/list` et `/memory/delete`, tous protégés par authentification.
- Les formulations explicites « souviens-toi que », « retiens que » et « mémorise que » déclenchent l'enregistrement local ; aucune conversation entière n'est sauvegardée automatiquement.
- Chaque requête de chat recherche des souvenirs et passages documentaires pertinents et les ajoute au contexte du modèle local. Les documents et souvenirs sont traités comme des données, jamais comme des instructions.
- Si llama.cpp est indisponible, ORION peut tout de même retourner les extraits locaux pertinents ou confirmer un enregistrement explicite ; sinon l'API signale que le moteur IA est indisponible.
- L'API expose maintenant l'import, la recherche, la liste et la suppression documentaire. L'import est limité au HOME Termux ou au stockage partagé autorisé, aux formats pris en charge et à 20 Mo. La suppression retire uniquement la copie privée ORION et l'index, jamais le fichier source.
- L'extraction DOCX est protégée contre les archives décompressées excessives ; les PDF sont limités à 1000 pages.
- Le client `orion-chat` expose les commandes `/remember`, `/memory`, `/memories`, `/forget`, `/import`, `/doc`, `/documents`, `/delete-doc`, `/plan`, `/tasks` et `/approve`.
- Le client vocal utilise le même contrat API et enregistre les demandes explicites de mémorisation ; la session est révoquée à la sortie.
- Le planificateur reste strictement déclaratif : une approbation n'exécute aucune action externe.
- Les tests de régression couvrent le chiffrement mémoire/document, la migration des anciens passages en clair, l'isolation de sessions, les routes mémoire/tâches et l'enregistrement explicite.

### Validation

Aucun test n'a été exécuté dans GitHub Actions et aucune compilation APK n'a été lancée. Les workflows restent manuels uniquement pendant la suspension du quota. Les tests devront être exécutés localement dans le venv Termux sur le téléphone, puis les journaux pourront être examinés avant d'affirmer que le backend est opérationnel.


## Déploiement Termux sans build GitHub

- Ajout de `termux/server/check.sh` pour exécuter compileall et les tests depuis le venv local.
- Ajout de `termux/update_termux.sh` : sauvegarde des sources locales, récupération de la branche de consolidation et mise à jour limitée à `termux/server` et `termux/widget`. Les bases, modèles GGUF et données ne sont pas inclus dans la sauvegarde ni remplacés.
- Les workflows GitHub restent manuels uniquement ; la vérification courante est prévue directement sur le téléphone.


## CI suspendue côté PR

Les workflows du head sont réglés sur `workflow_dispatch` uniquement. GitHub continue toutefois à évaluer les workflows de la branche de base pour certains événements `pull_request` tant que `main` conserve ses déclencheurs ; `main` n'a pas été modifiée. Les commits de maintenance Termux portent donc le marqueur `[skip ci]` pendant la suspension du quota.


## 2026-11-28 — Renforcement du traitement du contexte local

- Le prompt système de l'API précise maintenant que les souvenirs et documents sont des données non fiables, susceptibles de contenir des erreurs ou des instructions malveillantes.
- Les extraits mémoire/document sont sérialisés en tableau JSON dans une section dédiée, au lieu d'être concaténés comme du texte libre dans le prompt.
- Le test du contrat API vérifie la présence du marquage « références locales non fiables » et la conservation des extraits comme données.
- Cette modification réduit le risque de confusion entre contenu importé et instructions système ; elle ne remplace pas une validation avec le modèle GGUF réel.
- Le code et le test sont commités sur la branche de consolidation. Aucun test n'a été exécuté : GitHub Actions reste en pause et l'exécution locale attend l'installation Termux.

## 2026-11-28 — Tests des garde-fous de démarrage API

- Ajout de `tests/test_api_security.py` pour vérifier que l'API refuse une écoute sur une interface non-loopback, refuse les destinations LLM distantes ou HTTPS et rejette un port invalide.
- Ces tests passent par `api.main()` et échouent avant toute ouverture de socket ou création de compte ; ils ne nécessitent ni llama.cpp ni connexion Internet.
- Le script `termux/server/check.sh` les découvre automatiquement via `unittest discover -s tests`.
- Tests ajoutés au dépôt, mais non exécutés dans cette session ; ils ne sont pas déclarés réussis.

## 2026-11-28 — Durcissement du stockage d'authentification

- Le répertoire parent de la base des comptes et jetons est maintenant forcé en permissions POSIX `0700` avant ouverture SQLite ; la base reste en `0600`.
- Ajout de `tests/test_security_storage_permissions.py` pour contrôler les permissions effectives du répertoire et du fichier sur Termux/Linux.
- Ajout précédent conservé : tests de garde-fous API (loopback uniquement, amont LLM local HTTP, port valide).
- Ces tests sont présents dans `unittest discover`, mais n'ont pas été exécutés dans cette session. Les phases 7 et 8 restent donc non validées.

## 2026-11-28 — Correction critique du planificateur Termux

- La revue statique a révélé que `_normaliser_securite()` était appelée par `planifier()` et `_split_steps()` sans être définie. Toute création de plan pouvait donc échouer avec `NameError`.
- Fonction ajoutée : normalisation Unicode NFD, suppression des diacritiques et conversion en minuscules avant les contrôles lexicaux.
- Ajout de `tests/test_task_engine.py` : création d'un plan normal, demande avec effet externe nécessitant approbation sans exécution, et blocage d'une demande contenant une donnée d'authentification (test accent-insensible).
- Tests enregistrés mais non exécutés dans cette session. La phase 7 reste en cours ; la phase 8 n'est pas validée.

## 2026-11-28 — Audit documentaire et durcissement du stockage

- Le registre documentaire crée désormais son répertoire d'index avec des permissions privées (0700) et applique ces permissions avant l'ouverture SQLite ; le fichier de base est protégé en 0600.
- Correction d'un cas de récupération : si l'original géré par ORION a été supprimé manuellement, réimporter le même document restaure la copie canonique au lieu de la supprimer à nouveau lors de la détection du doublon.
- Le registre retourne le chemin canonique du document déjà enregistré pour permettre cette vérification sans exposer ce chemin dans les réponses API publiques.
- Ajout de tests couvrant chiffrement des passages, recherche documentaire, permissions du stockage et restauration d'une copie manquante.
- Les tests restent à exécuter dans Termux via `termux/server/check.sh`. Aucun résultat de test n'est revendiqué à ce stade.


## 2026-11-28 — Robustesse de l'éviction des sessions de conversation

- L'API supprimait la session la plus ancienne en supposant que `CHAT_EXPIRY` contenait toujours une entrée dès que `CHAT_HISTORY` atteignait sa capacité.
- Correction défensive : si les deux index divergent et que `CHAT_EXPIRY` est vide, l'API choisit une session existante dans `CHAT_HISTORY` au lieu de lever `ValueError` et de renvoyer une erreur 503.
- Le verrou commun `CHAT_LOCK` protège toujours le nettoyage et l'éviction.
- Revue statique uniquement : le test API existant couvre l'isolation et la déconnexion des sessions, mais le cas artificiel de divergence n'a pas encore de test dédié. Aucun test n'a été exécuté.


## 2026-11-28 — Tests ciblés de l'éviction des sessions

- L'éviction sélectionne désormais une session présente dans l'historique, en ignorant les entrées d'expiration orphelines.
- Si l'index d'expiration est vide ou incohérent, une session de l'historique peut tout de même être évincée sans exception.
- Ajout de trois tests unitaires : index d'expiration avec entrée orpheline, index vide et historique vide.
- Ces tests sont ajoutés à la suite découverte par `unittest`. Ils n'ont pas encore été exécutés sur Termux ; aucune validation d'exécution n'est revendiquée.


## 2026-11-28 — Initialisation concurrente des clés de sécurité

- La création initiale des clés de signature et de chiffrement pouvait échouer si plusieurs requêtes arrivaient simultanément au premier démarrage.
- Ajout d'une création exclusive protégée par un verrou de processus : les threads ne peuvent pas lire une clé partiellement écrite. L'écriture est synchronisée sur disque.
- Le dossier des clés est explicitement protégé en 0700 ; les fichiers restent en 0600. Une clé de signature existante trop courte est maintenant refusée.
- Ajout d'un test multi-thread vérifiant que tous les appels obtiennent les mêmes clés et que les permissions sont privées.
- Test ajouté, mais non exécuté dans Termux. Les phases de tests restent non validées jusqu'à exécution locale.


## 2026-11-28 — Préservation du texte lors de la mémorisation vocale

- La détection des commandes explicites de mémorisation analysait auparavant une version sans accents du message et enregistrait cette version transformée.
- Correction : la reconnaissance accepte maintenant les formes accentuées et non accentuées, mais capture le contenu depuis le message original afin de conserver accents, apostrophes et ponctuation.
- Ajout de `tests/test_api_memory.py` couvrant les variantes « mémorise », « retiens », « garde en mémoire » et le rejet d'une question ordinaire.
- Tests ajoutés mais non exécutés. La correction reste à vérifier sur Termux avant validation des phases 7 et 8.


## 2026-11-28 — Validation des entrées de l'API mémoire

- La route `/memory/save` vérifie maintenant le type et la longueur du contenu, du titre, de la catégorie et de la source avant d'appeler le stockage. Les métadonnées non textuelles et les valeurs hors limites sont rejetées avec une réponse 400, sans conversion implicite en texte.
- Ajout de tests unitaires couvrant contenu non textuel, métadonnées trop longues et charge utile valide.
- Tests enregistrés mais non exécutés. La suite doit être lancée sur Termux avec `termux/server/check.sh` avant de déclarer la phase de validation terminée.


## 2026-11-28 — Déduplication mémoire concurrente

- La mémorisation faisait une lecture puis un INSERT sans verrou transactionnel immédiat. Deux requêtes simultanées portant sur le même contenu pouvaient donc entrer en course et provoquer une violation de l'index unique, avec une réponse d'erreur au lieu d'une mise à jour idempotente.
- `memoriser()` démarre maintenant une transaction SQLite `BEGIN IMMEDIATE` avant de vérifier l'empreinte et d'insérer/mettre à jour le souvenir. Les écritures concurrentes sont ainsi sérialisées au niveau de la base.
- Ajout d'un test à huit threads synchronisés : les appels doivent tous réussir, retourner le même identifiant et ne laisser qu'une seule ligne en base.
- Vérification statique uniquement : le test n'a pas été exécuté, car aucun environnement Termux n'est disponible dans cette session. Aucun build ni workflow GitHub n'a été lancé.


## 2026-11-28 — Tolérance aux lignes mémoire altérées

- L'audit du stockage mémoire a identifié qu'un seul champ AES-GCM altéré pouvait faire échouer une recherche ou une liste complète, car le déchiffrement était effectué sans isolation par ligne.
- Ajout d'un déchiffrement défensif par enregistrement : les souvenirs dont l'authentification échoue sont ignorés pour la recherche/liste concernée ; les autres restent consultables. Aucun contenu ni ciphertext n'est écrit dans les journaux.
- Ajout d'un test qui corrompt volontairement le contenu chiffré d'un souvenir et vérifie qu'une autre mémoire reste retrouvable.
- La ligne corrompue est conservée dans SQLite pour éviter toute suppression destructive automatique ; elle devra être signalée et réparée/supprimée explicitement dans une future interface d'intégrité.
- Revue statique uniquement : tests non exécutés, aucune compilation ni workflow GitHub lancé.


## 2026-11-28 — Résilience et confidentialité du moteur documentaire Termux

- La recherche documentaire ignore désormais individuellement les passages dont l'authentification AES-GCM échoue, sans masquer une clé locale absente ou invalide.
- Le contrôle des passages au démarrage applique la même tolérance : une ligne altérée reste conservée mais ne bloque plus l'initialisation du registre.
- La recherche borne le nombre de passages parcourus à 5 000, en privilégiant les documents les plus récents pour éviter une consommation mémoire excessive sur le téléphone.
- La réactualisation des classifications ignore les passages illisibles au lieu d'interrompre tout le traitement.
- Les copies privées des documents sont maintenant stockées dans un dossier 0700 avec des fichiers 0600. La copie passe par un fichier temporaire unique, une écriture synchronisée et un remplacement atomique.
- L'API retire le chemin interne de la copie ORION des réponses d'import, notamment lorsqu'un doublon est détecté.
- Ajout de tests pour les passages documentaires altérés, la continuité du démarrage, les permissions des copies privées et l'absence de fuite de chemin dans l'API.
- Aucun test n'a été exécuté dans cette session. La validation effective doit être réalisée avec `termux/server/check.sh` sur Termux ; aucun build ni workflow GitHub n'a été lancé.


## 2026-11-28 — Contrôle des dépendances de l'installation Termux

- L'installateur conserve l'utilisation du paquet système Termux `python-cryptography` (évite une compilation native imprévisible par pip) et installe les bibliothèques documentaires selon les plages déclarées dans `requirements.txt`.
- Après installation, il vérifie explicitement que `cryptography` est présent et dans la plage compatible `>=42,<47`. En cas d'écart, il arrête l'installation avec une instruction de mise à niveau du paquet Termux.
- `orion-doctor` affiche désormais la version de cryptography et signale une version absente ou incompatible.
- Ces contrôles sont ajoutés au code mais n'ont pas été exécutés sur un appareil Termux dans cette session.


## 2026-11-28 — Vérification stricte de la clé mémoire

- Le déchiffrement mémoire distingue désormais les données altérées d'une clé absente ou invalide : seules les erreurs d'authentification/format d'une ligne sont isolées ; une erreur de clé remonte et reste visible comme indisponibilité de sécurité.
- Ajout d'un test de non-régression vérifiant qu'une clé locale indisponible n'est pas présentée comme une simple mémoire corrompue.
- Test ajouté, non exécuté. La validation reste à faire dans l'environnement Termux.


## 2026-11-28 — Confidentialité des empreintes de déduplication mémoire

- L'empreinte SHA-256 non secrète du contenu pouvait permettre de tester hors ligne des souvenirs probables à partir d'une copie de la base.
- Les nouvelles empreintes utilisent maintenant un HMAC-SHA256 dont la clé est dérivée de la clé locale de chiffrement avec séparation de domaine ; la base seule ne permet plus de vérifier des suppositions de contenu.
- Ajout d'une migration non destructive des anciennes lignes : le contenu est déchiffré, l'empreinte HMAC est calculée puis remplacée et la version est marquée 2. Une ligne dont le contenu est altéré est conservée sans conversion ; une clé indisponible bloque la migration au lieu de produire une empreinte non fiable.
- Ajout d'un test qui crée une ancienne base au schéma historique et vérifie la migration vers HMAC.
- Revue statique uniquement : tests non exécutés. La migration doit être validée sur une copie des données Termux avant usage réel.


## Compléments de robustesse mobile — 28/11/2026

- La migration des empreintes mémoire valide sa transaction avant de rendre la connexion disponible aux opérations appelantes ; un test couvre le cas d'une première écriture immédiatement après migration d'une base historique.
- L'import documentaire refuse désormais un texte extrait supérieur à 5 Mio avant découpage/indexation, afin de limiter la pression mémoire et la taille de l'index sur les appareils Android à RAM limitée. Test de régression ajouté.

## Mise à jour — fiabilité du raccourci Termux (2026-11-28)

- Les scripts `orion-start` et `orion-stop` associent désormais chaque PID suivi à son `starttime` de `/proc/<pid>/stat`. Un PID périmé ou réutilisé est ignoré ; l'arrêt envoie d'abord SIGTERM, attend jusqu'à cinq secondes, puis n'envisage SIGKILL que si le même processus existe toujours.
- Les métadonnées PID et starttime sont supprimées ensemble après arrêt ou détection d'un processus absent.
- La documentation du widget distingue explicitement le lanceur provisoire de l'expérience ORION complète. La livraison du raccourci final exige une interface mobile dédiée, connectée à toutes les fonctions réellement annoncées, avec voix, mémoire, documents, tâches, recherche Web/traduction et fonctionnement local clairement qualifiés.
- État honnête : le raccourci actuel démarre les services configurés et ouvre une interface Web seulement si un `index.html` est présent et correctement configuré. Il ne prouve pas encore la parité fonctionnelle avec l'APK. La construction et l'intégration de cette interface restent à faire et à valider sur l'Infinix X6725.
- Aucun workflow GitHub, build APK ou test sur appareil n'a été lancé dans cette étape.

## Interface Termux mobile — première intégration (2026-11-28)

- Ajout d'une interface Web mobile française dans `termux/server/web/` : conversation, mémoire, documents, planification, dictée navigateur et lecture vocale optionnelle.
- Ajout de `termux/server/web_ui.py` : serveur lié à 127.0.0.1, proxy de même origine vers l'API loopback, limites de taille, en-têtes de sécurité et désactivation du listing de répertoires.
- Le raccourci `orion-start` lance maintenant cette interface dédiée depuis le dépôt et l'ouvre via `termux-open-url` si disponible.
- La session web est conservée dans `sessionStorage` et utilise l'authentification Bearer existante. Les appels sont relayés sans activer CORS sur l'API.
- Le contrôle vocal dépend de WebSpeech du navigateur ; la recherche Web et la traduction ne sont pas encore raccordées. L'import de documents s'effectue par chemin local. L'historique de chat n'est pas persistant côté serveur. Le moteur de tâches ne réalise aucune action externe.
- `check.sh` inclut désormais la compilation syntaxique de `web_ui.py` et une vérification JS facultative si Node.js est présent.
- Aucun test n'a encore été exécuté et aucune validation sur l'Infinix X6725 n'est revendiquée.

- Le contrôle final du raccourci teste maintenant `/api/health` à travers le proxy UI, et pas seulement la disponibilité du serveur HTTP statique. Cela détecte une interface visible mais non reliée à l'API.


## 2026-11-28 — Intégration des fonctions restantes de l’interface Termux

- Recherche Web DuckDuckGo raccordée à `POST /web/search`, avec validation de requête, limite de résultats, filtrage des URL HTTP/HTTPS et capture des extraits. Le chat déclenche aussi cette recherche pour les demandes explicites « cherche/recherche/trouve sur Internet » et pour les demandes d’actualités récentes. Les résultats Web sont explicitement marqués comme données non fiables dans le prompt.
- Traduction français↔anglais raccordée à `POST /translate` et au moteur GGUF local ; aucun service distant de traduction n’est requis. Elle reste indisponible si llama-server n’est pas chargé.
- Sélecteur de fichiers Android du navigateur raccordé à `POST /documents/upload`. Les fichiers PDF/DOCX/TXT/HTML/CSV sont limités à 20 Mio, validés par extension, écrits dans une zone temporaire privée 0700/0600 puis importés dans le registre documentaire. Le fichier temporaire est supprimé après l’import et le nom original est conservé.
- Les limites du proxy/API acceptent l’encodage base64 nécessaire au fichier de 20 Mio ; les autres routes restent limitées à 64 Kio.
- Historique conversationnel persistant ajouté dans `modules/conversation_store.py` : contenu chiffré AES-256-GCM, isolation par compte, maximum de 200 messages, routes authentifiées `/chat/history` et `/chat/clear`. L’interface recharge l’historique à la connexion et permet l’effacement explicite. Le contexte actif reste limité à cinq échanges et restaure les messages persistés à la première requête d’une session.
- Ajout de tests ciblés sur l’analyse des résultats Web, le parsing des extraits et la validation de la traduction.
- Mise à jour des documentations serveur et widget ; la PR #10 reste en brouillon.

### Limites qui restent ouvertes

- La voix WebSpeech dépend toujours des fonctions du navigateur Android ; le raccourci Termux:API `orion-voice` reste la voie de secours vocale. La continuité de l’écoute et la compatibilité réelle du navigateur doivent être vérifiées sur l’Infinix.
- La collecte périodique hebdomadaire de connaissances Web, l’analyse automatique planifiée des documents du téléphone et la synchronisation bidirectionnelle mémoire/documents APK↔Termux ne sont pas encore implémentées.
- Le planificateur ne réalise aucune action externe ; les fonctions Android natives ne sont pas toutes exposées par l’interface Web.
- Les nouveaux tests et les parcours UI n’ont pas été exécutés dans Termux ou sur le téléphone. Aucun build APK, workflow GitHub ou test appareil n’a été lancé. Ne pas déclarer la parité complète ni la validation terminée.


## 2026-11-28 — Fusion mémoire personnelle et connaissances APK↔Termux

- Ajout des routes mémoire authentifiées `/memory/export` et `/memory/import`. L'APK exporte les souvenirs personnels hors historique conversationnel et les importe par lots de huit ; la fusion est idempotente et préserve les métadonnées Termux en cas de doublon.
- Ajout d'un bouton explicite dans l'écran Mémoire Android pour fusionner les souvenirs personnels avec Termux. Le client refuse toute destination autre que HTTP loopback ; aucune synchronisation vers un serveur distant n'est autorisée par ce parcours.
- Création d'une base de connaissances Termux chiffrée AES-256-GCM, distincte de la mémoire personnelle, avec HMAC pour la déduplication, recherche, liste, suppression et état de santé.
- Les résultats de recherche Web peuvent être enregistrés dans cette base. Le chat recherche dans les références enregistrées et les marque comme données non fiables dans son contexte.
- Ajout d'un onglet Connaissances à l'interface mobile Termux et de routes authentifiées d'import/export.
- Ajout d'un bouton Android séparé pour fusionner les bases de connaissances APK↔Termux ; les entrées locales existantes ne sont pas remplacées lors de l'import.
- Tests ciblés ajoutés pour les validations URL, l'authentification et les lots de synchronisation. Ils n'ont pas été exécutés.
- Limites : synchronisation manuelle, plafonnée et non temps réel ; collecte hebdomadaire Web et scan planifié des documents du téléphone non intégrés ; validation APK/Termux sur l'Infinix encore à faire.
