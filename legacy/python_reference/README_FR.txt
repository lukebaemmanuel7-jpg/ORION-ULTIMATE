ORION ULTIMATE — projet multi-plateforme en évolution
Version Android native actuelle : 3.0.0-alpha03

IMPORTANT — DEUX ENVIRONNEMENTS DISTINCTS
- Le dossier historique Python/Web (2.4.0) reste disponible comme référence et pour ses tests.
- L'application Android native 3.0 alpha03 fonctionne sans Python, Termux ni serveur local externe pour les fonctions natives intégrées.
- Ne pas lancer le serveur Termux pour utiliser les fonctions natives de l'application 3.0.

FONCTIONS ANDROID NATIVES ACTUELLES
- Dialogue déterministe de base, heure/date et diagnostic local du téléphone.
- Mémoire locale chiffrée AES-GCM via Android Keystore, avec migration de la base alpha02.
- Consultation, recherche, oubli ciblé et effacement confirmé de la mémoire.
- Interface de conversation et thèmes de base.
- Service vocal visible avec commandes de réveil, veille et arrêt, sous réserve des capacités Android.

COMPILATION APK
- Ouvrir le dossier android-app/ dans Android Studio avec JDK 17 et Android SDK 35.
- Lancer : :app:assembleDebug
- APK attendu : android-app/app/build/outputs/apk/debug/app-debug.apk
- Un workflow GitHub Actions est fourni dans .github/workflows/android-apk.yml.
- Cette archive alpha03 ne contient pas d'APK compilé. La compilation et les tests sur Infinix X6725 restent obligatoires avant de déclarer l'APK prêt.

LIMITES
- Aucun grand modèle de langage n'est encore embarqué ; le moteur natif est déterministe et ne constitue pas encore une IA conversationnelle avancée.
- La reconnaissance vocale hors ligne dépend du moteur Android installé et de son pack français.
- La vision, les tâches avancées, le contrôle d'appareils externes, la synchronisation et les intégrations matérielles restent à construire.
- Les fonctions Python/Web historiques conservent leurs propres dépendances et ne sont pas nécessaires à l'APK natif.

SÉCURITÉ
- Le microphone nécessite une autorisation et le service vocal affiche une notification.
- La mémoire alpha03 est chiffrée au repos ; la perte de la clé Android Keystore peut rendre les données illisibles.
- Ne pas y enregistrer de mots de passe ou secrets.

Consulter ETAT_PROJET_ORION_3.0_FR.md, CHANGELOG_3.0.0-alpha03_FR.md et INSTALLATION_ORION_3.0_ALPHA_FR.md.
