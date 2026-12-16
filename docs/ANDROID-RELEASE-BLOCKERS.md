# Registre des blocages Android / PWA — ORION

État audité le 16 décembre 2026 sur `feat/android-statistics-core-integration-20261216` (PR #74). Ce registre sépare les défauts corrigeables dans le dépôt des validations qui exigent un appareil, un service distant ou une décision de conception. Aucun statut « terminé » n'est attribué sans preuve.

## A. Blocages de code à corriger

| ID | Blocage constaté | Cause | Résolution attendue | État |
|---|---|---|---|---|
| PWA-01 | `orion-ui.html` absent de `android-app/app/src/main/assets/` | La source originale n'a pas été retrouvée. | Reconstituer les écrans à partir des spécifications validées, puis connecter uniquement aux API CORE réellement exposées. | RECONSTRUIT — shell local intégré; connexion CORE non faite |
| PWA-02 | Icônes raster présentes mais fidélité visuelle non certifiée | Les PNG 192/512 ont été ajoutés; ils sont une interprétation simplifiée et non un rendu pixel-identique du SVG maître. | Régénérer depuis `icon-source.svg` avec le script canonique dans un environnement rasterizer, contrôler visuel/dimensions/alpha et remplacer les PNG. | ASSETS PRÉSENTS — QUALITÉ VISUELLE À FINALISER |
| PWA-03 | Service Worker non exploitable dans le WebView actuel | L'ancien chargement `file:///android_asset/` ne fournissait pas une origine HTTPS exploitable. | Utiliser AndroidX WebKit `WebViewAssetLoader` avec origine HTTPS locale, puis vérifier l'enregistrement, le cache et le mode hors ligne sur appareil. | CODE MODIFIÉ — `https://appassets.androidplatform.net`; runtime SW non vérifié |
| PWA-04 | Manifest / raccourcis | Le shell et les deux PNG référencés sont présents; cohérence des chemins contrôlée dans le manifeste. | Vérifier installation, affichage des icônes et raccourcis sur Android. | ASSETS PRÉSENTS — APPAREIL NON TESTÉ |

## B. Fonctionnalités non implémentées / choix techniques

| ID | Blocage constaté | Cause | Résolution attendue | État |
|---|---|---|---|---|
| VOICE-01 | Wake Word toujours absent | sherpa-onnx KWS est le moteur candidat. Un modèle français communautaire 3,3M a été repéré, mais sa fiche le décrit pour des phrases de sécurité/détresse, pas comme modèle validé pour « ORION ». | Obtenir un modèle réellement adapté ou démontrer par évaluation que le modèle accepte « ORION » avec un taux de faux réveils acceptable; vérifier licence, empreinte et compatibilité ARM64. Ensuite seulement, intégrer un service microphone opt-in, notification persistante, arrêt immédiat, limites thermiques/batterie et raccordement au flux vocal CORE. | BLOQUÉ — modèle français non approuvé; service non créé |
| SYNC-01 | Synchronisation inter-appareils non validée en réel | Aucun second appareil ORION appairé, pair actif, endpoint HTTPS opérationnel ni ACK signé réel disponible pour test. | Appairer un second appareil via le protocole de fédération existant, configurer endpoint HTTPS, effectuer livraison puis vérifier ACK/signature/transcript. | BLOQUÉ — environnement externe requis |
| SYNC-02 | Confiance TLS de transport limitée au trust système | Le transport utilise le socket factory SSL système; aucune configuration de confiance personnalisée ORION/client-certificate n'a été confirmée. | Décider si le trust système suffit au modèle de menace; sinon concevoir et tester une politique de confiance explicite sans désactiver la validation TLS. | À DÉCIDER / À TESTER |
| VAULT-01 | Suppression complète de l'identité indisponible | Une primitive interne supprime les deux alias Keystore exacts de signature/ECDH; le coordinateur et son journal durable existent. Mais aucun backend concret n'est raccordé aux magasins et aucun verrouillage global des opérations n'est prouvé. | Implémenter le verrouillage global, attendre les opérations en vol, purger les fichiers AtomicFile/base + .bak et alias de chiffrement exacts, vérifier chaque suppression et préserver les données personnelles. Tester les interruptions avant toute exposition UI. | PARTIEL — primitive + coordinateur présents; backend et verrouillage global absents |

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
