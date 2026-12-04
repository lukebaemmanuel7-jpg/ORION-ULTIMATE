# Runtime ORION unifié Android–Termux

## Installation du runtime

Depuis le dossier du dépôt cloné dans Termux :

```bash
mkdir -p "$HOME/.orion/bin"
install -m 600 termux-runtime/orion_runtime.py "$HOME/.orion/orion_runtime.py"
install -m 700 termux-runtime/bin/orion "$HOME/.orion/bin/orion"
mkdir -p "$PREFIX/bin"
ln -sf "$HOME/.orion/bin/orion" "$PREFIX/bin/orion"
```

Le lanceur Android `orion-android-start.sh` et son équivalent d'arrêt appellent désormais directement ce runtime. Aucun script de démarrage externe arbitraire n'est requis.

## Configuration Qwen

Le runtime lit `$HOME/.orion-env` sans exécuter son contenu comme du shell. Définir les chemins absolus des fichiers réellement présents :

```dotenv
ORION_LLAMA_SERVER=/data/data/com.termux/files/home/ORION-BUILD/llama.cpp-b5600/build/bin/llama-server
ORION_QWEN_1_5B_MODEL=/chemin/absolu/vers/qwen-1.5b.gguf
ORION_QWEN_0_5B_MODEL=/chemin/absolu/vers/qwen-0.5b.gguf
ORION_1_5B_MIN_AVAILABLE_MB=1536
ORION_1_5B_CTX=1024
ORION_1_5B_THREADS=2
ORION_0_5B_CTX=2048
ORION_0_5B_THREADS=3
ORION_MODEL_PORT=8080
ORION_BRIDGE_PORT=8002
```

Les variables modèle acceptent aussi les alias `ORION_MODEL_1_5B`, `ORION_MODEL_1_5B_PATH`, `ORION_PRIMARY_MODEL_PATH`, `ORION_MODEL_0_5B`, `ORION_MODEL_0_5B_PATH` et `ORION_FALLBACK_MODEL_PATH`.

Les chemins de modèle ne sont jamais devinés. Un modèle absent est ignoré. Si le modèle 1.5B est admissible selon la mémoire, le runtime l'essaie d'abord, puis bascule vers le 0.5B en cas d'échec de démarrage ou d'inférence. Un serveur llama.cpp déjà actif est réutilisé, jamais dupliqué ni arrêté par ORION.

## Commandes

```bash
orion start
orion status
orion health
orion capabilities
orion logs
orion stop
orion restart
```

Le démarrage attend une réponse réelle du moteur et effectue une courte inférence avant de déclarer le runtime prêt. `orion health` effectue également une inférence de diagnostic.

## API locale

- `GET http://127.0.0.1:8002/api/status`
- `GET http://127.0.0.1:8002/api/health`
- `GET http://127.0.0.1:8002/api/capabilities`
- `GET http://127.0.0.1:8002/api/history`
- `GET http://127.0.0.1:8002/api/memory`
- `POST http://127.0.0.1:8002/api/chat` avec `{"message":"..." }`
- `POST http://127.0.0.1:8002/api/memory` avec `{"content":"..." }`

Les données conversationnelles et la mémoire sont conservées dans `~/.orion/data/runtime.sqlite3`. Le runtime crée le schéma sans supprimer les données existantes. L'API écoute uniquement sur `127.0.0.1`.

## Intégration Android et sécurité

L'activité Android reste l'interface JARVIS. Le démarrage Termux est explicite et utilise la permission RUN_COMMAND si elle est activée. Termux doit autoriser les applications externes dans `~/.termux/termux.properties` uniquement si l'utilisateur fait confiance à l'application appelante.

Aucun microphone permanent, démarrage caché, service au boot ou automatisation non autorisée n'est ajouté. Les actions Android sensibles et la synchronisation authentifiée ne sont pas exposées comme capacités actives par ce runtime.

## Limites de validation

Les tests CI valident la syntaxe, les composants de stockage, le routage, le contrôle de processus et les tests unitaires. Ils ne prouvent pas qu'un modèle GGUF précis a démarré sur le téléphone. La validation d'inférence réelle sur l'appareil reste à effectuer manuellement.
