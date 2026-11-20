# ORION 2.1.0 — changements

- Conservation du cerveau, de la mémoire SQLite et des modules existants.
- Ajout d'un catalogue local initial de 42 fiches de connaissances multidisciplinaires.
- Ajout d'une recherche locale tolérante aux accents et au pluriel français.
- Ajout d'un backlog de 8 projets antérieurs et de 5 demandes conversationnelles à reprendre.
- Ajout des commandes « projets en attente » et « requêtes interrompues ».
- Connexion de l'interface Web au vrai serveur Python local.
- Ajout des routes `/api/status`, `/api/projects` et `/api/chat` (l'ancienne route `/chat` reste compatible).
- Limitation du serveur à localhost, validation des entrées et taille maximale des requêtes.
- Ajout de tests d'intégration de base.

## Limites restantes

Le modèle génératif local nécessite l'installation séparée d'Ollama et d'un modèle compatible. La vision, la synchronisation chiffrée entre appareils, les applications natives et les connecteurs Arduino/ESP32/Raspberry Pi restent à intégrer et tester avec les équipements réels. La mémoire SQLite existante n'est pas chiffrée dans cette version.
