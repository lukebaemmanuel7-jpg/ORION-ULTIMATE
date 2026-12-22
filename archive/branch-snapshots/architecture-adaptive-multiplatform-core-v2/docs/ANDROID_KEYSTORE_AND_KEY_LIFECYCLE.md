# Point 5 — Android Keystore et gestion complète des clés ORION

Date : 29 novembre 2026  
Branche : `architecture/adaptive-multiplatform-core-v2`  
Statut : implémentation renforcée; compilation Android et essais instrumentés encore bloqués/non exécutés.

## 1. Périmètre développé

Le point 5 couvre :
1. génération et stockage des clés locales;
2. chiffrement authentifié AES-256-GCM;
3. signatures Ed25519;
4. inventaire et versionnement;
5. rotation sans interruption de lecture des anciennes données;
6. révocation explicite et contrôlée;
7. qualification du niveau matériel TEE/StrongBox;
8. registre des clés publiques approuvées des appareils pairs;
9. ancre locale d'historique et contrôle anti-régression;
10. clé portable dérivée d'une phrase secrète pour les sauvegardes inter-appareils;
11. tests, documentation et raccordement SAF.

## 2. Fournisseur Android Keystore

Fichier : `android-app/app/src/main/java/com/orion/assistant/core/AndroidPortableDataKeyManager.kt`.

Le gestionnaire utilise le provider Android Keystore. Les clés privées et clés AES locales ne sont jamais écrites dans `data/`, les archives, les logs ou les SharedPreferences. Les préférences ne contiennent que des pointeurs/versionnements et un registre de clés publiques authentifié.

### AES-256-GCM local
- Alias versionnés : `orion.data.encryption.aes256gcm.vN`.
- Clés AES 256 bits, usage encrypt/decrypt, mode GCM, padding NONE et nonce aléatoire imposé par le provider.
- Vérification de non-exportabilité (`getEncoded() == null`).
- Qualification de sécurité exposée : `STRONGBOX`, `TEE_OR_HARDWARE` ou `SOFTWARE_BACKED`.
- Option `requireStrongBox` : exige API 28+ et refuse toute clé qui ne serait pas réellement StrongBox. Aucune substitution silencieuse par une clé logicielle; une clé nouvellement créée qui échoue à la vérification StrongBox est supprimée.
- Les appareils qui ne possèdent pas StrongBox peuvent continuer avec Android Keystore standard si la politique de l'appelant l'autorise.

### Ed25519
- Alias versionnés : `orion.data.signing.ed25519.vN`.
- Clé privée non exportable, clé publique récupérable.
- Auto-test de signature/vérification à chaque chargement.
- Version active déterminée d'abord par les alias réellement présents dans Keystore, pas par un simple pointeur de préférences restaurable.
- API 33+ requise par l'implémentation Android Keystore actuelle. Sous API 33, la fonction échoue explicitement.

### Inventaire
`keyInventory()` expose les générations locales de signature et de chiffrement, la génération AES active et la présence de la clé HMAC d'ancrage. Il ne révèle aucun secret.

## 3. Chiffrement et liaison AAD

Les fonctions `encryptPayload` et `decryptPayloadToStaging` appellent le primitive partagé `PortableDataBundleCrypto`.

Le contexte AAD canonique lie :
- version du format AAD;
- version de clé;
- identifiant du bundle;
- chemin relatif exact dans `data/`.

Les identifiants et chemins sont strictement validés : pas de chemin absolu, traversal `..`, séparateur alternatif, segment caché, segment vide ou chemin non canonique. Cela empêche de déplacer un ciphertext d'un bundle ou d'un chemin vers un autre sans échec d'authentification.

**Règle de publication :** AES-GCM peut produire des octets en clair dans le flux de destination avant que le tag final soit vérifié. Le déchiffrement doit donc écrire exclusivement dans un fichier/flux de staging privé. En cas d'erreur, tout le staging doit être détruit. Le résultat ne peut être publié qu'après retour réussi de `decryptPayloadToStaging`.

Le déchiffrement d'une version absente ne crée plus une nouvelle clé aléatoire sous le même numéro : `getExistingEncryptionKey` échoue fermé. La création de nouvelles générations est bornée à la génération active ou à la suivante; les nouvelles données sont chiffrées avec la seule génération active.

## 4. Rotation et révocation

### Rotation AES
- Génère la version suivante.
- Vérifie sa présence et ses propriétés Keystore.
- Bascule le pointeur actif seulement après création réussie.
- Les anciennes clés restent disponibles pour déchiffrer les sauvegardes précédentes.
- Une ancienne clé ne peut être révoquée que si l'appelant confirme explicitement que tous les payloads correspondants ont été migrés et vérifiés.
- La clé active ne peut jamais être révoquée par cette API.
- La révocation d'une version inexistante ne renvoie pas de faux succès.

