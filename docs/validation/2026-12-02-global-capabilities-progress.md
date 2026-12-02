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

## Tests ajoutés

- Migration des journaux mémoire, connaissances et historique vers des fichiers chiffrés ; vérification de la suppression des anciens fichiers en clair après migration.
- Vérification qu'un échec de déchiffrement n'est pas silencieusement converti en données vides.
- Écriture chiffrée de nouvelles mémoires, connaissances et conversations.
- Extraction DOCX et ordre des diapositives PPTX.
- Les tests JUnit sont écrits mais non exécutés dans cet environnement.

## Limites / sécurité

- Le chiffrement Android Keystore n'a pas encore été validé sur appareil réel.
- Les sauvegardes exportées restent protégées par leur propre chiffrement à phrase secrète ; ne pas copier les fichiers `.enc` Keystore vers un autre appareil en espérant les déchiffrer.
- Les anciens fichiers ne sont migrés qu'au premier accès correspondant. Une vérification de migration complète des trois catégories au démarrage reste à ajouter.
- Ce lot ne constitue pas encore l'achèvement des autres sept domaines du chantier.

## Statut vérifiable

- Code écrit et commité sur la branche dédiée : PASS.
- Tests ajoutés : PASS.
- Exécution JUnit / compilation Android : NOT RUN.
- Essai sur Infinix X6725 : NOT TESTED.
- Fusion dans `main` : NOT MERGED.
