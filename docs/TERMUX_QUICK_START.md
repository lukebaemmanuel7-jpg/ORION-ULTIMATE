# Configuration du lancement Termux ORION

Le raccourci final refuse volontairement de démarrer si les chemins du moteur
et du modèle ne sont pas configurés. Il ne télécharge pas de binaire ni de GGUF
et ne devine jamais leur emplacement.

## 1. Repérer les fichiers déjà installés

Dans Termux, identifiez le véritable exécutable `llama-server` et le fichier
GGUF présent sur l'appareil. Ne remplacez pas un modèle existant et ne copiez
pas de nouveau modèle avant d'avoir vérifié l'espace libre.

## 2. Configurer les chemins

Ajoutez à `~/.bashrc` les deux variables suivantes en remplaçant les exemples
par les chemins réels de votre installation :

```sh
export ORION_LLAMA_SERVER="$HOME/chemin/reel/llama-server"
export ORION_GGUF_MODEL="$HOME/chemin/reel/modele.gguf"
export ORION_QWEN_CONTEXT=2048
export ORION_QWEN_THREADS=3
```

Rechargez ensuite le profil avec `source ~/.bashrc`, puis vérifiez :
`test -x "$ORION_LLAMA_SERVER"` et `test -f "$ORION_GGUF_MODEL"`.

Le raccourci active aussi la persistance locale des conversations dans `data/` via `--save-conversations`. Le serveur écoute exclusivement sur `127.0.0.1:8080`. Le contexte et le
nombre de threads sont bornés par le superviseur. Le démarrage attend le
endpoint `/health`; en cas d'échec, le processus est arrêté.

## 3. Installer le raccourci

Depuis le répertoire `termux-runtime`, exécutez :
`bash install_orion_shortcut.sh`.

Installez Termux:Widget depuis une source compatible avec votre installation
Termux, ajoutez le widget ORION à l'écran d'accueil et sélectionnez le script
ORION. Le script démarre Qwen, puis l'interface JARVIS locale.

## Limites actuelles

- Le raccourci démarre le moteur Qwen géré par ce processus et la console Web.
- Le port API historique 8002 n'est pas démarré par ce lanceur : les requêtes
  conversation sont reliées directement au runtime via la console 8788.
- La fermeture de la session/lanceur arrête le moteur Qwen démarré par celui-ci.
- La mémoire, les conversations, les compétences et les documents restent
  soumis à leurs options de configuration existantes.
- Aucun microphone n'est activé automatiquement.
- Vérifier sur le téléphone le comportement Android de Termux:Widget, l'ouverture
  du navigateur, les chemins, la mémoire disponible et la température.
