# ORION — Recherche Web malgré les résultats locaux invalides (2026-12-02)

## Problème observé

Le CORE utilisait le nombre brut de résultats locaux pour décider s'il fallait consulter le fournisseur Web. Si le dépôt local renvoyait des entrées vides ou des doublons, celles-ci pouvaient consommer artificiellement la limite de récupération et empêcher la recherche en ligne.

## Correction source

Fichier : `android-app/app/src/main/java/com/orion/assistant/core/OrionCore.kt`

- Les résultats locaux sont maintenant validés et dédupliqués avant de calculer le nombre de résultats Web nécessaires.
- Les entrées sans titre ou contenu sont exclues dès l'étape locale.
- Les doublons locaux ne consomment plus de places.
- Le fournisseur Web reçoit la capacité réellement restante.
- Le traitement final garde la même identité de connaissance, la même limite globale et la sauvegarde des seuls résultats en ligne retenus.
- CORE unique et DATA commun conservés.

## Test ajouté

Fichier : `android-app/app/src/test/java/com/orion/assistant/core/OrionCoreKnowledgePersistenceSmokeTest.kt`

Nouveau scénario : deux entrées locales invalides ne doivent pas empêcher le fournisseur Web d'être interrogé avec toute la capacité disponible ; seul le résultat Web valide est ensuite sauvegardé.

Le test existant couvre également la déduplication, les limites, la persistance, les entrées sans URL et la casse des URL.

**État des tests de cette modification : NOT RUN dans cette session.** Le fichier de test a été mis à jour dans GitHub, mais il n'a pas été compilé/exécuté ici. Les tests Gradle Android restent bloqués par l'absence de Gradle, de wrapper et d'Android SDK dans l'environnement disponible. APK et téléphone : NOT TESTED.

## Historique Git vérifié

- Correctif CORE : `9a177dc76482f58fcd854d9c15321e6ac3aa2230`
- Ajout du scénario : `e7e8342e7c9e42b3a236f07b105b647eaba87ffc`
- Correction du jeu de données du test : `078d4d7b41c2052a5668954b7e9fc1c7e8a7e739`

Aucune compilation APK n'a été lancée.
