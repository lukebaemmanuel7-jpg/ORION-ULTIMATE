# Journal de développement — documents Office et OCR Android

Date : 2026-12-04  
Branche : `integration/master-agent-orion-20261204`

## OOXML

Ajout de `OrionOfficeDocumentParser` :
- DOCX : extraction des paragraphes et textes de runs ;
- PPTX : extraction des paragraphes des diapositives, dans l'ordre numérique ;
- XLSX : extraction des cellules, chaînes partagées et chaînes inline ;
- archive ZIP bornée : 10 Mio compressés, 2 Mio décompressés, 512 entrées, 1 Mio par entrée ;
- rejet des chemins ZIP suspects, entrées dupliquées, archives trop volumineuses et XML avec DTD/entités externes ;
- aucune macro, formule, relation externe ou objet incorporé n'est exécuté.

Tests JVM ajoutés pour les trois formats, l'ordre des diapositives, les valeurs de cellules, les entités XML externes, le traversal ZIP et les limites d'archive.

Limites OOXML : les formules ne sont pas calculées ; seules les valeurs mises en cache sont lues. Les objets, graphiques, commentaires, notes et médias incorporés ne sont pas analysés.

## OCR PDF et images

Ajout de `AndroidDocumentOcr` basé sur ML Kit Text Recognition :
- PDF local rendu page par page via `PdfRenderer`, puis OCR ;
- images JPEG/PNG/WebP décodées avec échantillonnage et OCR ;
- limite PDF de 20 pages, dimension de rendu 1800 px, taille d'entrée 10 Mio et sortie OCR bornée ;
- traitement dans l'exécuteur d'arrière-plan existant ;
- aucun upload d'image ou de document vers un service distant par cette fonctionnalité.

Le flux d'import Android enregistre le texte extrait dans le dépôt de connaissances chiffré. La sélection de fichiers prend maintenant en charge TXT/Markdown/CSV/JSON/XML, DOCX, XLSX, PPTX, PDF et images JPEG/PNG/WebP.

Tests instrumentés ajoutés pour OCR image et PDF généré localement.

## Limites

- L'OCR extrait du texte ; il ne fournit pas une compréhension sémantique complète des images, ni une reconnaissance d'objets ou une analyse de scènes.
- Les PDF sont rendus et OCRisés ; aucune extraction native de texte PDF n'est encore intégrée.
- Les tests instrumentés Android ne sont pas encore confirmés sur émulateur ni sur l'Infinix réel.
- La CI la plus récente est en attente : elle doit compiler le parser, télécharger ML Kit, assembler les APK Debug/AndroidTest et exécuter les tests Keystore/OCR sur émulateur API 35.

## Fichiers

- `android-app/app/src/main/java/com/orion/assistant/core/OrionOfficeDocumentParser.kt`
- `android-app/app/src/test/java/com/orion/assistant/core/OrionOfficeDocumentParserTest.kt`
- `android-app/app/src/main/java/com/orion/assistant/AndroidDocumentOcr.kt`
- `android-app/app/src/main/java/com/orion/assistant/MainActivity.kt`
- `android-app/app/src/androidTest/java/com/orion/assistant/AndroidEncryptedOrionDataRepositoryTest.kt`
- `android-app/app/build.gradle.kts`
- `.github/workflows/orion-validation.yml`
