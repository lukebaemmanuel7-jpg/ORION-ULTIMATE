# ORION — chantier global de capacités (2026-12-02)

## État de la branche

- Base de travail : `main` au commit de fusion `479a266ffb9b9db2268d3fb345938f6ca615bddd`.
- Branche dédiée : `integration/orion-all-capabilities-20261202`.
- Les modifications ci-dessous sont commitées sur cette branche, pas directement sur `main`.

## Réalisation effectuée — DATA chiffré

- Ajout de l'interface portable `OrionDataCipher` dans le CORE DATA.
- `OrionFileDataStore` accepte désormais un chiffreur fourni par la plateforme.
- Android raccorde le magasin DATA à `AndroidKeystoreOrionDataCipher`, fondé sur AES-256-GCM et une clé non exportable Android Keystore.
- Mémoires fichier, connaissances et historique utilisent des fichiers `.enc` chiffrés.
- Migration des anciens fichiers TSV : l'écriture chiffrée et synchronisée est effectuée avant suppression du fichier en clair.
- Les fichiers chiffrés existants ont priorité. Une erreur d'authentification/déchiffrement ne provoque pas de repli silencieux vers une base vide ou en clair.
- Les sauvegardes portables doivent continuer à passer par l'archive chiffrée à phrase secrète : la clé Keystore n'est pas exportable.

## Fichiers modifiés ou ajoutés

- `android-app/app/src/main/java/com/orion/assistant/core/OrionFileDataRepository.kt`
- `android-app/app/src/main/java/com/orion/assistant/AndroidKeystoreOrionDataCipher.kt` (nouveau)
- `android-app/app/src/main/java/com/orion/assistant/MainActivity.kt`
- `android-app/app/src/test/java/com/orion/assistant/core/OrionFileDataRepositoryTest.kt`
- `orion-core/src/main/kotlin/com/orion/assistant/core/OrionOfficeDocumentExtractor.kt` (nouveau)
- `orion-core/src/test/kotlin/com/orion/assistant/core/OrionOfficeDocumentExtractorTest.kt` (nouveau)

## Documents — première extension réalisée

- Ajout de `OrionOfficeDocumentExtractor` pour DOCX, XLSX et PPTX.
- Extraction XML en lecture seule, sans exécution de macros ni résolution de liens externes.
- Limites sur la taille de l'archive, le volume décompressé et le nombre d'entrées ; rejet des chemins traversant la racine.
- Raccordement au sélecteur de documents Android et import dans la base de connaissances chiffrée.
- Le PDF/OCR reste à intégrer ; les formats Office anciens binaires ne sont pas pris en charge.

## Vérification des preuves — raccordement CORE réalisé

- `OrionCore.assessEvidence(...)` expose désormais le vérificateur déterministe existant aux composants du CORE.
- Les réponses du CORE exposent un résumé de couverture des références : nombre de sources et nombre d'hôtes éditeurs distincts.
- Le système indique explicitement qu'une couverture de sources n'est pas un verdict sur une affirmation.
- Aucun verdict de soutien/opposition n'est fabriqué à partir du titre, du résumé ou d'une simple proximité lexicale : une extraction de claims traçables reste nécessaire avant une évaluation automatique.
- Test ajouté pour vérifier que des références Web seules n'activent pas un verdict, et qu'un claim explicitement fourni et sourcé peut être évalué.

## Documents — renforcement XLSX et archive

- Test XLSX ajouté pour les chaînes partagées, les chaînes inline et les valeurs numériques.
- Validation des noms d'entrées ZIP renforcée contre les séparateurs Windows, les chemins absolus de type lecteur, les caractères NUL et les segments traversant la racine.
- Test ajouté pour le rejet des chemins de traversée avec antislash.
- Les tests restent écrits mais non exécutés.

## Interface — cohérence des capacités visibles

- La fiche Recherche décrit désormais les trois fournisseurs réellement raccordés (Wikipédia FR, DuckDuckGo Instant Answer et Bing RSS), avec déduplication, classement et cache.
- La fiche Import document annonce les formats TXT/Markdown/CSV/JSON/XML et DOCX/XLSX/PPTX effectivement acceptés par le flux d'import.

## Tests ajoutés

