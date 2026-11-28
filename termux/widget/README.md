# ORION — démarrage en un toucher avec Termux:Widget

Cette couche fournit un lanceur centralisé pour le projet ORION Termux déjà présent sur le téléphone. Elle ne prétend pas transformer automatiquement le backend existant en toutes les fonctions de l'APK : elle démarre les services réellement présents, détecte les ressources et expose les diagnostics.

## Raccourcis installés

- `orion-start` — détecte l'appareil, choisit un profil RAM/CPU, démarre le moteur GGUF si disponible et si la mémoire semble suffisante, démarre l'API et sert l'interface Web trouvée.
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

Les données privées sont dans `$HOME/.orion_runtime/data`; les journaux sont dans `$HOME/.orion_runtime/logs`; les PID dans `$HOME/.orion_runtime/pids`. La configuration privée est dans `$HOME/.config/orion/orion.env`.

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
6. Si besoin, règle `ORION_MODEL_PATH`, `ORION_LLM_BIN` et `ORION_UI_DIR`. Le lanceur cherche automatiquement un GGUF et un `index.html` dans les emplacements connus, mais une configuration explicite est préférable.
7. Ajoute le widget Termux:Widget à l'écran d'accueil et choisis le raccourci `orion-start`.

## Cible obligatoire avant livraison du raccourci ORION

Le raccourci Termux:Widget est le point d'entrée provisoire, mais il ne constitue pas à lui seul l'application ORION complète. Le lanceur démarre les services disponibles puis ouvre l'URL de l'interface dans le navigateur Android. Il ne faut donc pas présenter cette étape comme une expérience finale tant que l'interface mobile n'est pas livrée et raccordée.

Critères d'acceptation du raccourci final :
- un seul toucher depuis l'écran d'accueil démarre ou réutilise les services sans doublons, puis ouvre directement l'interface ORION ;
- une interface mobile dédiée, avec conversation, historique, mémoire, documents, tâches et paramètres, et non un terminal ;
- authentification locale sûre et gestion propre de la session ;
- voix entrée/sortie via les capacités disponibles sur Android/Termux, avec indication claire si une permission ou l'application compagnon manque ;
- connexion réelle de chaque écran aux routes API correspondantes ; aucun bouton fictif ;
- recherche Web et traduction raccordées avant de les annoncer comme disponibles ;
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
- UI : un `index.html` existant, servi sur le port 8788.
- `orion-chat` transmet le mot de passe et le jeton par l'entrée standard, puis révoque la session à la sortie. L'historique est isolé par session, limité à cinq échanges et conservé uniquement en mémoire vive.
- La voix nécessite le paquet Termux:API dans Termux ainsi que l’application compagnon Termux:API et les permissions microphone. Elle ne fournit pas une écoute permanente en arrière-plan.
- Le service de contrôle facultatif peut être démarré en configurant explicitement `ORION_CONTROL_SCRIPT` et `ORION_CONTROL_HEALTH_URL`; aucun script inconnu n’est lancé automatiquement.
- Les fonctions Android natives de l'APK (notifications système, contrôle d'autres applications, permissions, services Android) ne deviennent pas disponibles dans Termux sans une intégration explicite via Termux:API ou un pont Android.
- La reconnaissance vocale, la synthèse vocale, la mémoire documentaire, la traduction, la recherche Web et la sauvegarde ne sont opérationnelles que si les modules correspondants existent et sont reliés au backend/UI du projet. Les raccourcis seuls ne peuvent pas les inventer.
- Android peut arrêter Termux en arrière-plan. Le wakelock aide pendant une session mais ne garantit pas un service permanent.

## Vérification avant usage

Lance `orion-doctor`, puis `orion-start`, puis `orion-status`. Vérifie les journaux. Il faut encore exécuter ces tests sur le téléphone réel : aucune compilation, aucun test d'intégration ni aucune validation appareil ne sont déclarés réussis par le simple ajout de ces scripts.

## Interface mobile ORION disponible dans le dépôt

Le dossier `termux/server/web/` contient une interface Web mobile en français : conversation, dictée vocale du navigateur, lecture vocale optionnelle, mémoire, documents et planification des tâches. `web_ui.py` sert ces fichiers sur `127.0.0.1:8788` et relaie les appels `/api/*` vers l'API sur `127.0.0.1:8002` depuis le serveur local. Ce proxy de même origine évite d'activer CORS ou d'exposer l'API sur le réseau.

Le lanceur `orion-start` démarre maintenant cette interface dédiée au lieu de chercher un `index.html` arbitraire. Le navigateur Android s'ouvre sur `ORION_UI_URL` après démarrage si le service répond. La session utilise `sessionStorage`; la déconnexion révoque le jeton côté API.

Limites actuelles : l'import documentaire demande le chemin local du fichier ; la recherche Web et la traduction ne sont pas encore raccordées à cette interface ; la voix dépend des API WebSpeech disponibles dans le navigateur. Le backend ne fournit pas d'historique persistant de conversation et le planificateur n'exécute aucune action externe. Ces limites ne doivent pas être masquées dans la présentation.

- Le démarrage vérifie désormais `ORION_UI_URL/api/health` au lieu de se contenter de tester la page d'accueil : l'interface et son proxy API doivent répondre avant l'ouverture du navigateur.
