# ORION — reprise d'intégration des fondations (2026-12-02)

## État vérifié avant modification
- Branche de travail créée depuis `b688f9bb4ed8733c7fbad4ddd1c7e2ddeaabcdb3` :
  `integration/orion-completion-foundations-20261202`.
- `main` vérifiée : `d5bae466f3e79552ff897716027e38326d1d59ac`.
- Constat important : le dépôt ne déclare que `:android-app:app` dans `settings.gradle.kts`.
  Le répertoire `orion-core/src/main/kotlin` contenait donc des sources Kotlin mais
  n'était ni un module Gradle ni un source set de l'application Android. Les classes
  d'intelligence mémoire et de vérification des preuves étaient présentes dans Git,
  mais leur compilation dans l'APK n'était pas établie.

## Modification réellement effectuée
- `android-app/app/build.gradle.kts` : ajout du répertoire
  `../../orion-core/src/main/kotlin` au source set Android `main`, et de
  `../../orion-core/src/test/kotlin` au source set `test`.
- Cela raccorde les sources CORE partagées au projet Android existant sans créer
  une seconde configuration Android/Gradle concurrente.
- Commit : `dde75314db31ab4bf759a0caff5700f56033c1b9`.

## Validation
- PASS : état de branche et SHA de `main` vérifiés avant l'édition.
- PASS : mise à jour du fichier Gradle confirmée par l'API GitHub avec SHA de commit.
- NOT RUN : Gradle/JUnit — aucun Gradle wrapper/exécutable ni Android SDK n'est
  disponible dans l'environnement d'exécution courant.
- NOT TESTED : compilation Android, assemblage APK, lancement sur Infinix X6725.
- NOT DONE : cette modification ne raccorde pas encore les API mémoire structurée
  et vérification de preuves à `OrionCore`/à l'interface ; elle rend d'abord leur
  code compilable par le projet Android. Elle ne crée aucun fournisseur d'embeddings,
  aucun moteur de preuve réseau, ni aucune nouvelle capacité IA.

## État des autres demandes
Les permissions runtime, les gateways de modèles supplémentaires, l'import PDF/DOCX/
XLSX/PPTX/OCR, la synchronisation chiffrée multi-appareils, les fonctions image,
l'analyse de données/code, le catalogue complet d'outils, les actions Android,
les automatisations, le client PC et le chiffrement permanent du DATA actif ne sont
pas déclarés terminés. Ils nécessitent chacun des implémentations et tests dédiés.
Aucun statut PASS n'est attribué sans exécution réelle.
