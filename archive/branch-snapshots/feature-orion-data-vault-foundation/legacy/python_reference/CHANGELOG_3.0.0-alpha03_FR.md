# ORION 3.0.0-alpha03 — changements

## Renforcements intégrés
- Mémoire locale chiffrée au repos avec AES-256-GCM et clé non exportable conservée dans Android Keystore.
- Migration automatique de la mémoire alpha02 en base chiffrée lors de la mise à niveau, sous transaction SQLite.
- Les recherches et suppressions ciblées sont effectuées après déchiffrement en mémoire ; le texte des souvenirs n'est plus stocké en clair dans SQLite.
- Interface conversationnelle avec historique de session, zone défilante, réglages d'apparence et commandes mémoire regroupées.
- Permissions Android limitées aux fonctions actuellement présentes : microphone, service vocal au premier plan et notifications. Aucun accès réseau ni accès aux autres appareils n'est demandé.
- Synthèse vocale et notifications du service vocal renvoyées sur le thread principal pour éviter les appels UI/TTS depuis un thread de travail.

## Limites toujours présentes
- Aucun grand modèle de langage local n'est encore embarqué : le moteur conversationnel natif reste déterministe.
- La reconnaissance vocale hors ligne dépend du moteur linguistique installé sur le téléphone et de sa prise en charge du français.
- La détection de la phrase de réveil repose sur la reconnaissance vocale Android en service visible ; elle n'est pas garantie en permanence par le système.
- Vision, tâches planifiées, intégrations Bluetooth/Wi-Fi, contrôle d'appareils, sauvegarde chiffrée et interface avancée restent à développer.
- La compilation Android et les essais sur Infinix X6725 n'ont pas encore été réalisés dans cet environnement faute d'Android SDK et de Gradle disponibles.
