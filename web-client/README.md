# ORION Web Client

Client React de présentation extrait sélectivement du portage Web ORION.

## État actuel

Cette première tranche contient :
- une navigation responsive ;
- l'emblème vectoriel ORION ;
- quatre thèmes visuels ;
- des primitives de dialogue et de notification ;
- un écran d'état indiquant explicitement que le CORE n'est pas connecté.

## Frontières de sécurité et d'architecture

- Ce client ne possède pas de CORE, d'orchestrateur, de mémoire ou de stockage métier.
- Aucun jeton, secret ou fait personnel n'est enregistré dans le navigateur.
- Aucun appel réseau ou endpoint backend n'est configuré.
- Aucune mission, recherche, écriture mémoire ou commande Termux ne peut être exécutée depuis cette tranche.
- La connexion future devra utiliser un contrat explicite fourni par le CORE canonique, avec permissions, limites, erreurs et états vérifiables.
- L'exécution séquentielle reste une règle du CORE ; l'interface ne doit jamais planifier ou paralléliser des tâches.

## Lancer localement

```sh
cd web-client
npm install
npm run dev
```

Le projet nécessite Node.js et npm. Les tests de compilation et l'exécution navigateur restent à effectuer.