### Rotation Ed25519
- Génère une nouvelle identité et réalise un auto-test avant le basculement.
- Les clés anciennes restent disponibles pour vérifier les anciens manifests.
- La révocation exige un paramètre d'approbation explicite.
- Pour révoquer l'identité active, un successeur est d'abord créé et son pointeur persistant validé; seulement ensuite l'ancien alias est supprimé. En cas d'échec, l'ancien alias reste disponible plutôt que de laisser ORION sans identité utilisable.
- La version maximale est bornée; l'API refuse une rotation impossible.

La révocation d'une clé de signature n'efface pas les signatures déjà produites. Elle empêche l'usage futur de la clé privée locale, tandis que la politique de confiance des appareils pairs doit être actualisée séparément.

## 5. Échange de clés publiques entre appareils

Le gestionnaire fournit :
- `exportSigningPublicKey(version)` : exporte uniquement la partie publique;
- `pinTrustedSigningPublicKey(encoded, expectedKeyId)` : épingle une clé Ed25519 uniquement si son empreinte SHA-256 correspond à l'empreinte confirmée par un canal indépendant;
- `getPinnedTrustedSigningPublicKey(keyId)` : retrouve une clé approuvée;
- `revokePinnedTrustedSigningPublicKey(keyId, explicitlyApproveRevocation)` : retire explicitement une confiance.

Le registre des clés publiques :
- est limité à 64 clés et 128 KiB;
- utilise un format canonique trié et versionné;
- vérifie l'empreinte de chaque clé;
- est authentifié par HMAC-SHA-256 avec une clé non exportable Android Keystore;
- refuse les entrées malformées, non canoniques, les empreintes incohérentes et les modifications sans MAC valide;
- ne remplace jamais silencieusement une clé déjà épinglée.

L'empreinte doit être comparée hors bande (par exemple échange QR avec vérification humaine ou futur protocole de pairing authentifié). Accepter automatiquement la clé contenue dans une archive annulerait la protection contre les archives forgées.

Le pont `PortableDataSafBundleAccess` permet maintenant l'import signé par une version locale ou par l'identifiant d'une clé pair préalablement épinglée.

## 6. Signatures de snapshots et rotation des identités

`PortableDataSnapshotManifestSignatureStore` accepte désormais plusieurs clés publiques de confiance :
- une clé principale utilisée pour signer les nouveaux manifests;
- des clés publiques additionnelles explicitement approuvées pour vérifier les anciennes signatures.

L'empreinte de domaine de confiance inclut l'ensemble trié des empreintes de clés et l'identité de l'ancre. Une rotation n'invalide donc pas automatiquement les anciens manifests tant que l'ancienne clé reste conservée et approuvée.

`recordVerifiedSnapshotHistory` ne met à jour l'ancre qu'après :
- lecture des manifests sous le verrou racine;
- validation de leur encodage canonique;
- vérification de chaque signature;
- vérification d'une chaîne complète et contiguë, depuis génération 1 sans parent jusqu'à la génération haute;
- vérification de l'identifiant et du parent de chaque snapshot.

Cela évite d'ancrer une liste d'identifiants arbitraires ou une chaîne tronquée. La mise à jour de l'ancre est faite avant de libérer le verrou partagé.

## 7. Ancre locale anti-régression

`SnapshotHistoryAnchor` implémente `PortableDataSnapshotHistoryRecorder` :
- HMAC-SHA-256 via Android Keystore;
- fichier sous `noBackupFilesDir/orion-trust/snapshot-history.v1`;
- format canonique versionné;
- comparaison MAC en temps constant;
- génération strictement croissante;
- historique précédent conservé comme préfixe;
- refus d'une ancre existante illisible, corrompue ou symbolique;
- écriture temporaire, fsync et déplacement atomique obligatoire;
- identité stable de l'ancre dérivée sans export de la clé HMAC.

Un défaut de validation du nombre de lignes du format d'ancre a été détecté pendant la revue statique et corrigé; un test instrumenté vérifie désormais le cycle lecture/écriture.

**Limite fondamentale :** Android Keystore ne fournit pas de compteur monotone matériel générique. Un MAC détecte l'édition et la falsification de l'ancre courante, mais ne peut pas prouver la fraîcheur après restauration simultanée d'un ancien état de fichiers et de ses métadonnées, compromission de l'appareil ou suppression coordonnée de l'état. Une garantie anti-rollback forte contre ces scénarios exige un compteur/service de confiance indépendant. Aucune garantie matérielle non fournie par Android n'est revendiquée.

