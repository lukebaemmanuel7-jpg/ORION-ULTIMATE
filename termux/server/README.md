# ORION — modules serveur Termux

Ce répertoire contient l'API locale, l'index documentaire SQLite, l'extraction PDF/DOCX/TXT/HTML/CSV, le planificateur prudent et la passerelle de sécurité.

## Installation sur Termux

Depuis la racine du dépôt :

```sh
bash termux/widget/install.sh
```

L'installateur prépare Python et les dépendances nécessaires, installe les raccourcis Termux:Widget et crée le dossier privé `$HOME/.orion_runtime/data`.

Si le dépôt est dans `Download`, accorde d'abord l'accès au stockage avec `termux-setup-storage`. Le dépôt peut rester dans Download : les données privées ne sont pas enregistrées à côté des sources.

## Données et migration

Les données actives sont conservées dans :

```
$HOME/.orion_runtime/data/
├── security/       # comptes, clés de session et clé AES
├── task_engine/    # plans et approbations
├── memory/         # souvenirs personnels chiffrés
└── documents/
    ├── index/      # index SQLite
    └── originaux/  # copies originales importées
```

Les dossiers et fichiers privés sont protégés par les permissions Termux. Les souvenirs (titre, contenu, catégorie et source) ainsi que les passages documentaires sont chiffrés avec AES-256-GCM avant insertion dans SQLite. La conversation consulte les souvenirs et documents pertinents ; les commandes explicites « souviens-toi que », « retiens que » et « mémorise que » enregistrent le contenu demandé. À la première ouverture, les passages historiques en clair sont chiffrés ; si une donnée chiffrée ne peut pas être authentifiée, la migration s'arrête sans la remplacer.

Au premier démarrage, si l'ancienne API n'est pas active, `orion-start` lance `migrate_data.py`. Les bases SQLite sont copiées avec l'API de sauvegarde SQLite ; les fichiers originaux et les clés sont copiés sans supprimer l'ancien dossier `termux/server/data`. En cas de conflit de fichier, la copie historique est conservée sous un nom `.legacy-*`. Si une base privée active contient déjà des enregistrements et qu'une fusion pourrait mélanger des clés, l'ancien ensemble complet est isolé dans `$HOME/.orion_runtime/data/legacy_import/` ; aucune fusion automatique de bases chiffrées n'est tentée.

Pour une migration manuelle, arrête d'abord les services :

```sh
bash $HOME/.shortcuts/orion-stop
python "$ORION_ROOT/termux/server/migrate_data.py"
```

Ne supprime pas l'ancien dossier tant que les documents, comptes, clés et plans n'ont pas été vérifiés.

## Compte et sécurité

Avant le premier démarrage, renseigne dans `$HOME/.config/orion/orion.env` :
- `ORION_API_USERNAME` : nom du compte local ;
- `ORION_API_PASSWORD` : mot de passe d'au moins 12 caractères.

Le fichier de configuration est privé (permissions 600). Aucun mot de passe par défaut n'est fourni. L'API écoute uniquement sur `127.0.0.1:8002`, utilise des jetons HMAC signés, limite les tentatives de connexion et relaie le chat uniquement vers le moteur local `127.0.0.1:8080`.

Le contexte conversationnel est limité à cinq échanges par session, conservé en mémoire vive et supprimé à la déconnexion ou au redémarrage. Deux sessions du même compte ne partagent pas leur historique.

## API

- `GET /health`
- `POST /auth/login` avec `username` et `password`
- `POST /auth/logout` avec un jeton Bearer
- `POST /chat` avec `message` et un jeton Bearer
- `POST /memory/save`, `/memory/search`, `/memory/list`, `/memory/delete`
- `POST /documents/import`, `/documents/search`, `/documents/list`, `/documents/delete`
- `POST /tasks/plan`, `/tasks/list`, `/tasks/confirm`

L'import documentaire n'accepte que les fichiers situés dans le HOME Termux ou dans le stockage partagé autorisé. Les formats autorisés sont PDF, DOCX, TXT, HTML et CSV, avec une limite de 20 Mo. La suppression retire uniquement la copie privée d'ORION et son index ; le fichier source est conservé.

## Tests locaux, sans GitHub Actions

Depuis Termux :

```sh
cd "$ORION_ROOT/termux/server"
"$HOME/.orion_runtime/venv/bin/python" -m compileall -q modules api.py migrate_data.py
"$HOME/.orion_runtime/venv/bin/python" -m unittest discover -s tests -v
```

Ces contrôles peuvent être exécutés directement sur le téléphone sans consommer le quota de compilation GitHub. Ils ne remplacent pas encore un essai complet sur l'Infinix X6725.

## Limites connues

- Le stockage Termux et la mémoire Android ne sont pas encore synchronisés automatiquement.
- Les clés restent privées sur chaque installation ; une migration vers un autre téléphone doit passer par un export logique puis un rechiffrement.
- Le planificateur prépare et fait approuver des plans, mais n'exécute aucune action externe. Les actions externes ne sont jamais exécutées par l'API.
- La recherche web et la capture automatique de connaissances depuis Internet ne sont pas encore raccordées à cette API.
