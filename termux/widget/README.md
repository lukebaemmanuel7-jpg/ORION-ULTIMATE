# ORION — démarrage en un toucher avec Termux:Widget

Cette couche fournit un point d’entrée mobile ORION via Termux:Widget. Le raccourci démarre les services locaux, détecte les ressources et ouvre l’interface Web dédiée ; il partage l’API, les documents, la mémoire et l’historique du backend Termux.

## Raccourcis installés

- `orion-start` — détecte l’appareil, choisit un profil RAM/CPU, démarre le moteur GGUF si disponible et si la mémoire semble suffisante, démarre l’API et l’interface ORION dédiée.
- `orion-chat` — client de conversation terminal si l'API expose les routes documentées ci-dessous.

Dans `orion-chat`, les commandes locales disponibles sont :
- `/remember <texte>` : enregistrer explicitement un souvenir ;
- `/memory <question>` : rechercher dans la mémoire ;
- `/memories` : lister les souvenirs ;
- `/forget <id>` : supprimer un souvenir ;
- `/import <chemin>` : importer un PDF, DOCX, TXT, HTML ou CSV depuis HOME ou le stockage partagé ;
- `/doc <question>` : rechercher dans les documents importés ;
- `/documents` : lister les documents ;
- `/delete-doc <id>` : supprimer la copie ORION et son index, sans toucher au fichier source ;
- `/plan <demande>` : créer un plan de tâche ;
- `/tasks` : lister les plans ;
- `/approve <id>` : approuver les étapes signalées, sans exécuter d'action externe ;
- `/quit` : fermer la session et révoquer le jeton.
- `orion-status` — état des services, ressources et PID.
- `orion-doctor` — diagnostic des fichiers, dépendances Python, modèles et endpoints.
- `orion-voice` — boucle vocale facultative via Termux:API (reconnaissance puis synthèse), si les composants sont installés.
- `orion-stop` — arrête les processus suivis sans effacer les données.

Les données privées sont dans `$HOME/.orion_runtime/data`; les journaux sont dans `$HOME/.orion_runtime/logs`; les PID dans `$HOME/.orion_runtime/pids`. Les souvenirs personnels et la base de connaissances peuvent être fusionnés à la demande avec leurs bases Android respectives depuis l'écran Mémoire de l'APK, après authentification locale ; le transfert est limité au serveur loopback, les doublons ne remplacent pas les entrées Termux et l'historique des conversations n'est pas partagé. Chaque export Termux est limité aux 500 éléments les plus récents. La configuration privée est dans `$HOME/.config/orion/orion.env`.

## Installation / mise à jour

Pour mettre à jour uniquement les fichiers Termux depuis le dépôt GitHub, sans toucher aux fichiers Android ni aux données, depuis la racine d'un clone Git du dépôt :

```sh
bash termux/update_termux.sh
```

Le script sauvegarde les sources Termux locales dans `$HOME/.orion_runtime/backups` (en excluant les bases, modèles GGUF et données), récupère la branche de consolidation et met à jour uniquement `termux/server` et `termux/widget`. Les fichiers de données non suivis restent en place.

## Installation manuelle

1. Installe Termux et Termux:Widget depuis une même source de distribution.
2. Dans Termux, accorde l'accès au stockage si le projet est dans Download :
   `termux-setup-storage`
3. Place le dépôt/la branche consolidée sur le téléphone. Depuis le dossier du dépôt :
   `bash termux/widget/install.sh`
4. Ouvre `$HOME/.config/orion/orion.env` et règle `ORION_ROOT` sur le chemin absolu de la racine du dépôt ORION. Le lanceur utilise d'abord `termux/server/api.py` si ce fichier existe, sinon il respecte le `server.py` historique présent à la racine.
5. Configure `ORION_API_PASSWORD` avec un mot de passe d'au moins 12 caractères. Le fichier de configuration est privé (permissions 600). Les dépendances Python sont installées dans `$HOME/.orion_runtime/venv` ; le serveur et les diagnostics utilisent cet environnement.
6. Si besoin, règle `ORION_MODEL_PATH` et `ORION_LLM_BIN`. L’interface est versionnée dans `termux/server/web/` et lancée par `web_ui.py` ; aucun `ORION_UI_DIR` ni fichier HTML arbitraire n’est nécessaire.
7. Ajoute le widget Termux:Widget à l'écran d'accueil et choisis le raccourci `orion-start`.

