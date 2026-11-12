# ORION — atelier de spécialisation du modèle

## Objectif et limites

Ce pipeline prépare une spécialisation LoRA/QLoRA du modèle
`Qwen/Qwen2.5-0.5B-Instruct`, puis la fusion de l'adaptateur avant conversion
en GGUF pour le runtime Android ORION. Il ne prétend pas avoir déjà entraîné
de nouveaux poids : un corpus approuvé et une machine GPU sont nécessaires.

Le téléphone Infinix X6725 (environ 3,7 Go de RAM) reste un appareil
d'inférence. L'entraînement de poids sur ce téléphone n'est pas adapté.
Prévoir Linux x86_64, GPU NVIDIA CUDA (8 Go VRAM minimum conseillé, 16 Go
ou plus préférable), 16 Go de RAM système conseillés et de l'espace disque.
Aucun service payant n'est requis par le code ; utiliser une machine GPU
disponible et autorisée.

## Données

Utiliser uniquement des exemples rédigés par toi ou des données dont les
droits d'utilisation sont clairs. Ne pas importer les conversations privées,
les souvenirs personnels, les identifiants ou des documents confidentiels.
Nettoyer les doublons et vérifier les réponses. Conserver un jeu de
validation séparé, jamais utilisé pour l'entraînement. Le fichier
`dataset.example.jsonl` est un exemple de format, pas un corpus de production.

Chaque ligne JSONL contient `messages`, avec des rôles system/user/assistant.
Le dernier message doit être une réponse assistant non vide. Constituer un
corpus de plusieurs centaines d'exemples de qualité avant de conclure à une
amélioration.

## Installation

Python 3.10/3.11, Linux x86_64 et pilote CUDA compatible :

```bash
python -m venv .venv
source .venv/bin/activate
python -m pip install --upgrade pip
pip install -r requirements.txt
```

Installer ensuite PyTorch avec la version CUDA adaptée depuis le sélecteur
officiel PyTorch et vérifier `torch.cuda.is_available()`.

## Entraînement

```bash
python train_lora.py --dataset dataset.train.jsonl --output ./runs/orion-lora --epochs 2 --max-length 1024
```

Le script vérifie le format, utilise QLoRA 4-bit et masque les tokens du
prompt dans les labels afin de calculer la loss sur les réponses assistant.
Il sauvegarde l'adaptateur et le tokenizer. Il refuse les corpus de moins
de dix exemples pour éviter un faux lancement ; dix exemples ne suffisent
pas à démontrer une amélioration.

## Fusion et conversion

Après évaluation manuelle et automatique de l'adaptateur :

```bash
python merge_adapter.py --base Qwen/Qwen2.5-0.5B-Instruct --adapter ./runs/orion-lora/adapter --output ./runs/orion-merged
```

Avec une copie récente de llama.cpp :

```bash
python convert_hf_to_gguf.py ./runs/orion-merged --outfile ./runs/orion-f16.gguf --outtype f16
./llama-quantize ./runs/orion-f16.gguf ./runs/orion-q4_k_m.gguf Q4_K_M
```

Comparer base et modèle spécialisé sur le même jeu de validation : exactitude,
fidélité aux documents, citations, respect des consignes et réponses quand
l'information manque. Puis tester le GGUF sur le téléphone (chargement,
latence, RAM, stabilité). Garder le modèle de base comme retour arrière ;
ne pas le remplacer automatiquement.

## Architecture

- Android : inférence GGUF, mémoire chiffrée, base documentaire et mesures.
- Poste GPU : QLoRA, sauvegarde de l'adaptateur, fusion et quantification.
- Artefacts : corpus versionné sans données privées, adaptateur, modèle
  fusionné, GGUF quantifié, rapports d'évaluation et SHA-256.
