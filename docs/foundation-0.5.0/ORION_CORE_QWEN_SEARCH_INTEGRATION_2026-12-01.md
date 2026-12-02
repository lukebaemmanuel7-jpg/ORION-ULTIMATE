# ORION — raccordement Qwen, recherche unifiée et apprentissage de connaissances

Date : 2026-12-01  
Branche : `audit/foundation-0.5.0-integration-status-20261201`

## Changements réellement ajoutés

### 1. CORE et recherche

- `OrionCore` reçoit désormais un port `OrionSearchProvider`.
- Le CORE cherche d'abord dans la mémoire et les connaissances locales.
- Si les connaissances locales sont insuffisantes et que le message n'est pas une simple salutation/confirmation, il appelle la recherche distante.
- Les résultats sont dédoublonnés et injectés au contexte du modèle.
- Les résultats distants utilisés sont enregistrés dans le dépôt de connaissances via `OrionKnowledgeRepository.save`, avec leur URL source.

### 2. Moteur de recherche unifié — catégorie 2.6

Nouveau `OrionUnifiedSearchEngine`, dans le même source set Android et raccordé directement au CORE :
- exécution concurrente de plusieurs fournisseurs ;
- délai global partagé ;
- tolérance aux indisponibilités partielles ;
- classement par pertinence titre/contenu ;
- dédoublonnage par URL canonique ;
- cache TTL borné, maximum 256 entrées ;
- fermeture propre du pool de recherche.

Fournisseur actuellement connecté : `WikipediaSearchProvider`, API de recherche des pages francophones via HTTPS. C'est une première connexion Web réelle, mais pas encore une recherche exhaustive de tout Internet.

### 3. Adaptateur Qwen / Termux

Nouveau `TermuxQwenModelGateway` :
- cible uniquement `http://localhost:8080` ;
- découvre le modèle actif via `GET /v1/models` ;
- envoie le dialogue via `POST /v1/chat/completions` ;
- construit un prompt ORION avec historique borné, mémoires et résultats documentaires ;
- limite la génération à 384 tokens ;
- applique des délais de connexion et de réponse ;
- retourne une indisponibilité propre si Termux/llama.cpp ne répond pas.

Le modèle n'est pas intégré dans l'APK et l'application ne démarre pas Termux automatiquement. Le serveur Qwen doit être actif sur le téléphone.

### 4. Sécurité réseau Android

- Ajout d'une Network Security Config.
- Le trafic HTTP en clair reste interdit par défaut.
- L'exception en clair est limitée à `localhost`, pour la liaison locale Termux ↔ application.
- Le fournisseur de recherche externe utilise HTTPS.

### 5. Interface et exécution

- Les appels modèle et recherche sont exécutés sur un exécuteur de fond, et non sur le thread UI.
- Un indicateur temporaire est remplacé par la réponse finale.
- Les URL HTTPS des sources consultées sont affichées sous la réponse.
- L'exécuteur et le moteur de recherche sont arrêtés à la fermeture de l'activité.
- Les commandes explicites de mémorisation restent raccordées au même dépôt DATA.
- L'écran Mémoire affiche désormais les entrées de mémoire, les connaissances acquises et l'historique ; il permet d'effacer séparément la mémoire utilisateur, la base de connaissances ou l'historique, après confirmation.

## Modèle déjà partagé par l'utilisateur

Les échanges antérieurs confirment que le modèle Qwen avait déjà été fourni et exécuté dans Termux :
- `qwen2.5-0.5b-instruct-q4_k_m.gguf`
- chemin historique : `/data/data/com.termux/files/home/ORION_LINUX_SERVER/models/qwen2.5-0.5b-instruct-q4_k_m.gguf`
- taille historique : 485 452 288 octets
- serveur llama.cpp : `127.0.0.1:8080).

Un autre échange antérieur mentionnait `qwen2.5-1.5b-instruct-q4_k_m.gguf`. L'adaptateur découvre le nom actif par l'API et n'impose donc pas un nom de fichier fixe.

## Tests et vérifications

- PASS — compilation/exécution locale Kotlin/JVM du CORE, du dépôt DATA et du moteur de recherche dans un harnais de vérification couvrant persistance, liste/effacement des données, déduplication, séparation mémoire/connaissances, capture de résultats web, recherche de repli, classement, dédoublonnage multi-fournisseurs, panne partielle et cache.
- PASS — compilation syntaxique Kotlin des adaptateurs réseau Qwen/Wikipédia avec doubles JSON minimaux.
- PASS — vérification syntaxique Kotlin des adaptateurs Qwen et Wikipédia avec doubles minimaux des classes JSON ; ce contrôle ne remplace pas la compilation Android.
- PASS — relecture GitHub post-commit prévue dans la vérification finale de cette étape.
- NOT TESTED — exécution du script `tools/orion-core-smoke/verify.sh` depuis un clone complet du dépôt.
- NOT TESTED — compilation Gradle/APK ; aucun SDK Android n'est disponible dans l'environnement de travail courant.
- NOT TESTED — appel réel au serveur Qwen du téléphone et requête réelle à Wikipédia depuis l'application.
- NOT TESTED — validation sur appareil, reportée à la phase finale.

## Limites restantes

- La recherche connectée actuelle utilise Wikipédia francophone comme premier fournisseur ; d'autres fournisseurs officiels pourront être enregistrés dans le même moteur, selon leurs API et autorisations.
- L'adaptateur Qwen est codé et raccordé au CORE, mais son fonctionnement réel dépend du serveur Termux/llama.cpp actif. Il n'est donc pas déclaré validé sur l'appareil.
- Le DATA Android actuel est sous `filesDir/data`, privé à l'application. Il n'est pas encore le dossier exportable commun Android/Termux et n'est pas encore chiffré par Keystore.
- Les connexions aux services externes (messagerie, calendrier, cloud, etc.) nécessitent les API officielles, OAuth/jetons et permissions correspondantes. Aucune connexion n'est déclarée active sans authentification et test réel.
- La planification 2.7 doit réutiliser le mécanisme de rappels de la fondation 0.6.x ; les sources complètes correspondantes ne sont pas présentes dans cette branche, donc aucun second planificateur n'a été créé.
- Les intégrations fichiers/PDF/DOCX/OCR, multimodales et les adaptateurs sécurisés de synchronisation doivent être raccordés après inspection de leurs sources complètes.

## Fichiers concernés

- `android-app/app/src/main/java/com/orion/assistant/core/OrionCore.kt`
- `android-app/app/src/main/java/com/orion/assistant/core/OrionFileDataRepository.kt`
- `android-app/app/src/main/java/com/orion/assistant/core/OrionUnifiedSearchEngine.kt`
- `android-app/app/src/main/res/xml/network_security_config.xml`
- `android-app/app/src/main/java/com/orion/assistant/TermuxQwenModelGateway.kt`
- `android-app/app/src/main/java/com/orion/assistant/WikipediaSearchProvider.kt`
- `android-app/app/src/main/java/com/orion/assistant/MainActivity.kt`
- `android-app/app/src/main/AndroidManifest.xml`
- `android-app/app/src/main/res/xml/network_security_config.xml`
- `tools/orion-core-smoke/OrionCoreSmoke.kt`
- `tools/orion-core-smoke/verify.sh`
- `docs/foundation-0.5.0/ORION_CHATGPT_REFERENCE_AND_CONNECTIVITY_POLICY.md`