## État de l’interface du raccourci

Une interface mobile dédiée est maintenant présente et raccordée aux routes Termux : conversation, mémoire, documents, recherche Web, traduction locale, tâches, historique chiffré, dictée et lecture vocale optionnelles. Elle reste une interface Web dans le navigateur, et non un APK natif. Les fonctions qui dépendent de WebSpeech ou du moteur GGUF restent conditionnelles.

Critères d'acceptation du raccourci final :
- un seul toucher depuis l'écran d'accueil démarre ou réutilise les services sans doublons, puis ouvre directement l'interface ORION ;
- une interface mobile dédiée, avec conversation, historique, mémoire, documents, recherche Web, traduction et tâches, et non un terminal ;
- authentification locale sûre et gestion propre de la session ;
- voix entrée/sortie via les capacités disponibles sur Android/Termux, avec indication claire si une permission ou l'application compagnon manque ;
- connexion réelle de chaque écran aux routes API correspondantes ; aucun bouton fictif ;
- recherche Web et traduction raccordées ;
- fonctionnement hors ligne des capacités locales et indication explicite des fonctions nécessitant Internet ;
- comportement adapté à la RAM du Infinix X6725, avec chargement du GGUF à la demande et arrêt propre ;
- critères de parité documentés avec l'APK. Les fonctions Android natives qui ne sont pas accessibles depuis Termux doivent être fournies par Termux:API ou réservées à l'APK, sans prétendre qu'elles sont déjà disponibles.

Les scripts de démarrage et d'arrêt enregistrent désormais le PID ainsi que l'heure de démarrage du processus issue de `/proc/<pid>/stat`. Cela permet de reconnaître un PID périmé ou réutilisé et d'éviter d'envoyer un signal à un processus sans rapport avec ORION.

## Configuration de référence

```sh
ORION_ROOT="$HOME/storage/downloads/ORION-ULTIMATE-3.0-TERMUX/ORION-ULTIMATE-3.0-TERMUX"
ORION_API_URL="http://127.0.0.1:8002"
ORION_API_USERNAME="admin"
ORION_API_PASSWORD="" # définis un mot de passe fort (12 caractères minimum) avant le premier démarrage
ORION_API_HEALTH_URL="http://127.0.0.1:8002/health"
ORION_LLM_HEALTH_URL="http://127.0.0.1:8080/health"
ORION_UI_URL="http://127.0.0.1:8788/"
ORION_MODEL_PATH=""
ORION_LLM_BIN=""
ORION_UI_DIR=""
ORION_CONTROL_SCRIPT=""
ORION_CONTROL_HEALTH_URL=""
```

Ne remplace pas le contenu du fichier de configuration par cet exemple : adapte seulement les valeurs nécessaires. Garde les droits privés (`chmod 600 ~/.config/orion/orion.env`). Ne place jamais de mot de passe, jeton ou clé dans le dépôt Git.

## Adaptation aux ressources

Le lanceur lit `MemAvailable`, l'architecture et le nombre de CPU. Il réduit le contexte et le nombre de threads quand la mémoire disponible baisse. Il ne charge le modèle que si la mémoire disponible dépasse une estimation prudente basée sur la taille du GGUF. Les seuils sont des garde-fous heuristiques, pas une mesure parfaite de la mémoire réellement requise par chaque modèle. Pour un autre téléphone, le profil est recalculé au démarrage.

## Contrats attendus / limites actuelles

