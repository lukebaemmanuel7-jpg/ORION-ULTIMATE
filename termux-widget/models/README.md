# Emplacements modèles GGUF et archives hors ligne (Infinix X6725 / Termux)

Ce répertoire prépare l'arborescence standard sans modifier `ORION-CORE` :

- `~/.orion/models/llm/` — modèles Qwen locaux (ex. `qwen2.5-0.5b-instruct-q4_k_m.gguf` ~400 Mio ou `qwen2.5-1.5b-instruct-q4_k_m.gguf` ~1,1 Gio recommandé)
- `~/.orion/models/reasoning/` — modèles de raisonnement spécialisés (futur)
- `~/.orion/models/embeddings/` — modèles d'embeddings locaux (futur)
- `~/.orion/models/vision/` — modèles vision locaux (futur, caméra OFF par défaut)
- `~/.orion/models/audio/` — modèles STT/TTS locaux (futur, micro OFF par défaut)
- `~/.orion/knowledge/zim/` — archives Kiwix `.zim` servies en local via `kiwix-serve`

Voir `../manifests/external-resources.json` pour les métadonnées complètes.
Aucun fichier modèle binaire n'est embarqué dans ce dépôt.
