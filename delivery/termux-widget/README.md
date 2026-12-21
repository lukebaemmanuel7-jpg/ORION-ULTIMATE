# ORION-ULTIMATE — Runtime & Paquet Termux:Widget (Infinix / Android)

Compagnon local autonome sans dépendance externe (`python3` stdlib + `bash`) permettant d'installer, démarrer, diagnostiquer, mettre à jour, récupérer et désinstaller proprement ORION-ULTIMATE depuis Android via **Termux F-Droid** et **Termux:Widget**.

## Architecture respectée
- **Identité unique** : `ORION — Omniscient Responsive Information & Operations Network` — *« Comprendre. Anticiper. Analyser. Agir. »*
- **Autorité centrale** : `CORE` (`OrionCore`) reste l'unique décideur.
- **Qwen optionnel** : `llama-server` local est uniquement un moteur linguistique.
- **Exécution séquentielle** : verrou d'inférence unique (`429 SEQUENTIAL_BUSY`), `--parallel 1`.
- **Sécurité locale** : écoute stricte `127.0.0.1:8080`, URL moteur locale obligatoire (`is_loopback_url()`), jeton Bearer 43 car. base64url (`0600`), filtrage strict du contrat JSON, confinement `realpath()` des fichiers statiques, zéro CORS `*`.

## Prérequis Termux (Infinix X6725 / Android 15 / ARM64)
1. Installer **Termux** et **Termux:Widget** depuis **F-Droid** (même signature).
2. Exécuter dans Termux :
   ```bash
   pkg update && pkg upgrade -y
   pkg install -y python termux-api
   ```
3. *(Optionnel)* Installer `llama.cpp` (`llama-server`) et placer un modèle quantifié (ex. `Q4_K_M`) dans `~/.orion/models/`.

## Installation idempotente
```bash
chmod +x termux-widget/bin/* termux-widget/shortcuts/*
ORION_COPY_WEB=1 ./termux-widget/bin/orion-install
```
Ajoutez ensuite le widget **Termux:Widget** sur l'écran d'accueil Android (`ORION-Start.sh`, `ORION-Status.sh`, `ORION-Recover.sh`, `ORION-Stop.sh`).

## Commandes complètes du cycle de vie
| Commande | Rôle |
| --- | --- |
| `./termux-widget/bin/orion-install` | Vérifie la compatibilité, crée `~/.orion/` (`700`), génère le jeton (`0600`), installe et vérifie les 4 raccourcis Widget |
| `./termux-widget/bin/orion-start` | Vérifie RAM/stockage, empêche les doublons, lance Qwen (si `.gguf` + RAM suffisante) et la passerelle, vérifie `/health` |
| `./termux-widget/bin/orion-status` | Affiche l'état réel (PID, RAM/stockage, `/v1/status`, Qwen) sans exposer le jeton |
| `./termux-widget/bin/orion-diagnose` | Contrôle global post-installation (architecture, Python, batterie/temp, perms, raccourcis, `/health`) |
| `./termux-widget/bin/orion-update` | Sauvegarde préalable, mise à jour atomique de `web/` et des raccourcis, diagnostic et retour arrière auto en cas d'échec |
| `./termux-widget/bin/orion-recover` | Nettoie les PID obsolètes, répare les perms `0600`, effectue la rotation des logs et redémarre proprement |
| `./termux-widget/bin/orion-stop` | Arrêt propre (`SIGTERM` puis `SIGKILL`) |
| `./termux-widget/bin/orion-uninstall` | Arrêt + suppression des raccourcis et de `~/.orion/web` uniquement (préserve modèles, sauvegardes, jeton et données sauf `--purge-all --yes`) |

## Appairage initial du jeton
```bash
cat ~/.orion/state/bridge.token
```
Collez cette valeur une première fois dans **Synchronisation / Passerelle locale** de l'interface ORION (`http://127.0.0.1:8080/`). Ne partagez jamais ce jeton.
