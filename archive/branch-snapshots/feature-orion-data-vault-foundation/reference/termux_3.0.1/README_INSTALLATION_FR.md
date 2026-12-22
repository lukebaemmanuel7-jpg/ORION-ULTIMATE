# ORION ULTIMATE 3.0 — Serveur Termux

## Pré-requis
- Android 15, Termux installé depuis une source officielle et ouvert au moins une fois.
- Python 3 et accès réseau au premier install pour récupérer `cryptography`.
- Le modèle Qwen GGUF et le serveur llama.cpp local ne sont pas inclus dans ce ZIP.

## Installation
1. Extraire ce dossier dans le stockage privé de Termux ou dans `$HOME`.
2. Dans Termux, préparer l'accès aux téléchargements si nécessaire : `termux-setup-storage`.
3. Installer `unzip` avec `pkg install unzip`, puis extraire l'archive dans `$HOME` : `unzip ~/storage/downloads/ORION-ULTIMATE-3.0-TERMUX.zip -d ~`.
4. Entrer dans `~/ORION-ULTIMATE-3.0-TERMUX`.
5. Exécuter `bash install_termux.sh`.
6. Démarrer le backend avec `bash start_orion_termux.sh` et choisir un mot de passe de 12 caractères minimum.
7. Dans l'APK, configurer l'URL `http://127.0.0.1:8001`, puis se connecter avec utilisateur `admin` et le mot de passe défini.

## Moteur IA
Le serveur ORION appelle `brain.py`, qui s'attend à trouver un serveur compatible OpenAI sur `127.0.0.1:8080` (llama.cpp server) et le modèle local configuré par ce moteur. Ce ZIP ne télécharge pas de GGUF et ne démarre pas llama.cpp automatiquement. La reconnaissance Vosk FR/EN est dans l'APK et fonctionne séparément hors ligne ; seul le texte transcrit est envoyé au serveur ORION.

## Sécurité
- API liée uniquement à `127.0.0.1:8001` par défaut.
- Authentification requise pour `/chat` et `/tasks/*`.
- Mot de passe haché avec scrypt ; sessions signées HMAC-SHA256 et révocables.
- Clé de chiffrement AES-256-GCM créée localement dans `data/security/` avec permissions restreintes.
- Ne pas exposer le port à un réseau local ou Internet. Pour un accès distant, configurer TLS et revoir les origines autorisées.
- Les anciennes données du dossier `data/` n'ont pas été incluses. Le ZIP initialise des fichiers JSON vides pour ne pas embarquer d'informations privées.

## Limites connues
- Les fichiers JSON de mémoire/contexte manipulés par `brain.py`, `context.py` et `memory.py` sont chiffrés AES-256-GCM avec migration et sauvegarde chiffrée. Les plans et demandes du planificateur sont aussi chiffrés.
- La base SQLite `data/memory_core/orion_memory.db` du module de mémoire historique reste en clair dans cette version ; ne pas considérer toutes les données mémoire comme chiffrées au repos.
- Les actions planifiées sont préparées et confirmées, mais aucun effet externe n'est exécuté automatiquement.
- Le serveur n'a pas été testé sur ton téléphone ; les essais locaux ci-dessous ne remplacent pas le test Termux réel.


## Correctif 3.0.1 — authentification et réactivité

- Le script `reset_orion_admin.py` permet de remplacer le mot de passe existant du compte admin. Il demande le secret deux fois sans l'afficher et ne supprime aucune base ni clé.
- Le démarrage utilise le port local 8002 par défaut (modifiable par `ORION_PORT`).
- Les déconnexions HTTP précoces sont gérées sans traceback `BrokenPipeError` bruyant.
- Le serveur journalise la durée des traitements de chat sans enregistrer les messages, mots de passe ou jetons.
- Le délai maximal d'attente de Qwen est ramené de 240 à 180 secondes; cela ne rend pas l'inférence elle-même plus rapide, mais évite une attente anormalement longue en cas de moteur bloqué.

Pour corriger un compte déjà créé, arrêter le serveur, se placer dans le dossier du serveur puis lancer `python reset_orion_admin.py`. Redémarrer ensuite avec `bash start_orion_termux.sh`. Ne supprimer aucun fichier de `data/`.
