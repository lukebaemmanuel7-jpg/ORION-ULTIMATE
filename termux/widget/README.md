# ORION — raccourcis Termux:Widget

Ce paquet ajoute une façon provisoire d'utiliser le serveur ORION directement dans Termux, sans ouvrir Termux et saisir les commandes à chaque session.

## Ce qui est fourni

- `ORION-START` : lance les commandes de serveurs configurées et vérifie les URL de santé.
- `ORION-CHAT` : ouvre une session conversationnelle dans le terminal du widget, via l'API compatible avec les routes `/auth/login` et `/chat`.
- `ORION-STATUS` : contrôle les points de santé HTTP et les PID gérés par le lanceur.
- `ORION-STOP` : demande l'arrêt des processus démarrés par le lanceur et libère le wakelock.
- Journaux sous `$HOME/.orion_runtime/logs`; PID sous `$HOME/.orion_runtime/pids`.

## Installation sur le téléphone

1. Installer Termux et l'extension Termux:Widget depuis une source compatible officielle. Les deux applications doivent provenir de la même source de distribution.
2. Dans Termux, placer le dossier `termux/widget` du dépôt sur le téléphone, puis exécuter :
   ```sh
   bash termux/widget/install.sh
   ```
3. Modifier `$HOME/.config/orion/orion.env` et renseigner les commandes exactes de démarrage du serveur existant :
   - `ORION_LLM_START_CMD` pour le serveur Qwen/llama.cpp (si nécessaire).
   - `ORION_API_START_CMD` pour l'API ORION.
   - `ORION_CONTROL_START_CMD` si les services de contrôle nécessitent un démarrage distinct.
4. Vérifier les URL de santé. Les valeurs initiales reflètent le déploiement récent documenté (API 8002, moteur 8080), mais elles sont configurables. Un ancien client ORION 3.0 utilisait l'API 8001 : ne pas mélanger les deux configurations.
5. Ajouter le widget Termux:Widget à l'écran d'accueil et sélectionner les raccourcis ORION.

## Sécurité et limites

- Aucun mot de passe n'est préconfiguré. Le mot de passe API est demandé dans le terminal si `ORION_API_PASSWORD` est vide. Le fichier de configuration est créé avec les droits privés du compte Termux.
- Ne publie jamais `orion.env`, les jetons, mots de passe ou journaux contenant des données privées.
- Les scripts ne devinent pas le nom des scripts serveur inconnus : les commandes de démarrage doivent être adaptées à l'installation réelle. C'est volontaire, afin d'éviter de lancer un mauvais fichier ou plusieurs instances.
- `ORION-STOP` ne peut arrêter que les processus dont le PID est suivi par le lanceur. Un service lancé indépendamment doit être arrêté avec sa propre commande.
- La conversation du widget est un client terminal, pas encore une interface graphique JARVIS complète. Le tableau de bord Android natif reste distinct.
- Android peut suspendre Termux en arrière-plan selon les réglages de batterie du téléphone. Le wakelock aide pendant l'exécution mais ne remplace pas les autorisations système.
- Ce mode Termux ne remplace pas le futur APK autonome/offline-first. Les fonctions Android natives (notifications, appels, SMS, réglages, accès aux autres applications) restent soumises aux API et permissions Android et ne deviennent pas disponibles dans Termux par magie.

## Contrat API attendu par le raccourci de conversation

- `POST /auth/login` avec `username` et `password`, réponse contenant `access_token`.
- `POST /chat` avec `Authorization: Bearer <token>` et `message`, réponse contenant `reply`.

Si le serveur actuel expose un autre contrat, adapter le client au vrai serveur plutôt que de supposer que les routes sont identiques.