## 8. Clé portable pour migration inter-appareils

Les clés Android Keystore sont volontairement non exportables et liées à l'appareil. Elles ne peuvent donc pas déchiffrer directement une archive sur un nouveau téléphone.

Un primitive partagé séparé a été ajouté :
`orion-core/.../PortableDataPassphraseKeyDerivation.kt`.

- PBKDF2-HMAC-SHA-256.
- Clé AES-256.
- Sel aléatoire de 16 à 64 octets.
- 600 000 itérations par défaut; politique acceptée 210 000 à 1 000 000.
- Phrase secrète de 12 à 1024 caractères.
- La phrase secrète n'est pas enregistrée par le primitive.
- Le sel et le nombre d'itérations doivent être conservés dans l'en-tête authentifié de l'archive et liés à l'AAD.
- L'application doit effacer le tableau de caractères de la phrase secrète après usage et ne jamais le journaliser.

Ce mécanisme permet à l'utilisateur de protéger une sauvegarde exportable avec une phrase secrète choisie, puis de la déchiffrer sur un autre appareil et de la rechiffrer avec la nouvelle clé Keystore locale. Il ne remplace pas le stockage local Keystore. Le format ZIP du point 4 n'utilise pas encore ce primitive : l'intégration du chiffrement d'archive reste un travail du point 4.

## 9. Tests ajoutés

### Tests JVM
`PortableDataPassphraseKeyDerivationTest` :
- dérivation déterministe avec même phrase secrète/sel;
- divergence si phrase ou sel change;
- rejet des phrases trop courtes, sels insuffisants et paramètres d'itération faibles.

`PortableDataSnapshotManifestSignatureStoreTest` :
- vérification de signatures historiques après rotation Ed25519;
- refus d'une chaîne tronquée ou incohérente;
- ancrage uniquement après vérification de toute la chaîne.

### Tests instrumentés Android
`AndroidPortableDataKeyManagerTest` couvre :
- AES non exportable et chiffrement/déchiffrement;
- Ed25519 non exportable et stable;
- AAD lié au bundle, au chemin et à la version;
- rotation AES avec conservation de l'ancien déchiffreur;
- refus de révoquer la clé active;
- absence de génération silencieuse d'une clé lors d'un déchiffrement;
- qualification/inventaire des clés;
- rotation et révocation explicite Ed25519;
- épinglage des clés publiques de pairs;
- détection d'altération du registre de confiance;
- lecture/écriture et refus de régression de l'ancre.

Tous les tests sont ajoutés au dépôt mais **n'ont pas été exécutés** à ce stade.

## 10. Limites restantes et dépendances

- Le ZIP v1 historique reste en clair; le nouveau format enveloppe chiffré du point 4 utilise PBKDF2 + AES-GCM avec une phrase secrète portable.
- Le flux SAF n'a pas encore d'écran de gestion des clés ni de confirmation UI pour les empreintes.
- La clé portable PBKDF2 est disponible, mais l'en-tête ZIP et l'intégration complète chiffrement/déchiffrement sont à terminer au point 4.
- Le pairing réseau, la distribution authentifiée des empreintes et la révocation entre appareils relèvent du point 12.
- La révocation AES exige une confirmation explicite et un audit complet du dépôt SQLite de mémoire Android; toute nouvelle famille de payloads Keystore devra être ajoutée à cet audit. Les archives ZIP chiffrées portables sont dérivées d'une phrase secrète et n'utilisent pas ces clés.
- Android Keystore peut être invalidé après reset, verrouillage, changement de sécurité ou défaillance matérielle; la récupération nécessite la sauvegarde protégée ou la phrase secrète portable, pas l'export de la clé locale.
- Le niveau TEE/StrongBox et la disponibilité Ed25519 dépendent du fabricant/ROM.

## 11. Validation et verdict

- Fichiers et documentation poussés sur la branche : **PASS**.
- Revue statique et corrections ciblées : **PASS (revue de source uniquement)**.
- Compilation CORE/JVM : **NOT RUN / BLOCKED**.
- Compilation Android : **NOT RUN**.
- Tests JUnit : **NOT RUN**.
- Tests instrumentés Android : **NOT RUN**.
- Vérification TEE/StrongBox, ROM Infinix X6725 et essais réels : **NOT TESTED**.
- Aucun APK n'a été compilé ou distribué.

**Verdict :** le point 5 a reçu une implémentation substantielle couvrant le fournisseur Keystore, les rotations, la révocation, le registre de confiance, l'ancre et la dérivation portable. Il n'est pas certifié tant que les compilations, tests et essais sur appareil ne sont pas passés.

