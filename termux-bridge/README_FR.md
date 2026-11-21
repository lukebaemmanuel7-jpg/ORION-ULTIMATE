# ORION Bridge pour Termux

## Installation
1. Installer Python dans Termux.
2. Exécuter `termux-setup-storage` et accorder l'autorisation Android.
3. Placer `server.py` dans `~/orion-bridge/`.
4. Vérifier que le dossier partagé `$HOME/storage/shared/ORION_DATA` existe.
5. Lancer `python ~/orion-bridge/server.py`.
6. Copier le jeton affiché dans Réglages > Connexion Termux dans ORION.

Le serveur écoute uniquement sur `127.0.0.1:8765`. Il n'est pas exposé au réseau Wi-Fi ou mobile.
Le jeton est conservé dans `~/.orion_bridge/token` avec permissions privées.
Les routes sont limitées à health, capabilities, search, knowledge/append, tasks/execute et models/inspect.
Aucune route ne permet d'exécuter une commande shell ou de lire un chemin arbitraire.

## Arrêt
Interrompre le processus dans Termux avec Ctrl+C. ORION continue de fonctionner localement sans Termux.
