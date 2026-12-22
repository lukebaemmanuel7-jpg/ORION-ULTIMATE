# ORION — validation automatisée et régressions DATA

Date : 2026-12-02  
Branche : `audit/foundation-0.5.0-integration-status-20261201`

## Intégrations de cette étape

### Pipeline de validation GitHub Actions
Ajout de `.github/workflows/orion-validation.yml`.
- Déclenchement manuel (`workflow_dispatch`) et à chaque push sur les branches `audit/**` lorsque les fichiers Android/configuration/ce workflow changent.
- Environnement CI : Ubuntu, Java 17, Android SDK 35 et Gradle 8.9.
- Étape 1 : exécution de toute la suite JVM `:android-app:app:testDebugUnitTest`.
- Étape 2 : compilation de l'APK debug `:android-app:app:assembleDebug`.
- Vérification que l'APK existe et n'est pas vide.
- Publication des rapports JUnit XML/HTML et de l'APK comme artefact (14 jours), même si une étape échoue.

### Régressions du DATA
Ajout de `OrionFileDataRepositoryTest` couvrant :
1. recherche française accentuée et non accentuée ;
2. priorité du titre sur une correspondance dans le corps ;
3. déduplication d'une mémoire identique ;
4. aller-retour de l'historique Unicode/multiligne, ordre et effacement.

Les tests existants du chiffreur, du gestionnaire de sauvegarde, du CORE et de la recherche sont également inclus automatiquement dans la tâche Gradle complète.

## État des tests et validations

- Fichiers de tests ajoutés au dépôt : **PASS**.
- Workflow CI ajouté au dépôt : **PASS**.
- Déclenchement CI : commit de push effectué sur la branche d'audit ; le déclenchement est configuré automatiquement.
- Résultat d'exécution JUnit : **NOT VERIFIED** — l'interface GitHub disponible dans cette session ne permet pas de lire le run push ni ses journaux. Il serait incorrect de déclarer les tests réussis sans résultat de runner.
- Compilation APK : **NOT VERIFIED** pour la même raison.
- Tests sur Infinix X6725 : **NOT TESTED**.

## Portée et limites
Cette étape rend l'exécution de tests reproductible dans GitHub Actions ; elle ne valide pas encore les 19 domaines fonctionnels ORION. Les intégrations précédentes restent à auditer et à tester par le pipeline. La branche `main` n'est pas ciblée par ces modifications.
