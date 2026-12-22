# Point de sauvegarde ORION — fusion sélective React
Date : 2026-12-19

## Référence exacte
- Dépôt : `lukebaemmanuel7-jpg/ORION-ULTIMATE`
- Branche de sauvegarde : `integration/orion-selective-web-fusion-20261219`
- Branche de base préservée : `fix/orion-systematic-stabilization-20261218`
- Pull request brouillon : https://github.com/lukebaemmanuel7-jpg/ORION-ULTIMATE/pull/76
- Dernier état validé au moment de ce point : client Web React isolé, sans connexion CORE.

## Éléments sauvegardés
- Dossier `web-client/` : configuration Vite/React/TypeScript, interface responsive, navigation, emblème, thèmes, modal, toast, documentation.
- `docs/ORION_PACKAGE/05_FUSION_SELECTIVE_REACT.md` : architecture de fusion, constats de compatibilité, garde-fous et étapes restantes.

## Décisions à préserver
1. Le CORE canonique Android/Termux reste l'autorité unique.
2. Ne pas importer l'orchestrateur React parallèle ni son exécution `Promise.all`.
3. Ne pas reprendre `localStorage` pour les données métier/personnelles.
4. Le client Web est une couche de présentation uniquement et indique que le CORE n'est pas connecté.
5. Le serveur Web Termux existant est le backend cible ; il faut étudier un service statique même origine sécurisé avant raccordement.
6. Ne pas dupliquer les capacités natives déjà présentes : recherche Wikipédia FR, extraction Office et sauvegarde transactionnelle.
7. L'interopérabilité des sauvegardes ORIONBK1 reste à prouver par des tests croisés.

## État de validation
- Fichiers publiés sur la branche d'intégration.
- PR #76 ouverte en brouillon, non fusionnée.
- GitHub a signalé `mergeable=false` lors du contrôle.
- Aucun build Vite, test automatique, compilation Android, test Termux ou validation sur Infinix n'a été exécuté pour cette tranche.

## Reprise du travail
Reprendre depuis cette branche et commencer par revoir le diff de la PR #76, puis établir les tests de compilation du client Web et concevoir le raccordement même origine authentifié au serveur Termux. Ne pas fusionner dans la branche de base avant revue et validations.
