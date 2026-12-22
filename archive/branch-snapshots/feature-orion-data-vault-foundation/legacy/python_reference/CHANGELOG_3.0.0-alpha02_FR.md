# ORION ULTIMATE 3.0.0-alpha02

## Améliorations natives
- Mémoire locale SQLite portée au schéma 2 avec migration depuis le schéma 1.
- Index sur la date de création et requêtes paramétrées.
- Recherche, consultation, comptage et suppression ciblée des souvenirs.
- Écran permettant de consulter la mémoire et d'effacer l'ensemble après confirmation explicite.
- Le moteur répond désormais aux demandes de diagnostic, d'aide et de gestion de mémoire avec des limites clairement annoncées.
- Aucune communication avec Termux, Python ou un serveur local externe pour les fonctions natives présentées.

## Limites connues
- Cette alpha n'embarque pas encore de grand modèle IA local : les réponses conversationnelles avancées ne sont pas disponibles.
- Vision, automatisation système étendue et contrôle réel des appareils ne sont pas terminés.
- La mémoire SQLite n'est pas encore chiffrée au repos. Ne pas y enregistrer de mots de passe, secrets ou données sensibles.
- Le service vocal dépend du service de reconnaissance hors ligne fourni par Android et peut être interrompu par le système.
- APK non compilé et non testé sur un appareil physique dans cet environnement.
