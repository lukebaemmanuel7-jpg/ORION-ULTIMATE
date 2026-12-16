# Registre des blocages Android / PWA — ORION

État audité le 16 décembre 2026 sur `feat/android-statistics-core-integration-20261216` (PR #74). Ce registre sépare les défauts corrigeables dans le dépôt des validations qui exigent un appareil, un service distant ou une décision de conception. Aucun statut « terminé » n'est attribué sans preuve.

## A. Blocages de code à corriger

| ID | Blocage constaté | Cause | Résolution attendue | État |
|---|---|---|---|---|
| PWA-01 | Shell Web local et accès CORE | Shell reconstruit; bridge AndroidX limité à l'origine locale et à trois actions, avec conversation.send routé vers MainActivity.processMessage(). | Compiler puis vérifier historique/envoi et erreurs sur appareil. | CODE ET ROUTAGE CORE INTÉGRÉS — runtime non vérifié |
| PWA-02 | Icônes raster présentes mais fidélité visuelle non certifiée | Les PNG 192/512 ont été ajoutés; ils sont une interprétation simplifiée et non un rendu pixel-identique du SVG maître. | Régénérer depuis `icon-source.svg` avec le script canonique dans un environnement rasterizer, contrôler visuel/dimensions/alpha et remplacer les PNG. | ASSETS PRÉSENTS — QUALITÉ VISUELLE À FINALISER |
| PWA-03 | Service Worker non exploitable dans le WebView actuel | L'ancien chargement `file:///android_asset/` ne fournissait pas une origine HTTPS exploitable. | Utiliser AndroidX WebKit `WebViewAssetLoader` avec origine HTTPS locale, puis vérifier l'enregistrement, le cache et le mode hors ligne sur appareil. | CODE MODIFIÉ — `https://appassets.androidplatform.net`; runtime SW non vérifié |
| PWA-04 | Manifest / raccourcis | Le shell et les deux PNG référencés sont présents; cohérence des chemins contrôlée dans le manifeste. | Vérifier installation, affichage des icônes et raccourcis sur Android. | ASSETS PRÉSENTS — APPAREIL NON TESTÉ |

## B. Fonctionnalités non implémentées / choix techniques

| ID | Blocage constaté | Cause | Résolution attendue | État |
|---|---|---|---|---|
| VOICE-01 | Wake Word non opérationnel | Aucun modèle acoustique n'est validé pour ORION; le service Android est un squelette qui s'arrête sans ouvrir le micro. | Sélectionner un modèle licencié, l'évaluer sur le mot-clé et l'appareil cible, puis implémenter adaptateur, activation opt-in, notification persistante, arrêt et raccordement au flux vocal CORE. | BLOQUÉ PAR MODÈLE / ADAPTATEUR / UX — micro non ouvert |
| SYNC-01 | Synchronisation inter-appareils non validée en réel | Aucun second appareil ORION appairé, pair actif, endpoint HTTPS opérationnel ni ACK signé réel disponible pour test. | Appairer un second appareil via le protocole de fédération existant, configurer endpoint HTTPS, effectuer livraison puis vérifier ACK/signature/transcript. | BLOQUÉ — environnement externe requis |
| SYNC-02 | Confiance TLS de transport limitée au trust système | Le transport utilise le socket factory SSL système; aucune configuration de confiance personnalisée ORION/client-certificate n'a été confirmée. | Décider si le trust système suffit au modèle de menace; sinon concevoir et tester une politique de confiance explicite sans désactiver la validation TLS. | À DÉCIDER / À TESTER |
| VAULT-01 | Retrait local de l'identité fédérée | Backend concret et inventaire explicite présents. Gate, façade, stores, création du répertoire outbox, purge et vérification partagent le verrou de processus. Les écritures temporaires `.new`, sauvegardes `.bak` et entrées filesystem non suivies (dont liens symboliques pendants) sont traitées en échec fermé. | Vérifier par compilation et tests d'interruption que les opérations en vol sont drainées, que chaque alias/fichier est purgé et que les données personnelles restent intactes. La révocation distante reste distincte et non garantie sans ACK signé. | CODE RENFORCÉ — tests/build et validation distante non faits |

## C. Validation et livraison

| ID | Blocage constaté | Cause | Résolution attendue | État |
|---|---|---|---|---|
| BUILD-01 | Compilation Android non vérifiée | Aucun build Gradle exécuté dans cette séquence; environnement de build et dépendances SDK/NDK doivent être disponibles. | Autorisation explicite, environnement Android SDK/NDK/Gradle disponible, puis build debug et correction des erreurs. | NON VÉRIFIÉ |
| TEST-01 | Tests unitaires et Espresso non exécutés | Les tests sont présents, mais aucune exécution ni appareil/émulateur n'a été utilisée. | Après autorisation, lancer tests JVM, instrumentation et tests sur Infinix; publier rapports. | NON VÉRIFIÉ |
| APK-01 | APK final non livré | Pas de build validé ni contrôle installation/signature. | Après BUILD-01/TEST-01, générer APK, vérifier signature, installer et faire smoke test. | NON VÉRIFIÉ |

## Ordre de résolution

1. Origine HTTPS WebView et shell local : code intégré; vérifier le Service Worker sur appareil.
2. Générer/intégrer les icônes PNG 192/512 et valider le manifest.
3. Choisir et intégrer un moteur Wake Word local avec consentement explicite.
4. Valider la synchronisation sur deux appareils réels et trancher la politique TLS.
5. Définir la suppression d'identité au niveau CORE.
6. Exécuter build, tests, installation et smoke tests après autorisation.

## Garde-fous

- Une seule identité, un seul CORE et une mémoire partagée.
- Aucune API fictive, aucun faux état « connecté », aucun ACK simulé présenté comme réel.
- Ne pas activer le microphone en arrière-plan sans opt-in explicite et indicateur permanent.
- Ne pas désactiver la validation TLS.
- Ne pas fusionner PR #74, modifier `main` ou toucher PR #73 dans le cadre de ce registre.
- Les builds/tests/Actions restent à lancer seulement après feu vert explicite.


## Mise à jour de progression — 16 décembre 2026

Commits supplémentaires sur la branche de travail :
- `a4b70fd` : WebViewAssetLoader, désactivation de l'accès file://, aucun bridge JS.
- `36a31b0` : dépendance AndroidX WebKit 1.12.1.
- `6b8d300` : shell `orion-ui.html` reconstruit avec six sections navigables et messages d'intégrité explicites.

Le shell est un premier déblocage de structure, pas une interface métier entièrement connectée. Les icônes PNG restent à générer/intégrer. Aucun build ni test n'a été lancé; le fonctionnement du Service Worker sur l'origine appassets reste à confirmer sur appareil.


### Correctif de cohérence source — 16 décembre 2026

- `e31e1b2` : retrait d'un import `OrionColors` inutilisé et potentiellement non résolu dans `OrionWebViewActivity.kt`. Ce correctif évite une cause de compilation potentielle; aucune compilation n'a été lancée, donc il ne constitue pas une preuve de build réussi.


### Correctif de maintenance PWA — 16 décembre 2026

- Unification du point d'entrée de génération des icônes : `android-app/tools/generate-icons.sh` délègue désormais au script canonique `android-app/scripts/generate-pwa-icons.sh`. Cela évite que deux implémentations divergent.
- Le générateur n'a pas été exécuté et les PNG ne sont pas encore présents : PWA-02 reste ouvert.
- Vérification de cohérence du shell : les fragments de raccourcis `#messages` et `#meeting` ciblent bien les sections `messages` et `meeting` présentes dans `orion-ui.html`.
- Le Service Worker reste à valider dans le WebView réel; aucune réussite d'installation/cache hors ligne n'est revendiquée.


### Correctif de routage Service Worker — 16 décembre 2026

- `77d73ac` : ajout du routage des requêtes du Service Worker via `ServiceWorkerControllerCompat` et le même `WebViewAssetLoader` que la page principale, sous réserve de la disponibilité de `SERVICE_WORKER_BASIC_USAGE`.
- Motif : les requêtes émises par un Service Worker ne passent pas par le `WebViewClient` de la page. Sans client dédié, les ressources locales de l'origine `appassets` risquent de ne pas être résolues pendant les fetchs du worker.
- PWA-03 reste **CODE MODIFIÉ / RUNTIME NON VÉRIFIÉ** : l'enregistrement, l'installation, le cache et le fonctionnement hors ligne doivent encore être confirmés sur appareil Android.
- Aucun build ni test n'a été lancé.


### Icônes PWA intégrées — 16 décembre 2026

- `9176c67` ajoute `icon-192.png` (192 × 192) et `icon-512.png` (512 × 512) dans `android-app/app/src/main/assets/`.
- Les deux fichiers sont de véritables PNG indexés avec dimensions encodées dans IHDR; les en-têtes Base64 relus depuis GitHub commencent par la signature PNG standard. Le manifeste référence déjà ces deux chemins.
- **Limite visuelle à noter :** les PNG intégrés sont une interprétation raster simplifiée à deux couleurs du symbole orbital (fond sombre + cyan), pas un rendu pixel-identique du SVG maître. Une génération fidèle depuis `icon-source.svg` reste préférable avant publication finale.
- PWA-02 passe à **ASSETS PRÉSENTS / CONFORMITÉ VISUELLE À FINALISER**. L'affichage, l'installation PWA et les icônes adaptatives n'ont pas été testés sur appareil.


### Accès explicite à l'aperçu Web — 16 décembre 2026

- `3d7e5ee` ajoute à l'accueil natif un bouton « APERÇU WEB · NON CONNECTÉ AU CORE ».
- `dd78092` route cette action vers `OrionWebViewActivity`, déjà déclarée dans le manifeste avec `exported=false`.
- L'accès à l'activité WebView n'était auparavant pas visible depuis la navigation utilisateur : ce blocage de découvrabilité est corrigé au niveau source.
- Le libellé prévient explicitement que le shell Web n'est pas connecté au CORE. Aucun pont JavaScript ni accès métier supplémentaire n'a été ajouté.
- **Statut : CODE INTÉGRÉ / COMPILATION ET PARCOURS SUR APPAREIL NON VÉRIFIÉS.**


### Durcissement de la navigation WebView — 16 décembre 2026

- `b2fabaa` interdit la navigation principale vers toute origine autre que `https://appassets.androidplatform.net`.
- Le WebView refuse le contenu mixte HTTP/HTTPS et active Safe Browsing.
- L'HTML local actuel ne contient pas de script distant ni de requête réseau métier identifiée lors de l'inspection statique.
- Ce contrôle porte sur la navigation principale; il ne remplace pas une politique CSP stricte ni un audit dynamique complet des sous-ressources.
- **Statut : CODE INTÉGRÉ / COMPILATION ET TESTS DE SÉCURITÉ NON EXÉCUTÉS.**


## Mise à jour — interface Web, Wake Word et retrait d'identité

### Interface Web ↔ CORE natif

- `eacc920` ajoute un pont AndroidX WebMessageListener limité à l'origine HTTPS locale et au frame principal.
- `13c7af2`, `fbc1cf8`, `b1d9846`, `84a728e` et `6a2dbf6` durcissent la validation des messages, la taille des charges, les constantes et les déclarations.
- Actions autorisées uniquement : `core.status`, `conversation.history`, `conversation.send`.
- `9147421` connecte l'écran Messages Web au même callback `MainActivity.processMessage()` que l'interface native. Les réponses et l'historique passent par le service locator et le dépôt conversationnel chiffré existant; aucun dépôt mémoire Web n'est créé.
- `10b0fa3` ajoute une CSP locale qui interdit les connexions réseau, objets, frames et formulaires externes. Les scripts/styles inline restent autorisés car le shell les contient encore.
- Le pont ne donne pas accès aux clés, préférences, stockage, outils, synchronisation, commandes ou suppression d'identité.
- **Statut : CODE INTÉGRÉ / API AndroidX conforme à la documentation / COMPILATION ET EXÉCUTION NON VÉRIFIÉES.** Le pont reste désactivé si WebMessageListener n'est pas pris en charge.

### Wake Word

- Décision documentée dans `docs/ANDROID-WAKE-WORD-DECISION.md`.
- Moteur candidat retenu : sherpa-onnx KWS, local et compatible Android/ARM64; aucun modèle acoustique n'est encore approuvé.
- Le modèle doit faire l'objet d'une vérification de licence indépendante et d'une évaluation spécifique du mot « ORION » en français.
- Aucun service microphone permanent ni permission supplémentaire n'a été ajouté. Activation future obligatoirement explicite, notification visible, arrêt immédiat, pas d'audio transmis ou persisté.
- **Statut : CHOIX MOTEUR DOCUMENTÉ / MODÈLE ET SERVICE NON IMPLÉMENTÉS.**

### Retrait de l'identité fédérée

- Contrat documenté dans `docs/ORION-IDENTITY-RETIREMENT-ADR.md`.
- Le périmètre « identité uniquement » préserve conversations, mémoire personnelle, connaissances et tâches.
- La procédure exige un inventaire, arrêt des nouvelles opérations fédérées, journal transactionnel reprenable, suppression vérifiée des alias Keystore et des fichiers associés, et gestion distincte des états de confiance/synchronisation.
- La révocation distante de l'identité locale n'est pas garantie par le protocole actuel; aucune réussite distante ne doit être prétendue sans ACK signé.
- **Statut : CONTRAT DÉFINI / API DE SUPPRESSION NON IMPLÉMENTÉE.** Aucune donnée ni clé n'a été supprimée.


### Déblocage ciblé — 16 décembre 2026

- **Identité :** ajout d'une primitive interne idempotente deleteIdentityKeyMaterial(deviceId) qui cible uniquement les alias Android Keystore de signature et ECDH de cette identité et vérifie leur absence. Elle n'est appelée par aucun parcours utilisateur et ne touche pas aux données personnelles. L'orchestrateur transactionnel, le fichier AtomicFile, les stores fédérés et les tests de reprise restent à implémenter.
- **Wake Word :** audit documentaire d'un candidat KWS français. Sa fiche le destine à des phrases de sécurité/détresse; elle ne valide pas « ORION ». Aucun modèle embarqué et aucun service microphone créé. Le service reste bloqué jusqu'à validation acoustique adaptée.
- **Validation :** source uniquement. Aucun build, test, téléchargement de modèle, activation micro ou suppression d'identité exécuté.


### Mise à jour d'implémentation — coordinateur de retrait et service Wake Word

- Service Android `OrionWakeWordService` ajouté avec déclaration foreground de type microphone et contrôle préalable de RECORD_AUDIO. Il s'arrête sans capture tant que le modèle/adaptateur KWS validé manque.
- Coordinateur `OrionIdentityRetirementCoordinator` ajouté : journal AtomicFile, confirmation typée, étapes persistées, reprise idempotente et échec fermé sur journal corrompu.
- **Non terminé :** aucun backend de retrait concret n'est encore connecté pour bloquer les opérations fédérées, supprimer les stores et vérifier leur absence. Le coordinateur n'est pas raccordé à l'UI.
- **Non terminé :** aucun modèle KWS validé, aucun adaptateur audio et aucun démarrage depuis l'interface.
- Aucun build, test ou essai micro n'a été exécuté.


### Audit complémentaire — reprise du coordinateur

Un défaut de reprise a été corrigé : une transaction marquée `INCOMPLETE` est désormais normalisée et persistée en `PREPARING` avant la nouvelle tentative. Cela évite que l'ordre ordinal de l'enum fasse sauter toutes les opérations. Le correctif est statique; aucun test d'interruption n'a été exécuté.


## Mise à jour de progression — 16 décembre 2026 (commit a1eef4d)

- VAULT-01 : OrionFederationProcessLock est maintenant le verrou commun du gate, de la façade d'identité et des stores peer-trust, sync-journal, sync-outbox, revocation-outbox, peer-replay, ACK-replay et replay-sequence. Chaque entrée publique protégée prend ce verrou puis appelle requireOpen(). Le retrait bloque d'abord le gate sous ce même verrou : une opération déjà engagée termine avant le blocage; une opération en attente voit ensuite le gate fermé et échoue.
- Le constructeur du store de payload vérifie également le gate avant de créer son répertoire.
- Le backend concret ne révoque pas les copies distantes; un ACK signé reste nécessaire pour prouver une révocation distante.
- Wake Word : toujours volontairement non opérationnel. Le modèle français examiné n'est pas validé pour ORION; aucun micro n'est ouvert.
- Validation : source uniquement. Aucun build, test, APK ou test sur téléphone n'a été lancé, conformément à la consigne. La compilation et les tests sur l'Infinix restent à faire avant usage réel.


### Durcissement source final — 16 décembre 2026

- **Retrait d'identité :** le lecteur du journal transactionnel verrouille désormais la fédération si le journal est présent mais illisible/corrompu, avant de signaler l'erreur. Le verrou durable peut remplacer un état interrompu/corrompu par un enregistrement de blocage valide.
- **AtomicFile :** le verrou fédéré traite un fichier temporaire `.new` comme un état incertain et refuse l'accès. La procédure de retrait supprime et vérifie désormais les fichiers fédérés de base, `.bak` et `.new`, en plus des payloads du répertoire d'outbox.
- **Concurrence :** les opérations restantes qui accèdent directement aux clés d'identité (signature de révocation, dérivation de clé, vérification du stockage matériel et chargement d'identité) sont sérialisées avec le même verrou de processus que le retrait.
- **Tests ajoutés, non exécutés :** `OrionIdentityRetirementCoordinatorTest` couvre la confirmation exacte, l'idempotence, la reprise après échec, le journal corrompu et un fichier temporaire de verrou interrompu. Ces tests attendent l'exécution Android instrumentée.
- **Limites fonctionnelles assumées :** le Wake Word demeure désactivé/non implémenté (aucun modèle acoustique ORION validé); la synchronisation multi-appareils et l'ACK distant restent à valider avec un second appareil et un endpoint réel. Ces deux fonctions ne doivent pas être présentées comme opérationnelles ni empêcher l'usage local de la conversation CORE si les tests de base réussissent.
- **État de livraison inchangé :** aucun Gradle build, test JVM/instrumenté, APK, installation ou test Infinix n'a été lancé. PR #74 reste en brouillon et non fusionnée; `main` reste intact.


