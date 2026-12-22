# ORION ULTIMATE — état de développement 0.4.0

Date : 6 novembre 2026

## Changements dans cette étape
1. Ajout d'un accès recherche web qui ouvre le navigateur Android avec la requête encodée.
2. Ajout de l'import de documents texte dans le stockage privé de l'application, avec plafond de 5 Mo et noms de fichiers nettoyés.
3. Ajout de la consultation, recherche plein texte, et suppression des documents importés.
4. Ajout de rappels ponctuels locaux via AlarmManager `setAndAllowWhileIdle`, notifications et annulation.
5. Ajout d'un diagnostic local en lecture seule.
6. Ajout d'un réglage de lecture vocale automatique.
7. Ajout du contexte documentaire au prompt du GGUF lorsqu'il est chargé.
8. Correction de la suppression d'historique pour effacer également les entrées chiffrées SQLite.
9. Ajout d'une suppression distincte des souvenirs personnels avec confirmation.
10. Version applicative portée à 0.4.0 (versionCode 5).

## Contrôles effectués
- Patch antérieur appliqué sans conflit à la référence consolidée.
- Suite Python historique : 33 tests réussis et 4 sous-tests réussis.
- XML Android : parsing réussi.
- Workflow GitHub Actions YAML : parsing réussi.

## Contrôles non effectués
- Aucune compilation Gradle/Android/NDK dans cet environnement.
- Aucune compilation JNI réelle contre llama.cpp b5600.
- Aucun APK créé.
- Aucun GGUF chargé ou testé.
- Aucun test sur l'Infinix X6725 / Android 15.
- Pas de validation des notifications, du microphone ou des alarmes sur le téléphone.

## Points de sécurité
- Les fichiers importés sont dans le stockage privé de l'application et les fichiers texte sont limités à 5 Mo.
- Les rappels sont non exacts et ne demandent pas la permission spéciale des alarmes exactes.
- La recherche web quitte l'application vers le navigateur externe; ORION ne récupère pas le contenu des pages.
- Les documents PDF/DOCX et les fichiers binaires ne sont pas interprétés.
- Les actions système et le contrôle d'appareils externes ne sont pas activés.

## Suite prioritaire
1. Compiler le projet Android complet avec le workflow Actions et corriger chaque erreur réelle.
2. Vérifier l'API JNI llama.cpp b5600 et la gestion mémoire sur appareil.
3. Adapter le service vocal pour partager un état de modèle sûr ou éviter les appels natifs non chargés.
4. Tester les rappels, permissions Android 13+, microphone et service foreground sous Android 15.
5. Intégrer extraction PDF/DOCX, recherche web intégrée avec sources et gestion de tâches plus complète.

## Correctif complémentaire 0.4.1 — partage du moteur GGUF

- L'interface et le service vocal utilisent maintenant une instance JNI partagée.
- Un verrou commun sérialise chargement, génération et déchargement, y compris entre threads distincts.
- Le service vocal vérifie et charge automatiquement le GGUF importé avant une génération, au lieu de supposer qu'un modèle est déjà chargé dans sa propre instance.
- Le chemin, la taille et la date de modification du fichier sont suivis pour éviter un rechargement inutile et détecter un remplacement.
- Si aucun modèle n'est importé ou si le chargement échoue, ORION conserve son moteur local de secours.

Limite : le correctif est vérifié statiquement et par les tests Python de référence, mais nécessite encore une compilation Android/NDK et un essai réel sur appareil pour valider JNI, consommation mémoire et reconnaissance vocale.

## Développement 0.4.2 — extraction PDF et DOCX

- L'import accepte maintenant TXT, MD, CSV, HTML, PDF et DOCX.
- Les PDF sont extraits localement avec PDFBox Android; les DOCX sont lus depuis `word/document.xml` sans décompression sur disque.
- Les contenus extraits sont conservés en texte dans le stockage privé ORION et deviennent consultables et recherchables comme les autres documents.
- Limites défensives : fichier source de 10 Mo maximum, 100 pages PDF maximum, texte extrait limité à 1 million de caractères, entrée XML DOCX de 5 Mo et décompression cumulée DOCX de 15 Mo.
- Les PDF chiffrés et documents sans texte exploitable sont refusés avec un message explicite. L'OCR des PDF scannés n'est pas inclus.
- Dépendance ajoutée : `com.tom-roush:pdfbox-android:2.0.27.0`.

### Validation 0.4.2
- Vérification statique des appels d'import et des limites de taille effectuée.
- Compilation Android/Gradle, résolution de la dépendance PDFBox et essais réels sur PDF/DOCX restent à effectuer dans Android CI puis sur appareil.

## Évolution 0.4.3 — OCR local
- Ajout d'un OCR local embarqué (ML Kit Text Recognition Latin) comme solution de repli pour les PDF scannés sans couche texte.
- Le rendu PDF utilise PdfRenderer ; traitement limité aux 10 premières pages, 100 pages maximum au total et 10 Mo maximum par fichier.
- Interface d'import mise à jour pour afficher les formats et limites actuels.
- Compilation Android, résolution des dépendances et test sur appareil restent requis avant validation de livraison.
