# ORION-ULTIMATE — Runtime Termux & Termux:Widget

Compagnon local autonome sans dépendance externe (`python3` stdlib + `bash`) permettant de piloter ORION-ULTIMATE depuis Android via **Termux** et **Termux:Widget**, sans dépendre d'un APK natif.

## Architecture respectée
- **Identité unique** : ORION (`Omniscient Responsive Information & Operations Network`) — *« Comprendre. Anticiper. Analyser. Agir. »*
- **Autorité centrale** : `CORE` (`OrionCore`) reste unique décideur (Web/Termux).
- **Qwen optionnel** : `llama-server` local est uniquement un moteur linguistique, jamais une identité ni un second CORE.
- **Exécution séquentielle** : un seul verrou d'inférence active à la fois (`429 SEQUENTIAL_BUSY` si déjà occupé).
- **Sécurité locale** : écoute stricte sur `127.0.0.1:8080`, jeton Bearer 43 caractères base64url (mode `0600`), zéro CORS `*`, confinement strict `realpath()` des fichiers statiques.

## Prérequis Termux (sur Android / Infinix)
1. Installer **Termux** et **Termux:Widget** (depuis F-Droid, même source de signature).
2. Exécuter dans Termux :
   ```bash
   pkg update && pkg upgrade -y
   pkg install -y python termux-api
   ```
3. *(Optionnel pour Qwen local)* Installer `llama.cpp` (`llama-server`) et placer un modèle quantifié compatible (ex. `Q4_K_M`) dans `~/.orion/models/`.

## Installation des raccourcis Widget
Depuis le dossier `ORION-ULTIMATE` (contenant `dist/` et `termux-widget/`) :
```bash
chmod +x termux-widget/bin/* termux-widget/shortcuts/*
./termux-widget/bin/orion-install
```
Puis ajouter le widget **Termux:Widget** sur l'écran d'accueil Android. Les 4 raccourcis installés dans `~/.shortcuts/` sont :
- `ORION-Start.sh` : démarre la passerelle locale (et Qwen si `.gguf` + RAM suffisante) puis ouvre `http://127.0.0.1:8080/`.
- `ORION-Status.sh` : affiche l'état réel (PID, RAM libre, stockage libre, API `/v1/status`, Qwen).
- `ORION-Recover.sh` : nettoie les PID bloqués, répare les permissions `0600`, effectue la rotation des logs et redémarre proprement.
- `ORION-Stop.sh` : arrêt propre (`SIGTERM` puis `SIGKILL` en dernier recours).

## Appairage du jeton avec l'interface Web
Le jeton d'appairage est généré automatiquement dans `~/.orion/state/bridge.token` (mode `0600`).
Pour le copier dans **Synchronisation / Passerelle locale** de l'interface ORION :
```bash
cat ~/.orion/state/bridge.token
```
Ne partagez jamais ce fichier ni son contenu.

## Diagnostic & tests locaux
```bash
./termux-widget/bin/orion-status
python3 -m unittest discover -s termux-widget/tests -v
```
Journaux (rotatifs à 2 Mio, sans jeton) : `~/.orion/logs/events.log`, `~/.orion/logs/bridge.log`, `~/.orion/logs/llm.log`.