- API : le lanceur attend `GET /health`, `POST /auth/login`, `POST /auth/logout` et `POST /chat` sur le port 8002. Le serveur fourni est lié à `127.0.0.1` uniquement. Le compte initial n'est créé que si `ORION_API_PASSWORD` est configuré (12 caractères minimum).
- LLM : llama.cpp `llama-server` sur `127.0.0.1:8080`, endpoint `/health`.
- UI : `termux/server/web/` servi par `web_ui.py` sur le port 8788, avec proxy loopback vers l’API. Routes UI : conversation, historique, mémoire, documents, tâches, recherche Web et traduction.
- `orion-chat` transmet le mot de passe et le jeton par l’entrée standard, puis révoque la session à la sortie. Le contexte actif est isolé par session ; l’interface Web conserve en plus jusqu’à 200 messages chiffrés par compte.
- La voix nécessite le paquet Termux:API dans Termux ainsi que l’application compagnon Termux:API et les permissions microphone. Elle ne fournit pas une écoute permanente en arrière-plan.
- Le service de contrôle facultatif peut être démarré en configurant explicitement `ORION_CONTROL_SCRIPT` et `ORION_CONTROL_HEALTH_URL`; aucun script inconnu n’est lancé automatiquement.
- Les fonctions Android natives de l'APK (notifications système, contrôle d'autres applications, permissions, services Android) ne deviennent pas disponibles dans Termux sans une intégration explicite via Termux:API ou un pont Android.
- La dictée et la synthèse vocale Web dépendent du navigateur Android ; le raccourci `orion-voice` utilise Termux:API séparément. La mémoire documentaire, la traduction et la recherche Web sont raccordées à l’API/UI, sous réserve des permissions, d’Internet ou du moteur GGUF.
- Android peut arrêter Termux en arrière-plan. Le wakelock aide pendant une session mais ne garantit pas un service permanent.

## Vérification avant usage

Lance `orion-doctor`, puis `orion-start`, puis `orion-status`. Vérifie les journaux. Il faut encore exécuter ces tests sur le téléphone réel : aucune compilation, aucun test d'intégration ni aucune validation appareil ne sont déclarés réussis par le simple ajout de ces scripts.

## Interface mobile ORION disponible dans le dépôt

Le dossier `termux/server/web/` contient une interface Web mobile en français : conversation avec historique persistant, dictée vocale du navigateur, lecture vocale optionnelle, mémoire personnelle, base de connaissances séparée, documents avec sélecteur Android, recherche Web, traduction locale et planification des tâches. `web_ui.py` sert ces fichiers sur `127.0.0.1:8788` et relaie les appels `/api/*` vers l'API sur `127.0.0.1:8002` depuis le serveur local. Ce proxy de même origine évite d'activer CORS ou d'exposer l'API sur le réseau.

Le lanceur `orion-start` démarre maintenant cette interface dédiée au lieu de chercher un `index.html` arbitraire. Le navigateur Android s'ouvre sur `ORION_UI_URL` après démarrage si le service répond. La session utilise `sessionStorage`; la déconnexion révoque le jeton côté API.

Limites actuelles : la voix dépend des API WebSpeech et des permissions du navigateur ; la recherche Web nécessite Internet ; la traduction nécessite le moteur GGUF local ; le planificateur n’exécute aucune action externe. La parité avec les fonctions natives de l’APK et la validation sur appareil restent à faire.

- Le démarrage vérifie désormais `ORION_UI_URL/api/health` au lieu de se contenter de tester la page d'accueil : l'interface et son proxy API doivent répondre avant l'ouverture du navigateur.


## Veille et indexation périodiques

Le raccourci démarre également le worker de maintenance hebdomadaire. Pour autoriser l'indexation du dossier Documents Android, exécute une fois `termux-setup-storage` et accepte l'autorisation Android. Le dossier par défaut est `$HOME/storage/shared/Documents`.

Les sujets Web et dossiers surveillés sont réglables dans `$HOME/.config/orion/orion.env` via `ORION_WEEKLY_RESEARCH_TOPICS` et `ORION_SCAN_DIRS`. Mets l'une de ces valeurs à vide pour désactiver la collecte correspondante. Les cycles sont limités et les fichiers sources ne sont jamais modifiés.

Pour lancer manuellement un cycle immédiat :
```sh
"$HOME/.orion_runtime/venv/bin/python" "$ORION_ROOT/termux/server/maintenance.py" --once --force
```

Les journaux sont disponibles dans `$HOME/.orion_runtime/logs/maintenance.log`. La maintenance périodique fonctionne uniquement lorsque Termux reste actif ; Android peut suspendre ou arrêter le processus en arrière-plan.
