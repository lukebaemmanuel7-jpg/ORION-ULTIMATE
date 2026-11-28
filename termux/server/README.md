# ORION — modules serveur Termux

Ce répertoire contient les modules Python optionnels pour le serveur local Termux : index documentaire SQLite, extraction PDF/DOCX/TXT/HTML/CSV, planificateur de tâches et passerelle de sécurité.

## Installation

Depuis la racine du dépôt dans Termux :

```sh
cd termux/server
python -m venv .venv
. .venv/bin/activate
python -m pip install --upgrade pip
python -m pip install -r requirements.txt
```

Les bases, originaux importés, clés et journaux restent sous `termux/server/data/` et ne doivent jamais être commités.

## Serveur API

Le lanceur Termux:Widget attend une API locale sur `127.0.0.1:8002`, avec `GET /health`, `POST /auth/login`, `POST /auth/logout` et `POST /chat`. L'API utilise les jetons signés de `security_gateway` et relaie le chat vers llama.cpp sur `127.0.0.1:8080/v1/chat/completions`.

Le compte initial n'est créé que si `ORION_ADMIN_PASSWORD` est défini. Aucun mot de passe par défaut n'existe. Le serveur refuse les écoutes non locales.

Le contexte de chat Termux conserve au maximum cinq échanges par utilisateur en mémoire vive et est effacé à la déconnexion ou au redémarrage ; il n'est pas persisté en clair. L'API n'accepte pas de moteur amont distant : l'URL du modèle doit rester sur loopback.

## Tests

```sh
python -m compileall -q modules api.py
python -m unittest discover -s tests -v
```

Ces tests vérifient les fonctions unitaires de base ; ils ne remplacent pas un test réel sur le téléphone.