## Tentatives CI antérieures

Le workflow JVM #157 (run 46261405729) et sa relance ont échoué avant la première étape (`steps: null`); les journaux n'étaient pas disponibles (BlobNotFound). Ces événements ne prouvent pas une erreur du code et ne valident pas non plus les nouveaux commits ultérieurs. Une nouvelle exécution de validation sera nécessaire dès que le runner GitHub sera de nouveau disponible.


## Évolution après la première rédaction — 29/11/2026

Le fournisseur a été renforcé depuis la première version de ce rapport :
- politique `requireHardwareBacked` en plus de `requireStrongBox`;
- révocation Ed25519 avec création/persistance du successeur avant suppression de l'alias actif;
- autorité donnée aux alias Keystore existants plutôt qu'aux seuls pointeurs SharedPreferences;
- registre des clés publiques de pairs MAC-protégé, canonique, limité et révocable;
- prise en charge de plusieurs clés publiques de confiance pour vérifier les signatures historiques après rotation;
- vérification complète de la chaîne signée et couverture de tous les manifests avant d'avancer l'ancre;
- chiffrement/déchiffrement avec AAD liée au bundle, chemin et génération de clé;
- refus de régénérer une clé manquante pendant le déchiffrement;
- clé portable PBKDF2-HMAC-SHA-256 avec encodage UTF-8 explicite et effacement des buffers intermédiaires;
- tests ajoutés pour rotation, StrongBox, registre de confiance, dérivation portable et signatures après rotation.

Une correction de revue a aussi ajusté le parseur de l'ancre locale : le nombre de lignes attendu inclut la ligne MAC et la terminaison vide canonique.

### Dernier essai CI observé
Sur le commit `b06d775cbd7028c774251d2feb0ef5b0a6e770bf`, le workflow JVM #217 (run `46263439775`) a échoué sans aucune étape (`steps: null`). La relance du job `141348070818` a reproduit le même état; les logs renvoient `BlobNotFound`. Les commits de durcissement postérieurs, jusqu'au HEAD actuel, n'ont pas de run CI observé. **Aucune compilation ni aucun test n'est donc déclaré PASS.**


### Nouvelle tentative CI sur le HEAD intermédiaire

Le workflow JVM #223 (run `46263702517`) a lui aussi échoué avant la première étape (`steps: null`). La relance du job `141348918256` a reproduit le même résultat et les journaux sont indisponibles (`BlobNotFound`). Ce run ne correspond pas aux derniers commits de documentation/PR et n'a jamais commencé une compilation. Les commits ultérieurs ne disposent pas d'un résultat CI observé.


### Dernier essai CI sur le HEAD `9387efbc3390b35de3395b6661cefb9a4194d71d`

Workflow JVM #226 (`46263834069`) : job `141349242850` échoué avant étapes (`steps: null`). Relance `141349337206` : même résultat; téléchargement des logs renvoie `BlobNotFound`. Il n'y a donc toujours aucun résultat de compilation ou de tests pour ce HEAD. La compilation Android et les tests instrumentés ne sont pas couverts par ce workflow JVM.


## Garde de révocation renforcée — 29/11/2026

La révocation d'une ancienne clé AES ne repose plus sur un simple booléen déclaratif. L'appel exige maintenant le dépôt Android chiffré; celui-ci déchiffre et valide l'ensemble des enregistrements puis, sous son verrou d'écriture, vérifie qu'aucune ligne SQLite ne référence la génération ciblée avant d'autoriser la suppression de l'alias. Les écritures/suppressions concurrentes sont exclues pendant cette vérification. Un test instrumenté vérifie qu'une génération encore référencée ne peut pas être révoquée, puis qu'elle le peut après retrait du dernier enregistrement.

Portée de l'audit : dépôt SQLite de mémoire universelle Android, seul consommateur Keystore AES de cette livraison. Les archives ZIP exportables utilisent PBKDF2 et une phrase secrète, pas les clés Keystore. Toute nouvelle catégorie de payload Keystore devra être ajoutée à l'audit avant d'être autorisée. Test ADDED / NOT RUN. Aucun compteur matériel monotone générique Android n'est revendiqué.


### Échange de clés de signature via l'écran Sauvegardes
L'écran expose la clé publique X.509 Base64 et l'empreinte SHA-256 locale sélectionnée, permet de saisir une clé de pair et son empreinte vérifiée hors bande, puis appelle le registre de confiance protégé par MAC. La clé jointe à une archive n'est jamais épinglée automatiquement. La vérification humaine du canal indépendant reste indispensable; l'interface ne prétend pas authentifier à elle seule l'identité de l'autre appareil.