- Migration des journaux mémoire, connaissances et historique vers des fichiers chiffrés ; vérification de la suppression des anciens fichiers en clair après migration.
- Vérification qu'un échec de déchiffrement n'est pas silencieusement converti en données vides.
- Écriture chiffrée de nouvelles mémoires, connaissances et conversations.
- Extraction DOCX, ordre des diapositives PPTX, valeurs XLSX et rejet d'un chemin ZIP de traversée.\n- Couverture des références et absence de verdict automatique sans claims extraits.
- Les tests JUnit sont écrits mais non exécutés dans cet environnement.

## Limites / sécurité

- Le chiffrement Android Keystore n'a pas encore été validé sur appareil réel.
- Les sauvegardes exportées restent protégées par leur propre chiffrement à phrase secrète ; ne pas copier les fichiers `.enc` Keystore vers un autre appareil en espérant les déchiffrer.
- Les anciens fichiers ne sont migrés qu'au premier accès correspondant. Une vérification de migration complète des trois catégories au démarrage reste à ajouter.
- La vérification de claims est raccordée comme port CORE, mais l'extraction automatique de claims à partir des pages Web n'est pas implémentée.\n- Ce lot ne constitue pas encore l'achèvement des autres domaines du chantier.

## Intégration continue

- Le workflow GitHub Actions « ORION — tests JVM et compilation Android » a été déclenché après les modifications de code.
- Exécution : `46814948720` — état observé : `pending` (aucun job n'était encore disponible lors du dernier contrôle).
- Aucun résultat de compilation ou de test n'est donc revendiqué à ce stade.

## Statut vérifiable

- Code écrit et commité sur la branche dédiée : PASS.
- Tests ajoutés : PASS.
- Exécution JUnit / compilation Android : NOT RUN.
- Essai sur Infinix X6725 : NOT TESTED.
- Fusion dans `main` : NOT MERGED.


## Diagnostic CI — échec identifié

- L'exécution GitHub Actions `46814948720` s'est terminée en échec pendant `Run all JVM unit tests`; les étapes APK ont été ignorées.
- Les erreurs Kotlin observées incluent les propriétés XML `ACCESS_EXTERNAL_DTD/SCHEMA` non résolues sur la cible Android, des références `PortableDataStagingStore/Session/Payload/ConflictPolicy/PathPolicy` absentes de l'arbre compilé, ainsi qu'un appel `takeLast` non résolu dans `OrionFileDataRepository.kt`.
- Correction ciblée dans ce commit : remplacement des constantes XML non disponibles par leurs identifiants de propriétés JAXP sous forme de chaînes. La désactivation des DTD et entités externes reste activée.
- Correction d'un message d'erreur d'import documentaire qui annonçait 256 Kio alors que la limite configurée est 8 Mio.
- Les autres erreurs CI sont encore ouvertes ; aucun build vert n'est revendiqué.


## Corrections compilation — étape suivante

- Ajout de `PortableDataStagingContracts.kt` : contrats de staging, payload, politique de conflit et validation canonique des chemins DATA. Catégories autorisées : mémoire, connaissances, conversations, documents, dictionnaires, modèles et recherches.
- Les chemins absolus, traversées `..`, séparateurs alternatifs, caractères de contrôle et catégories inconnues sont rejetés.
- Remplacement des appels `takeLast` dans le dépôt DATA par une sélection via `drop` et calcul de taille, pour contourner l'erreur de résolution observée dans le workflow précédent.
- Ces corrections sont commitées mais pas encore validées par une nouvelle exécution CI. La politique des tailles par catégorie doit être confirmée par les tests de l'importeur.


## Tests de politique DATA portable

- Ajout de tests unitaires pour catégories autorisées, chemins canonisés, traversal, chemins absolus, séparateurs alternatifs, caractères de contrôle et quotas par catégorie.
- Dernier workflow observé pour la correction de l'historique : `46815559799`, encore en attente au moment de la vérification. Il précède le commit des tests de politique ; aucun résultat vert n'est disponible.
- Dernier commit de code/tests avant ce rapport : `69483bfefe3d510ad0eac87802bd70ef40b44fc5`.
- Validation locale, compilation Android et test sur appareil : non exécutés dans cet environnement.


## Correctif supplémentaire après lecture des logs CI

- Le journal du workflow `46815338867` confirme que les erreurs `PortableDataStagingStore`, `PortableDataStagingSession`, `PortableDataPayload`, `PortableDataPath` et `PortableDataConflictPolicy` provenaient de contrats absents ; les contrats et la politique de chemins sont maintenant présents dans `orion-core`.
- Le journal signalait aussi `takeLast` dans le chargement de l'historique. Le flux de lignes est désormais matérialisé en liste avant application de la rétention, ce qui évite d'utiliser une opération de collection non disponible sur la séquence.
- Le run `46815559799` encore en cours cible le commit antérieur à ces deux derniers correctifs ; il ne valide donc pas le HEAD actuel.
- Commit actuel de code avant ce rapport : `f78b09f9a54f45dffbd2df1238a984e5f6e4a6c2`.
- Validation CI sur ce commit, compilation APK et test sur appareil : en attente / non réalisés.


## Correctif Kotlin — échappement du séparateur Windows

- Le workflow `46815690955` a révélé une erreur de syntaxe précise dans `PortableDataStagingContracts.kt:60` : échappement invalide du caractère antislash.
- Correction appliquée : le contrôle du séparateur alternatif utilise maintenant un littéral caractère Kotlin valide (`'\\'`), en plus du rejet des chemins UNC.
- Vérification locale isolée : compilation Kotlin 1.9 du contrat de staging et de la politique de chemins réussie. Ce contrôle isolé ne remplace pas la compilation Gradle du dépôt.
- Commit du correctif : `fe204017791fdd30288382a887315f3aeb867beb`.
- Le dernier workflow disponible reste celui du commit précédent ; aucun résultat CI n'est encore associé à ce HEAD. Compilation Android complète et tests d'intégration toujours non confirmés.


## Durcissement de la restauration chiffrée DATA

- `OrionDataBackupManager` valide maintenant les catégories DATA autorisées (`memory`, `knowledge`, `conversations`, `documents`, `dictionaries`, `models`, `research`), les segments ambigus, les caractères de contrôle, les deux-points et les suffixes point/espace.
- Avant publication, le restaurateur vérifie les composants du chemin avec `NOFOLLOW_LINKS`, refuse les liens symboliques et crée les répertoires parents un à un sans suivre de lien.
- Ajout de tests : rejet d'une archive chiffrée contenant une catégorie inconnue et rejet d'un dossier DATA contenant un lien symbolique dans le chemin de destination.
- Commits : `778c57ebb06fd5c114b199355533247a19ea494c`, `4fc61803c57fb4726edbdf332b0244fe6a73998c`, `d5780f0ac238b880343bbd780bf935a5434999c6`.
- Le workflow `46816603074` a été créé pour le commit `d5780f0...` et était en attente au dernier contrôle. Les tests et la compilation complète restent donc non confirmés.
- Limite connue non résolue : le format actuel du backup est bufferisé en mémoire et plafonné à 64 Mio ; il ne peut pas sauvegarder/restaurer les gros modèles GGUF d'ORION (ex. modèle local d'environ 485 Mio). Une version streaming et une stratégie dédiée aux modèles restent nécessaires avant de qualifier la sauvegarde DATA de complète.


