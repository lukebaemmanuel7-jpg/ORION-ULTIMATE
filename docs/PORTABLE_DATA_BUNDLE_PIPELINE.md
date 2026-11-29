# ORION — pipeline portable d'import/export de data/

Date : 29 novembre 2026  
Branche : `architecture/adaptive-multiplatform-core-v2`  
Statut : implémentation JVM ZIP + pont Android SAF ajouté; validation complète encore bloquée.

## 1. Export complet

`PortableDataZipBundleArchive.export` parcourt le dossier `data/`, accepte uniquement les fichiers réguliers des zones canoniques, refuse les liens symboliques et entrées spéciales, calcule tailles/SHA-256, produit un manifeste déterministe, signe les octets exacts du manifeste en Ed25519, puis écrit une archive ZIP. Chaque fichier est re-haché pendant l'écriture afin de détecter une modification concurrente entre l'inventaire et l'export. Le ZIP est écrit dans un fichier temporaire frère, relu pour vérifier son manifeste puis publié par renommage atomique obligatoire.

## 2. Import complet

`PortableDataZipBundleArchive.import` ouvre le ZIP en accès aléatoire, limite le nombre d'entrées, exige un manifeste unique, vérifie sa forme canonique et sa signature par une clé publique déjà approuvée. Aucun chemin de l'archive n'est extrait directement. Les flux sont transmis au coordinateur et au stockage transactionnel.

## 3. Import sélectif

`ImportOptions.selectedPaths` permet de restaurer une liste exacte de chemins canoniques. La signature de l'archive complète et l'ensemble du répertoire ZIP sont vérifiés avant filtrage. Le manifeste réduit est dérivé en mémoire après validation de la signature originale. Les fichiers non sélectionnés ne sont jamais publiés.

## 4. Archives ZIP réelles

Format v1 :
- `META-INF/orion-manifest.txt`
- `META-INF/orion-signature.txt`
- un payload par chemin de zone relatif (ex. `memory/profile.json`)

STORED/DEFLATED sont les seules méthodes acceptées. Les tailles compressées/décompressées, le ratio, les entrées, les chemins, les doublons, les tailles réelles et les empreintes sont contrôlés. Les flux réels sont revérifiés lors du staging. Aucun `extractAll` ni extraction directe n'est utilisé.

## 5. Intégrité et versions

Le manifeste conserve bundleId, date, chemins, tailles et SHA-256. Les octets du manifeste sont encodés canoniquement et signés. Les versions et snapshots locaux restent gérés par les stores de snapshots existants; un bundle ZIP est un artefact autonome et n'écrase pas l'historique des snapshots.

## 6. Authentification et confiance

L'import normal exige une signature Ed25519 et une clé publique de confiance fournie par l'appelant. Une clé jointe à l'archive ne devient jamais fiable par elle-même. Le mode sans signature n'est possible qu'avec `allowUnsignedLegacy=true`, explicitement choisi pour migration d'anciennes archives.

## 7. Chiffrement

Le primitive AES-256-GCM streaming `PortableDataBundleCrypto` authentifie le contexte AAD. Le format ZIP signé v1 reste en clair pour compatibilité. Un format enveloppe chiffré distinct `PortableDataEncryptedZipBundleArchive` protège maintenant le ZIP signé complet avec PBKDF2-HMAC-SHA256 et AES-256-GCM. La signature Ed25519 et le chiffrement sont donc deux contrôles séparés; utiliser l'enveloppe chiffrée pour les données sensibles.

## 8. Transactions et rollback

L'import passe par `PortableDataImportCoordinator` et `PortableDataFileSystemStore` : prévalidation, staging privé, vérification des octets staged, journal PREPARED, backups des fichiers remplacés, publication, marqueur COMMITTED et reprise/rollback au prochain démarrage. Le conflit par défaut est REJECT_EXISTING; KEEP_EXISTING et REPLACE_EXISTING sont des choix explicites. Le verrou racine sérialise les sessions coopérantes. Les garanties de durabilité des répertoires restent dépendantes du système de fichiers.

## 9. Conflits et préservation

Les politiques de conflit sont appliquées à l'ensemble avant publication. Les données existantes sont conservées par défaut. REPLACE_EXISTING n'est jamais implicite. Les chemins non canoniques, liens symboliques et destinations non régulières sont refusés. Un état de récupération ambigu bloque les nouvelles écritures au lieu de supprimer des artefacts.

## 10. Android Storage Access Framework

