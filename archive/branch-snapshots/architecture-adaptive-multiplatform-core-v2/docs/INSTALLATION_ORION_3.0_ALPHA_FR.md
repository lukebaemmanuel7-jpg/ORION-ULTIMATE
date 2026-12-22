# Installation et compilation ORION 3.0 alpha03

## Compilation de l'APK
1. Ouvrir le dossier `android-app` dans Android Studio sur un ordinateur configuré avec Android SDK 35 et JDK 17.
2. Laisser Gradle synchroniser le projet.
3. Lancer la tâche `:app:assembleDebug`.
4. Récupérer le fichier `android-app/app/build/outputs/apk/debug/app-debug.apk`.
5. Transférer l'APK sur le téléphone et l'installer après avoir autorisé temporairement l'installation depuis la source utilisée.

Le dépôt contient aussi le workflow `.github/workflows/android-apk.yml` : après publication du projet dans un dépôt GitHub, lancer le workflow « Build ORION Android APK » depuis l'onglet Actions et récupérer l'artefact `ORION-Android-debug`.

## Première utilisation
- Ouvrir ORION.
- Tester une demande écrite (par exemple « quelle heure est-il ? »).
- Pour la voix, accorder l'autorisation microphone et démarrer le service vocal.
- Vérifier que le moteur de reconnaissance vocale du téléphone prend en charge le français hors ligne.
- Les souvenirs sont chiffrés localement. Une désinstallation peut supprimer la clé Keystore et rendre toute copie de la base inutilisable.

## Important
Cette archive alpha03 contient les sources et le workflow de compilation, pas un APK déjà compilé. L'APK ne doit être considéré prêt qu'après compilation Gradle réussie et test réel sur le téléphone cible. ORION fonctionne sans Termux pour les fonctions natives actuellement intégrées.