## CI — correction d'une erreur de compilation des tests

- Le workflow `46816603074` sur `d5780f0...` a échoué dans `compileDebugUnitTestKotlin` : `OrionFileDataRepositoryTest.kt:124` appelait `reversedArray()` sur une `List<Byte>`.
- Correction du fixture de chiffrement de test : conversion explicite en `ByteArray` avant inversion, et correction du décodage XOR afin que le test exerce un véritable aller-retour réversible.
- Commit correctif : `d2f8aeb99c1bf3609214af4ac6ff75ffc2b019b3`.
- Aucun résultat CI ne valide encore ce correctif au moment de la rédaction.
- La sauvegarde reste actuellement bufferisée en mémoire et ne couvre pas les gros fichiers modèles. Le passage au streaming est différé jusqu'à l'ajout d'un format d'enveloppe versionné et de tests d'authentification en flux ; ne pas présenter la sauvegarde comme compatible GGUF avant cette validation.


## CI — correction de trois tests unitaires

- Le workflow `46816943871` a terminé en échec après compilation Kotlin réussie : 63 tests exécutés, 3 échecs.
- `OrionCoreConversationBoundsTest` : les attentes du test ne correspondaient pas à la politique réelle de conservation des messages les plus récents et de budget global ; attentes corrigées pour vérifier 5 caractères au total.
- `OrionIntelligenceTest` : le moteur de mémoire ne reconnaissait pas des états opposés usuels (`enabled/disabled`, `active/inactive`, `on/off`, etc.). Détection étendue avec une liste explicite de paires contradictoires.
- `OrionOfficeDocumentExtractorTest` : les espaces de noms XML de la fixture PPTX utilisaient des URI relatives invalides ; remplacés par les URI OOXML absolues officielles. L'ordre des diapositives est aussi vérifié sans accepter un index absent.
- Commits des correctifs : `f3db61832aed036fbf9aebc274e4028ac5c7e406`, `d9310f79b836976afb0db6f2bf6cb179a6807aff`, `d9714c18aafaf388cea8140f8bb633046e60ab1d`.
- Un nouveau workflow doit encore valider ces modifications. Aucun APK récent n'est validé par ce run en échec.
- Le streaming des sauvegardes reste la prochaine évolution DATA, après stabilisation de cette suite de tests ; le format actuel reste limité et bufferisé.


