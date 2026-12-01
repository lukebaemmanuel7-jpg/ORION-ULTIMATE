# ORION — historique conversationnel persistant dans DATA

Date : 2026-12-01

## Objectif

Rapprocher ORION du fonctionnement conversationnel de ChatGPT : conserver un historique ordonné et réutilisable entre les ouvertures de l'application, avec un stockage unique partagé par les interactions écrites et vocales.

## Modifications réalisées

### 1. Dépôt DATA

Fichier : `android-app/app/src/main/java/com/orion/assistant/core/OrionFileDataRepository.kt`

- Ajout du fichier `data/conversations/history.tsv`.
- Ajout de `loadConversationHistory(limit)`, `saveConversationHistory(entries, limit)` et `clearConversationHistory()`.
- Sérialisation UTF-8 par entrée encodée Base64URL, une entrée par ligne : les accents, caractères non latins et retours à la ligne contenus dans un message sont préservés.
- Limitation par défaut aux 200 dernières entrées.
- Remplacement du fichier via fichier temporaire et déplacement atomique lorsque le système de fichiers le permet, avec repli sur un déplacement de remplacement.
- Le dépôt reste indépendant des classes Android et utilise le DATA déjà employé pour la mémoire et les connaissances.

### 2. Raccordement de l'interface au DATA unique

Fichier : `android-app/app/src/main/java/com/orion/assistant/MainActivity.kt`

- Au démarrage, l'interface charge en priorité l'historique depuis le DATA.
- Les anciennes données SharedPreferences (`history_ordered` ou ancien `history`) sont migrées si le nouveau dépôt est vide.
- Les anciennes clés sont ensuite supprimées pour éviter deux sources concurrentes.
- Chaque message utilisateur est enregistré immédiatement avant la génération du modèle : une interruption pendant le traitement ne fait donc pas perdre ce tour utilisateur.
- Chaque réponse ORION met à jour le même historique.
- L'effacement de l'historique efface désormais le dépôt DATA.

### 3. Tests ajoutés

Fichier : `tools/orion-core-smoke/OrionCoreSmoke.kt`

Ajout de contrôles couvrant :
- la sauvegarde puis la relecture depuis une nouvelle instance du dépôt ;
- la conservation des accents, caractères non latins et retours à la ligne ;
- la limite de rétention ;
- l'effacement et la vérification d'un historique vide.

## Vérifications et limites

- PASS — fichiers relus depuis GitHub après écriture ; SHA des blobs vérifiés.
- PASS — les chemins de chargement, migration, sauvegarde immédiate, sauvegarde de réponse et effacement sont présents dans l'interface.
- PASS — les tests de persistance conversationnelle ont été ajoutés au harnais JVM existant.
- NOT TESTED — exécution réelle de `tools/orion-core-smoke/verify.sh` : non exécutée dans un clone local complet pendant cette étape.
- NOT TESTED — compilation Android/Gradle et APK : bloquée par le quota de compilation actuellement consommé.
- NOT TESTED — redémarrage réel de l'application sur Infinix X6725.
- Limite — le DATA est encore dans le stockage privé de l'application (`filesDir/data`) ; il n'est pas encore exportable ni partagé directement avec Termux.
- Limite — le fichier n'est pas chiffré par Android Keystore ; ne pas y placer de secrets sensibles avant intégration de la couche de chiffrement.

## Git

Dépôt : `lukebaemmanuel7-jpg/ORION-ULTIMATE`

Branche : `audit/foundation-0.5.0-integration-status-20261201`

Commits de code :
- `87c0623ec832164bcc62950b2d73b45b94614d73` — ajout des primitives de stockage conversationnel.
- `a437e506fbca19e4369aaa8ebe1190d87854e91f` — raccordement de l'interface au DATA et migration.
- `7717de231aa3be43818d7da1a0a5cc9aea420cbf` — correction du séparateur de lignes du format persistant.
- `415c3b28967b3947802f729b55a185bd53aa485f` — premiers tests de persistance ajoutés.
- `8bedde377b9a13bcb6162415d5bfc08d2a13c04e` — test corrigé pour exercer un véritable retour à la ligne.
- `a1fe69c962dc3772c4f7b64e2a56067c411a19f7` — sauvegarde immédiate du tour utilisateur.

Blob SHA vérifiés après écriture :
- `OrionFileDataRepository.kt` : `c1b5af3302615398d168e8e1e2f00d2068ebdd31`
- `MainActivity.kt` : `901e284343d2eb0e5b9945b451adddf609da2497`
- `OrionCoreSmoke.kt` : `5499fbb6a6b1265f5503482241a840334f655fcb`

La branche principale n'a pas été modifiée.
