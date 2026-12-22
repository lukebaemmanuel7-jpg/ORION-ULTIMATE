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


## Extensions Kiwix et recherche Web

Le pont V4 fournit des routes locales authentifiées pour le catalogue OPDS, les téléchargements ZIM approuvés, la recherche/lecture des archives locales et la recherche Web transitoire. Les téléchargements exigent une action explicite dans l'interface, une taille connue, une empreinte SHA-256 vérifiable et respectent le plafond cumulatif de 2 Gio.

- Le catalogue OPDS et la recherche Web utilisent la bibliothèque Python standard ; la recherche interroge Bing RSS et DuckDuckGo, sans télécharger automatiquement les pages sources.
- La lecture dans les archives ZIM utilise `python-libzim`, facultatif. Pour tenter son installation dans Termux :
  ```bash
  python -m pip install -r termux-widget/requirements-kiwix.txt
  ```
  Si aucune roue compatible avec l'architecture/Python n'est disponible, la consultation locale renvoie un état indisponible sans empêcher le reste du pont de fonctionner.
- La recherche Web depuis CORE reste soumise au réglage de confidentialité de recherche externe. Les résultats sont transitoires ; aucune connaissance n'est sauvegardée automatiquement.
- Routes : `GET /v1/device`, `POST /v1/ocr` (approbation explicite), `GET /v1/kiwix/status`, `POST /v1/kiwix/catalogue`, `POST /v1/kiwix/download`, `POST /v1/kiwix/search`, `POST /v1/kiwix/article`, `POST /v1/research`.

## Mode Qwen adaptatif (optionnel, non activé par défaut)

Le cycle adaptatif est raccordé aux scripts `orion-start`, `orion-stop` et `orion-status`, mais exige une configuration réelle avant activation :

1. Copier `termux-widget/manifests/qwen-models.example.json` vers `~/.orion/qwen-models.json`.
2. Renseigner le chemin du binaire `llama-server`, les chemins des deux GGUF et leurs SHA-256 calculés localement.
3. Protéger le fichier de configuration avec `chmod 600 ~/.orion/qwen-models.json`.
4. Créer un jeton base64url de 32 octets dans `~/.orion/state/qwen-gateway.token`, protéger ce fichier avec `chmod 600` et ne jamais le partager.
5. Définir `ORION_QWEN_ADAPTIVE=1` uniquement dans l'environnement du lanceur de test.

Le manifeste exemple, les chemins et les empreintes vides ne constituent pas une configuration exécutable. Aucun modèle ou binaire n'est téléchargé automatiquement. Le détail de la campagne de validation est dans [TEST_HANDOFF_AI_STUDIO_AND_TERMUX.md](../TEST_HANDOFF_AI_STUDIO_AND_TERMUX.md).
