# ORION ULTIMATE 2.3.0

## Application Android native — projet source
- Ajout d'un projet Kotlin/Android Studio autonome dans `android-app/`.
- Interface native avec messagerie directe vers le serveur local ORION.
- Service vocal Android de premier plan avec notification persistante.
- Commandes de notification : mise en veille et arrêt complet.
- Mot d'activation vocal « ORION » ; commande « ORION veille ».
- Réponses vocales via le moteur Text-to-Speech Android.
- Reconnaissance vocale sur l'appareil uniquement ; si Android ne fournit pas ce moteur, le service refuse de démarrer plutôt que d'envoyer l'audio à un service distant.
- Permission microphone explicite et contrôle utilisateur. Le microphone reste signalé par Android pendant l'écoute.

## Limites connues
- Projet Android fourni en source, non compilé ici : SDK Android/Gradle non disponibles dans l'environnement de génération.
- Nécessite Android 12+ avec reconnaissance vocale hors ligne installée et disponible, Android Studio pour produire l'APK, et ORION Python actif dans Termux.
- La continuité écran éteint dépend des politiques batterie et du constructeur ; à valider sur le téléphone.
- La détection du mot ORION repose sur la reconnaissance vocale Android en continu et n'est pas un moteur spécialisé de wake-word ; faux positifs et interruptions sont possibles.
- La synchronisation distante, vision, Arduino/ESP32/Raspberry Pi et chiffrement transparent de la base mémoire ne sont pas déclarés comme terminés.
