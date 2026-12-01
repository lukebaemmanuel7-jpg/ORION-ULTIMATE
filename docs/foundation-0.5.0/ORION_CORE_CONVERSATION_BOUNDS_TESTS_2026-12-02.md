# ORION — Tests du contexte conversationnel du CORE (2026-12-02)

## Audit et nettoyage

Une duplication de commentaire KDoc dans `OrionCore.kt` a été détectée lors de la revue du correctif précédent. Le doublon a été supprimé sans modifier le comportement.

## Tests ajoutés

Nouveau fichier :
`android-app/app/src/test/java/com/orion/assistant/core/OrionCoreConversationBoundsTest.kt`

Trois tests JUnit 4 ciblent les contrats réels du CORE :
1. Un message vide retourne `EMPTY_INPUT` et ne sollicite pas le modèle.
2. L'historique transmis au modèle respecte simultanément le nombre maximal de messages, la taille maximale par message et le budget total de caractères.
3. Une exception du modèle est convertie en état `PROVIDER_ERROR` sans faire sortir l'exception du CORE.

## État de validation

Les tests ont été ajoutés et les fichiers relus depuis GitHub. Une tentative d'exécution a été effectuée le 2026-12-02 :

- Environnement : OpenJDK 21 disponible ; `kotlinc` disponible.
- `gradle` : absent du PATH.
- `gradlew` : absent du dépôt à la racine (vérification de l'arbre Git) et du runtime local.
- Android SDK : absent.
- Réseau du runtime : résolution DNS de `raw.githubusercontent.com` impossible, donc impossible de récupérer le projet complet pour monter un harnais alternatif fiable.
- Action GitHub : aucune exécution de workflow n'est associée au commit testé ; le workflow existant ne lance que la compilation APK sur `main` et ne cible pas cette branche de test.

**Conclusion : exécution bloquée par l'environnement, pas par un échec des tests.** Aucun résultat PASS/FAIL n'est revendiqué.

- Tests JUnit/Gradle : NOT RUN.
- APK : NOT BUILT.
- Validation sur Infinix : NOT TESTED.
- Aucun build APK lancé.

## Historique Git

- Nettoyage KDoc : `0f37e99b78d654a960bad0ed6744ed7a4af6ee49`
- Tests contexte : `9cd5752c5d83bf554e10c82972e563a5d8017b38`

Le rapport est ajouté après vérification des deux fichiers modifiés.