### Audit approfondi du retrait fédéré — 16 décembre 2026

- Le journal de retrait, le fichier d'identité appareil et le gate vérifient désormais les entrées filesystem avec `NOFOLLOW_LINKS`; un lien symbolique pendant n'est plus confondu avec une absence de fichier.
- Le retrait de l'identifiant appareil supprime et vérifie explicitement le fichier de base, `.bak` et `.new`.
- La suppression et la vérification des magasins fédérés sont sérialisées par `OrionFederationProcessLock.LOCK`.
- La création du répertoire de payloads de synchronisation est elle aussi sérialisée avec le gate et le retrait, afin qu'un constructeur concurrent ne puisse pas recréer le répertoire après sa purge.
- Les tests instrumentés ajoutés couvrent maintenant l'interruption du journal de retrait, du gate et de l'écriture de l'identifiant appareil. Ils n'ont pas été exécutés.
- La source a fait l'objet d'une relecture statique après les modifications. Cela ne remplace pas la compilation Kotlin ni les essais Android.


### Audit de frontière fédérée et ordre transactionnel — 16 décembre 2026

- L'audit a identifié un chemin d'accès direct à `AndroidKeystoreFederationKeyStore` qui ne passait pas nécessairement par la façade. Les méthodes publiques de création, chargement, signature, dérivation et diagnostic matériel vérifient maintenant elles-mêmes le gate durable sous le verrou global. Les primitives internes de purge restent disponibles au backend après blocage.
- L'ancre du manifeste d'autorités (`orion-authority-anchor-*.enc` et ses alias AES) faisait partie de l'état fédéré mais n'était pas dans l'inventaire de retrait. Elle est maintenant verrouillée par le même gate et le même moniteur, et tous ses namespaces de stockage sont inclus dans la purge/vérification.
- L'ordre transactionnel a été corrigé : le gate durable est écrit **avant** le journal de retrait. Si le processus s'interrompt entre les deux, la fédération reste fermée. Les appels de retrait/reprise réaffirment aussi le gate sous le verrou global, y compris pour une transaction déjà marquée VERIFIED.
- Le coordinateur, les stores, l'ancre et le backend utilisent maintenant le même moniteur de processus pour sérialiser la reprise et les accès fédérés.
- Tests instrumentés supplémentaires ajoutés : accès direct Keystore après blocage et lecture/consultation de l'ancre après blocage. Non exécutés.
- Limite restante : un arrêt brutal après le verrouillage mais avant la création du journal laisse la fédération fermée sans transaction reprenable. La récupération exige alors une reprise explicite avec l'identifiant appareil et la confirmation exacte; c'est volontairement fail-closed.



