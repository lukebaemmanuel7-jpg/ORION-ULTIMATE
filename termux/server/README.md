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
├── conversations/  # historique chiffré par compte
├── inbox/          # zone temporaire privée pour les imports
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

Le contexte actif est isolé par jeton de session et limité à cinq échanges. En complément, un historique persistant chiffré AES-256-GCM est conservé par compte (200 messages maximum), consultable et effaçable depuis l’interface. La déconnexion révoque le jeton ; elle ne supprime pas l’historique persistant.

## API

- `GET /health`
- `POST /auth/login` avec `username` et `password`
- `POST /auth/logout` avec un jeton Bearer
- `POST /chat` avec `message` et un jeton Bearer ; `/chat/history` et `/chat/clear` pour consulter/effacer l’historique authentifié
- `POST /memory/save`, `/memory/search`, `/memory/list`, `/memory/export`, `/memory/import`, `/memory/delete`
- `POST /knowledge/save`, `/knowledge/search`, `/knowledge/list`, `/knowledge/export`, `/knowledge/import`, `/knowledge/delete`
- `POST /documents/import` (chemin Termux) et `/documents/upload` (fichier base64, 20 Mio maximum), `/documents/search`, `/documents/list`, `/documents/delete`
- `POST /web/search` : recherche DuckDuckGo à la demande ; le chat déclenche aussi une recherche si l’utilisateur demande explicitement de chercher sur Internet
- `POST /translate` : traduction français/anglais par le moteur GGUF local
- `POST /tasks/plan`, `/tasks/list`, `/tasks/confirm`

L'import documentaire n'accepte que les fichiers situés dans le HOME Termux ou dans le stockage partagé autorisé. Les formats autorisés sont PDF, DOCX, TXT, HTML et CSV, avec une limite de 20 Mo. La suppression retire uniquement la copie privée d'ORION et son index ; le fichier source est conservé.

## Tests locaux, sans GitHub Actions

Depuis Termux, après le premier démarrage/migration :

```sh
bash "$ORION_ROOT/termux/server/check.sh"
```

Le script utilise le venv privé et exécute la vérification syntaxique puis toute la suite de tests.

Ces contrôles peuvent être exécutés directement sur le téléphone sans consommer le quota de compilation GitHub. Ils ne remplacent pas encore un essai complet sur l'Infinix X6725.

## Limites connues

- Les souvenirs personnels et la base de connaissances peuvent être fusionnés séparément entre APK et Termux depuis l'écran Mémoire de l'APK après authentification. Les fusions sont par lots, locales (HTTP loopback uniquement), non destructives et limitées aux 500 entrées exportées les plus récentes côté Termux ; l'historique conversationnel reste séparé. Les métadonnées déjà présentes côté Termux sont préservées pour les doublons.
- Les clés restent privées sur chaque installation ; une migration vers un autre téléphone doit passer par un export logique puis un rechiffrement.
- Le planificateur prépare et fait approuver des plans, mais n'exécute aucune action externe. Les actions externes ne sont jamais exécutées par l'API.
- La recherche Web est déclenchée à la demande ; ses résultats peuvent être enregistrés manuellement dans la base de connaissances chiffrée, séparée des souvenirs personnels. Le chat recherche dans cette base. La collecte périodique automatique de connaissances depuis Internet n’est pas activée.
- La traduction français↔anglais utilise le modèle GGUF local ; elle n’est donc pas disponible si le moteur n’est pas chargé.

## Interface Web mobile Termux

Le serveur `web_ui.py` expose l'interface statique de `web/` uniquement sur loopback et relaie les routes `/api/*` à l'API ORION locale. Les appels navigateur et API partagent donc la même origine ; aucun CORS n'est nécessaire. Le serveur ajoute des en-têtes de sécurité, désactive l'indexation des répertoires et limite les requêtes JSON à 64 Kio (28 Mio pour l'upload base64).

Fonctions UI présentes : conversation avec historique chiffré persistant et effacement explicite, dictée et synthèse vocale via WebSpeech si prises en charge, ajout/recherche/liste/suppression de souvenirs, import de fichiers via sélecteur Android ou chemin Termux (20 Mio maximum), recherche Web avec sauvegarde manuelle des résultats dans l'onglet Connaissances séparé, consultation/recherche/suppression de ces références, traduction français-anglais via moteur local, recherche/liste/suppression de documents, création/liste/approbation de plans. Les routes backend restent la source de vérité et exigent un jeton Bearer.

Non encore fournis : exécution d'actions externes et parité avec les fonctions Android natives de l'APK. L'interface ne doit pas annoncer ces fonctions comme actives.

Le lanceur vérifie l'endpoint même origine `/api/health` avant de considérer l'interface opérationnelle ; une simple page HTML servie par un ancien serveur statique ne suffit pas.


## Maintenance périodique (veille et documents)

Le processus `maintenance.py` est lancé par `orion-start` et arrêté par `orion-stop`. Il vérifie toutes les six heures si un cycle hebdomadaire est dû. Au premier démarrage, il effectue un cycle immédiat. L'état du calendrier est conservé dans `$HOME/.orion_runtime/data/maintenance/state.json`.

- Scan limité au dossier `$HOME/storage/shared/Documents` par défaut, profondeur maximale 3, 40 fichiers par cycle, formats PDF/DOCX/TXT/HTML/CSV, 20 Mio maximum par fichier. Les dossiers cachés et liens symboliques sont ignorés.
- Les dossiers de scan supplémentaires doivent être explicitement déclarés dans `ORION_SCAN_DIRS`, séparés par le séparateur de chemins du système. Seuls les sous-dossiers du HOME Termux ou du stockage partagé Android sont acceptés ; le HOME et la racine du stockage partagé ne sont pas des cibles autorisées.
- Veille Web hebdomadaire sur les sujets configurés dans `ORION_WEEKLY_RESEARCH_TOPICS` (séparés par des points-virgules). Les extraits des résultats DuckDuckGo sont enregistrés dans la base chiffrée Connaissances, avec leur URL et une mention indiquant qu'ils doivent être vérifiés. ORION ne télécharge pas ni n'aspire automatiquement les pages Web.
- Le cycle est limité à cinq sujets, quatre résultats par sujet et 40 documents locaux. Sans accès Internet, la veille échoue sans bloquer l'API ou l'interface ; le journal est dans `$HOME/.orion_runtime/logs/maintenance.log`.
- L'indexation documentaire est dédupliquée par l'empreinte du fichier. Les originaux restent dans le HOME privé Termux ; les fichiers sources du téléphone ne sont ni déplacés ni supprimés.

Pour désactiver la collecte Web, définis `ORION_WEEKLY_RESEARCH_TOPICS=""`. Pour désactiver le scan, définis `ORION_SCAN_DIRS=""`. Le processus ne peut fonctionner que tant que Termux n'est pas arrêté par Android ; le système peut suspendre les applications en arrière-plan.
