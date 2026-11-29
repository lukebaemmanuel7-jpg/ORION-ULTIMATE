# Point 5 — Android Keystore et gestion des clés ORION

Date : 29 novembre 2026  
Branche : `architecture/adaptive-multiplatform-core-v2`  
Statut : fournisseur Android ajouté et relié au flux SAF; validation instrumentée non exécutée.

## 1. Fournisseur de clés Android

`AndroidPortableDataKeyManager` utilise exclusivement le provider `AndroidKeyStore`. Les clés privées et secrètes ne sont jamais écrites dans `data/`, une archive, un fichier de configuration ou les logs. Aucune solution de repli logicielle silencieuse n'est permise.

### Clés AES-256-GCM
- Alias versionné : `orion.data.encryption.aes256gcm.vN`.
- AES 256 bits, GCM, nonce aléatoire obligatoire.
- Secret non exportable (`getEncoded() == null`).
- Accès par version pour permettre une migration chiffrée progressive.
- Révocation explicite seulement; une ancienne clé ne doit pas être supprimée tant qu'il reste des données chiffrées avec elle.

### Identité Ed25519
- Alias versionné : `orion.data.signing.ed25519.vN`.
- Génération via Android Keystore, paire vérifiée par auto-test de signature.
- Clé privée non exportable; clé publique récupérable pour l'échange et l'épinglage.
- Rotation crée une nouvelle identité puis bascule le pointeur actif seulement après génération et auto-test.
- La version active est recoupée avec les alias réellement présents dans Android Keystore; une valeur SharedPreferences restaurée à un ancien état ne suffit pas à sélectionner une identité plus ancienne.
- Les anciennes identités sont conservées jusqu'à révocation explicite afin de vérifier les archives précédentes.
- La révocation supprime l'alias privé; la clé publique de confiance doit être gérée séparément par le mécanisme de confiance du destinataire.

### Compatibilité
- Application actuelle : minSdk 26, Android 15 sur le terminal cible.
- AES-GCM et HMAC sont générés dans Android Keystore.
- L'implémentation Ed25519 Android Keystore exige API 33+. Sur API 26–32, l'opération échoue explicitement; aucun export de clé privée ni fallback logiciel n'est utilisé.
- Certains appareils/ROM peuvent refuser un algorithme même si l'API est suffisante. L'échec reste fermé et doit être signalé à l'utilisateur.

## 2. Intégration du chiffrement

Le gestionnaire fournit des clés `SecretKey` directement compatibles avec `PortableDataBundleCrypto`. Le contexte AAD doit être construit de façon canonique et lier au minimum bundleId, chemin relatif, version de clé et version du format. Le déchiffrement s'effectue exclusivement vers un staging privé : AES-GCM peut écrire du clair avant la vérification finale du tag; aucun octet ne doit être publié avant retour réussi de `decrypt()`.

Le ZIP v1 du point 4 n'est pas encore chiffré. Le présent point fournit le gestionnaire de clés, mais ne modifie pas implicitement le format d'archive.

## 3. Intégration signatures et SAF

`PortableDataSafBundleAccess` possède maintenant des surcharges qui utilisent le gestionnaire :
- export : clé privée active et certificat public Android Keystore;
- import : clé publique correspondant à une version explicitement approuvée.

Le lecteur ne fait jamais confiance à une clé publique transportée par l'archive. Pour un échange entre appareils, l'utilisateur doit épingler la clé publique du pair via un canal de confiance indépendant. La clé publique locale ne doit pas être automatiquement considérée comme confiance universelle.

## 4. Ancre locale d'historique

`SnapshotHistoryAnchor` implémente `PortableDataSnapshotHistoryTrustAnchor` :
- clé HMAC-SHA-256 non exportable dans Android Keystore;
- fichier d'état dans `noBackupFilesDir/orion-trust/`, exclu du backup Android;
- enveloppe canonique MAC-protégée;
- écriture temporaire, fsync et renommage atomique;
- refus d'une ancre existante altérée ou illisible;
- mise à jour append-only : génération strictement croissante et historique précédent conservé comme préfixe;
- vérification exacte de l'historique et de la génération haute.

**Limite fondamentale :** Android Keystore n'expose pas de compteur monotone matériel générique. Un HMAC empêche l'édition simple et la falsification de l'ancre, mais ne peut pas prouver la fraîcheur après restauration complète d'un ancien snapshot du système de fichiers, compromission de l'appareil ou suppression simultanée de l'état. Pour une anti-régression forte contre le rollback complet, il faut un compteur externe indépendant ou un service de confiance. La classe documente cette limite et ne prétend pas offrir une garantie matérielle qu'Android ne fournit pas.

## 5. Rotation et révocation

- Rotation de signature : nouvelle paire versionnée; l'ancienne est conservée jusqu'à décision explicite.
- Révocation de signature : suppression de l'alias privé local; les archives signées par cette identité ne seront plus créables sur cet appareil.
- Rotation AES : créer une nouvelle version, migrer et vérifier toutes les données, puis seulement révoquer l'ancienne version.
- La révocation d'une clé sur un appareil n'invalide pas automatiquement les copies publiques déjà distribuées. Les appareils pairs doivent recevoir une mise à jour authentifiée de leur liste de confiance.
- La sauvegarde Android automatique est désactivée dans le manifeste actuel; les clés Android Keystore ne sont pas exportables et ne migrent pas avec `data/`. Après changement de téléphone, les données doivent être restaurées puis re-chiffrées avec les nouvelles clés du terminal.

## 6. Tests ajoutés

`AndroidPortableDataKeyManagerTest` couvre :
- génération AES non exportable et aller-retour AES-GCM;
- identité Ed25519 stable et clé privée non exportable sur API 33+;
- persistance, validation et refus d'une régression de l'ancre d'historique.

Ces tests sont instrumentés et exigent un appareil/émulateur Android réel. Ils ne sont pas réputés exécutés tant que le runner Android n'a pas fourni un résultat.

## 7. État et limites

- Aucun secret, clé privée ou clé AES n'est exporté.
- Aucun secret n'est inclus dans `data/` ou dans le ZIP.
- Aucun fallback software n'est utilisé.
- Le format ZIP chiffré et l'interface de gestion des clés restent à intégrer aux points 4/14.
- L'échange/pairing de clés publiques entre appareils reste lié au point 12.
- Le test sur Infinix X6725, la disponibilité réelle du provider Ed25519 sur sa ROM et le niveau de sécurité matériel (TEE/StrongBox) restent NOT TESTED.
- Les tests instrumentés, compilation Android et vérification Gradle sont NOT RUN tant que CI ne démarre pas correctement.

**Verdict :** fournisseur de clés Android et ancre locale authentifiée développés; aucune certification sécurité ou matérielle n'est revendiquée.

## Tentative de validation CI

Workflow JVM #157 (run 46261405729) sur le commit du point 5 : échec immédiat du job; `steps: null`, aucun log exploitable (BlobNotFound). La relance du job (141341789138) a échoué de la même manière, toujours sans étapes. Ce workflow compile le CORE JVM et ne constitue de toute façon pas une validation Android Keystore. **Compilation Android et tests instrumentés : NOT RUN.** La raison exacte de l'échec avant étapes n'est pas exposée; aucune cause de facturation/quota n'est supposée.
