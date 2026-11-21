# ORION Bridge pour Termux

## Installation
1. Extraire le dossier `termux-bridge` du dépôt ORION-ULTIMATE.
2. Dans Termux, se placer dans ce dossier.
3. Exécuter `bash install.sh`.
4. Démarrer le service avec `orion-bridge-start`.
5. Afficher le jeton privé avec `orion-bridge-token`.
6. Dans ORION Android : Réglages → Connecter ORION à Termux → saisir le jeton → tester.

L'installation crée `$HOME/storage/shared/ORION_DATA` si nécessaire et demande l'autorisation de stockage Android. Dans ORION, le même dossier doit aussi être sélectionné via le sélecteur SAF.

## Commandes
- `orion-bridge-start` : démarrer le service.
- `orion-bridge-status` : vérifier son état.
- `orion-bridge-token` : afficher le jeton d'appairage.
- `orion-bridge-stop` : arrêter le service.
- Journaux : `~/orion-bridge/bridge.log`.

Le serveur écoute exclusivement sur `127.0.0.1:8765`, jamais sur `0.0.0.0`. Le jeton est conservé dans `~/.orion_bridge/token` avec permissions privées. Les routes sont limitées à health, capabilities, search, knowledge/append, tasks/execute et models/inspect. Aucune route n'exécute une commande shell arbitraire ni n'accepte un chemin de fichier fourni par le client.

Termux est complémentaire : si le service est arrêté, ORION continue de fonctionner avec son moteur et sa mémoire locale.