`PortableDataSafBundleAccess` accepte les URI SAF en flux. L'import copie l'archive vers un cache privé borné, fsync, l'importe via le lecteur ZIP puis supprime le cache. L'export prépare d'abord une archive locale vérifiée avant de la copier vers le document choisi. Aucun accès global au stockage ni permission de stockage historique n'est requis. Un DocumentProvider peut interrompre une écriture; l'export SAF vers le document n'est donc pas atomique, mais la source `data/` reste intacte. Les intents de sélection sont fournis; leur raccordement à l'écran ORION reste à faire.

## 11. Tests et intégration

Tests JUnit ajoutés pour export/import signé, restauration sélective et refus d'une archive non signée. Les tests antérieurs couvrent manifestes, signatures, chiffrement primitif, quotas, vérification de flux, stockage transactionnel et reprise.

## Limites explicites

- Les tests JUnit/Gradle ne sont pas exécutés dans cette itération.
- Aucun build Android/NDK ni test SAF instrumenté n'a été exécuté.
- Aucun test sur Infinix X6725.
- `java.util.zip.ZipEntry` n'expose pas les attributs Unix externes : l'adaptateur JVM ne peut pas identifier toutes les représentations de liens symboliques dans le répertoire central. Il n'extrait jamais les chemins, mais un parseur ZIP exposant ces attributs est requis avant de traiter des archives hostiles provenant de sources inconnues.
- Le ZIP v1 historique reste en clair; l'export chiffré utilise l'enveloppe v2 dédiée. Les archives v1 ne doivent pas contenir de données sensibles.
- Le pont SAF et les commandes d'import/export chiffré sont maintenant présents dans l'écran Sauvegardes. L'écran affiche la clé publique locale et son empreinte, permet l'épinglage explicite d'une clé de pair après comparaison indépendante du SHA-256, puis permet l'import chiffré en utilisant cette identité approuvée.
- La migration de l'emplacement historique privé `filesDir/data/` vers un répertoire portable externe sélectionnable n'est pas faite ici; l'export prend un `dataRoot` explicite et l'import Android actuel cible le stockage privé ORION.
- Pas de synchronisation réseau ni de transfert entre appareils dans ce point.

**Verdict :** les 11 axes sont traités dans le code, les contrats existants ou les limites documentées. Le pipeline ZIP signé/chiffré et le pont SAF UI sont ajoutés; ce point n'est pas certifié tant que compilation, tests et essais appareils ne passent pas.

## Tentative de validation CI — HEAD f8dea440

Le workflow JVM #145 (run 46260534753) a été déclenché sur le HEAD de cette itération. Le job `Compile and test shared Kotlin/JVM core` a échoué; une relance du job a également échoué immédiatement. Dans les deux tentatives, GitHub ne fournit aucune étape (`steps: null`), aucun log exploitable (BlobNotFound). Il n'est donc pas possible d'affirmer que la compilation Kotlin ou JUnit a commencé. **Compilation/JUnit : BLOCKED / NOT RUN**, et non échec de test démontré.


## Format chiffré complémentaire — 29/11/2026

Un format enveloppe distinct, `PortableDataEncryptedZipBundleArchive`, est maintenant ajouté au-dessus du ZIP signé v1. Il utilise un sel aléatoire de 16 octets, PBKDF2-HMAC-SHA256 (600 000 itérations par défaut) et AES-256-GCM. Le header complet est authentifié en AAD. Le ZIP intérieur reste signé Ed25519; le déchiffrement se fait exclusivement vers un fichier temporaire privé, puis la signature du ZIP est vérifiée avant publication transactionnelle. Une mauvaise phrase secrète ou un tag GCM invalide est rejeté sans publication.

Le pont SAF Android expose l'import/export chiffré; l'écran Sauvegardes présente maintenant les commandes et efface la copie de la phrase secrète après l'opération. L'import depuis l'écran accepte la clé locale de l'appareil; un import inter-appareils peut utiliser le nouvel overload SAF avec l'identifiant d'une clé publique pair préalablement épinglée hors bande. La gestion UI de l'épinglage des pairs reste à faire. Le ZIP signé v1 en clair demeure pris en charge pour compatibilité et ne doit pas être utilisé pour exporter des données sensibles.

Tests source du nouvel enveloppe : 2 tests ADDED / NOT RUN (confidentialité/round-trip et mauvais mot de passe sans publication). SAF/UI Android NOT TESTED.