## Sauvegardes DATA — streaming ORIONBK2

- Ajout d'un chiffrement/déchiffrement AES-256-GCM en flux, blocs de 32 KiB, PBKDF2-HMAC-SHA256 à 210 000 itérations, sel 16 octets, nonce 12 octets et authentification du header.
- Nouveau format streaming `ORIONBK2`. Le déchiffreur accepte également l'ancien format `ORIONBK1` en flux ; les API ByteArray historiques restent présentes.
- Export : création ZIP sur fichier temporaire, puis chiffrement en flux vers fichier temporaire avant publication atomique.
- Import : déchiffrement vers un ZIP temporaire privé ; le ZIP n'est parcouru qu'après validation du tag GCM. Toute erreur entraîne la suppression de la transaction temporaire.
- Quotas : 64 MiB par entrée standard, 4 GiB par entrée de modèles, 8 GiB de données décompressées au total, 4 096 entrées maximum. Traitement des contenus par blocs de 32 KiB ; aucun modèle complet n'est chargé en mémoire.
- Durcissement : restauration rollback vérifie à nouveau les composants de répertoire et les liens symboliques avant de remettre en place une sauvegarde.
- Tests ajoutés : aller-retour d'un modèle GGUF simulé de 70 MiB (au-delà de l'ancien plafond d'enveloppe), corruption du tag GCM sans publication de fichiers.
- Commits : `3b9ed7b30cb9a19c6e63ad4f6fb8acb450df7f96` (cipher), `86c5f48c58c08fc85e46d9265c22ec78baef21d0` (gestionnaire), `bc911e3602ba6674d287e3ec54c48188d9f1034c` (tests).
- Limite : le plafond global de 8 GiB est un plafond logique ; l'espace disque disponible doit encore être contrôlé avant export/import. Les tests Android/CI doivent confirmer la compatibilité effective des fournisseurs AES-GCM sur les runtimes visés.

## Contrôle CI après ajout des tests de sauvegarde streaming — 2026-12-02

