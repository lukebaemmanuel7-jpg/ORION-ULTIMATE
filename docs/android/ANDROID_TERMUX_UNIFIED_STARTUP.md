# Runtime ORION unifié Android–Termux

## Installation du runtime

Depuis le dossier du dépôt cloné dans Termux :

```bash
mkdir -p "$HOME/.orion/bin"
install -m 600 termux-runtime/orion_runtime.py "$HOME/.orion/orion_runtime.py"
install -m 700 termux-runtime/bin/orion "$HOME/.orion/bin/orion"
install -m 700 termux-runtime/bin/orion-android-start.sh "$HOME/.orion/bin/orion-android-start.sh"
install -m 700 termux-runtime/bin/orion-android-stop.sh "$HOME/.orion/bin/orion-android-stop.sh"
mkdir -p "$PREFIX/bin"
ln -sf "$HOME/.orion/bin/orion" "$PREFIX/bin/orion"
```

Les chemins des deux scripts Android correspondent aux chemins utilisés par `TermuxRuntimeCoordinator`. Ils appellent directement le runtime, sans dépendre de scripts externes arbitraires.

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

Alias de chemins acceptés : `ORION_MODEL_1_5B`, `ORION_MODEL_1_5B_PATH`, `ORION_PRIMARY_MODEL_PATH`, `ORION_MODEL_0_5B`, `ORION_MODEL_0_5B_PATH` et `ORION_FALLBACK_MODEL_PATH`.

Les chemins ne sont jamais devinés. Un modèle absent est ignoré. Le 1.5B est essayé en premier lorsque la mémoire disponible dépasse le seuil ; le 0.5B sert de fallback en cas d'échec de démarrage ou d'inférence. Un serveur llama.cpp déjà actif est réutilisé, jamais dupliqué ni arrêté par ORION.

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

Le démarrage attend le moteur, effectue une véritable inférence courte, initialise le stockage et ne déclare le bridge prêt qu'après vérification du modèle et de la base de données. `orion health` effectue également une inférence réelle.

## API locale

- `GET http://127.0.0.1:8002/api/status`
- `GET http://127.0.0.1:8002/api/health`
- `GET http://127.0.0.1:8002/api/capabilities`
- `GET http://127.0.0.1:8002/api/history`
- `GET http://127.0.0.1:8002/api/memory`
- `POST http://127.0.0.1:8002/api/chat` avec `{"message":"..." }`
- `POST http://127.0.0.1:8002/api/memory` avec `{"content":"..." }`

La réponse `/api/status` expose aussi `ready`, `memory_health` et `history_enabled`, conformément au contrat attendu par l'application Android. L'historique et la mémoire sont stockés dans `~/.orion/data/runtime.sqlite3`. Le schéma est créé sans supprimer les données existantes. L'API écoute uniquement sur `127.0.0.1`.

## Intégration Android et sécurité

L'activité Android reste l'interface JARVIS. Le démarrage Termux est explicite et utilise RUN_COMMAND si cette permission est accordée. Dans Termux, `allow-external-apps = true` doit être activé uniquement si l'utilisateur fait confiance à l'application appelante.

Aucun microphone permanent, démarrage caché, service au boot ou automatisation non autorisée n'est ajouté. Les actions Android sensibles et la synchronisation authentifiée ne sont pas exposées comme capacités actives par ce runtime.

## Limites de validation

La CI valide les tests unitaires, le stockage, le routage, le contrôle de processus et la syntaxe. Elle ne dispose pas des modèles GGUF de l'appareil et ne prouve donc pas l'inférence réelle sur le téléphone. La validation d'inférence réelle sur l'Infinix reste à effectuer manuellement.