### Audit du cycle de vie Android et du moteur natif — 16 décembre 2026

- **Défaut corrigé :** `OrionApplication` possède le routeur et le `NativeGgufModelGateway` partagés avec les workers WorkManager, mais `MainActivity.onDestroy()` déchargeait ce moteur lors de la destruction de l'activité. Une rotation, une fermeture de l'écran ou une recréation pouvait donc provoquer un déchargement inutile d'un composant qui n'appartient pas à l'activité.
- Le déchargement a été retiré de `MainActivity.onDestroy()`. Le moteur reste sous la responsabilité du processus Android.
- **Gestion mémoire ajoutée :** `OrionApplication.onTrimMemory()` et `onLowMemory()` demandent le déchargement sur un exécuteur dédié, jamais directement dans le callback UI. Le verrou interne du gateway sérialise cette opération avec une génération en cours.
- Le déchargement est donc différé en cas d'inférence active; aucune garantie de délai n'est revendiquée. Une génération ultérieure peut recharger le modèle si les conditions mémoire le permettent.
- **Audit statique complémentaire :** le modèle natif est bien un composant de portée processus; `OrionAgentWorker` réutilise le même routeur via `OrionApplication`. Le cycle de vie de l'activité ne doit pas détruire cette dépendance partagée.
- **Statut : CORRECTION SOURCE INTÉGRÉE / RELECTURE STATIQUE EFFECTUÉE / COMPILATION, TESTS WORKMANAGER ET TESTS MÉMOIRE NON EXÉCUTÉS.**
- Aucun build, test, APK, GitHub Actions ou essai sur Infinix n'a été lancé. L'état opérationnel final reste soumis aux essais et à l'approbation de l'utilisateur.