- Le workflow `46817513458` s'est terminé en échec sur le commit `bc911e3602ba6674d287e3ec54c48188d9f1034c`.
- Le job a compilé le Kotlin Android et les tests JVM ; 65 tests ont été exécutés. L'unique échec signalé est `OrionOfficeDocumentExtractorTest > extractsPowerPointSlideTextInSlideOrder` (assertion ligne 30). La tâche APK a été ignorée à cause de cet échec.
- Ce run cible le commit `bc911e3`, antérieur au correctif de fixture PPTX `d9310f79b836976afb0db6f2bf6cb179a6807aff` et au correctif mémoire `d9714c18aafaf388cea8140f8bb633046e60ab1d). Il ne permet donc pas de conclure sur le HEAD actuel.
- Le test PPTX actuel utilise les URI de namespaces OOXML absolues et vérifie l'ordre numérique des diapositives. Une nouvelle exécution CI sur le HEAD actuel est nécessaire pour valider ce correctif et les tests de sauvegarde streaming.
- Aucune APK n'a été produite par le run en échec ; validation Android/infinix toujours non réalisée.

## Déclenchement de validation sur la documentation technique

- Le workflow `.github/workflows/orion-validation.yml` surveille désormais aussi `docs/validation/**`. Cela permet qu'une mise à jour du rapport de validation déclenche les tests JVM et la compilation Android, au lieu de laisser le rapport diverger du dernier état testé.
- Commit workflow : `5325bb4a0febaf016851ccd21d05990d67d2df7d`.
- Le dernier run observé reste `46817513458`, en échec sur l'ancien SHA `bc911e3`. Aucun run PASS sur le HEAD `5325bb4` n'est encore confirmé au moment de cette mise à jour.
- Le HEAD de la branche dédiée est distinct de `main` ; `main` reste au commit `479a266ffb9b9db2268d3fb345938f6ca615bddd`.

## Correctif PPTX/XLSX après analyse du run 46818128004

- Le run `46818128004` a compilé le code Android et les tests, puis exécuté 65 tests : 64 réussis, 1 échec. La seule défaillance restait l'ordre PPTX.
- Cause précise trouvée dans le tri : `substringAfter("slide")` capturait le premier segment `slide` dans le dossier `slides`, et non le nom de fichier `slideN.xml`. Les numéros devenaient donc non interprétables et l'ordre ZIP d'origine était conservé.
- Correction dans `OrionOfficeDocumentExtractor.numericPart` : extraction explicite du numéro final du nom de fichier par préfixe et suffixe XML. Le tri est appliqué aux diapositives PPTX et aux feuilles XLSX, afin d'éviter le même défaut dans les classeurs.
- Commits correctifs : `f1b5b19553f99ca4ec9845ea17e38825c929f5e7` puis `3f8f10ffda63b8769b0e1e809d332323108a4178` (ajustement du motif regex).
- La nouvelle validation doit encore confirmer les 65 tests et lancer ensuite l'assemblage APK. Aucun PASS n'est revendiqué avant ce résultat.


## Reprise simultanée — cohérence des quotas DATA (2026-12-02)

- Réaudit effectué avant modification : HEAD initial `dbfa6785809c4ddf86bf425516cd6c65571ac1c1`, `main` à `479a266ffb9b9db2268d3fb345938f6ca615bddd`, branche de travail en avance de 142 commits et 0 en retard.
- Le staging DATA définissait déjà des quotas distincts par catégorie (mémoire 8 Mio, connaissances 16 Mio, conversations 16 Mio, documents 32 Mio, dictionnaires 16 Mio, modèles 4 Gio, recherche 16 Mio), mais le gestionnaire de sauvegarde acceptait 64 Mio pour toutes les catégories non-modèles. Cette divergence permettait d'exporter/importer des archives qu'un parcours de staging DATA pouvait ensuite refuser.
- Correction : `OrionDataBackupManager.maxEntryBytes` applique maintenant les mêmes plafonds par catégorie que `PortableDataArea`. Les catégories inconnues sont refusées explicitement.
- Test de régression ajouté : un fichier mémoire de 8 Mio + 1 octet est refusé par l'export avant publication de l'archive.
- Fichiers modifiés :
  - `android-app/app/src/main/java/com/orion/assistant/core/OrionDataBackupManager.kt`
  - `android-app/app/src/test/java/com/orion/assistant/core/OrionDataBackupManagerTest.kt`
- Commits :
  - `aa40e1173b786ddd47e9ac327d7cfa41dff81095` — alignement des quotas de sauvegarde.
  - `65a9ef0a282a5d149edcc20cbfb01a6693343663` — test de quota par catégorie.
- Validation CI du commit de test : run `46888113191`, déclenché et en attente lors de la rédaction de cette mise à jour. Aucun résultat de test/build n'est revendiqué tant que ce run n'est pas terminé.
- Tests sur Infinix X6725 : NOT TESTED. `main` reste intacte ; aucune fusion.
