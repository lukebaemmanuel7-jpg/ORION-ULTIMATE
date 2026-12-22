# Client Web secondaire — état et frontières

Le sous-projet `web-client/` est conservé dans la branche unifiée comme client de présentation React/Vite indépendant.

## État
- Navigation responsive, emblème, thèmes, modales et état de connexion.
- Il n'embarque aucun CORE, orchestrateur, mémoire ou stockage métier.
- Il n'a aucun endpoint backend configuré et n'exécute aucune mission.
- Il est distinct du client Web principal à la racine (`src/`).

## Règle d'intégration
Ne pas démarrer ni publier ce sous-projet comme interface ORION opérationnelle avant de le raccorder au contrat réel du CORE. Ne pas ajouter de stockage personnel en clair dans le navigateur. Toute action doit être soumise au CORE avec autorisations, limites et état vérifiable. La navigation et les thèmes peuvent être réutilisés sans reprendre un deuxième orchestrateur.
