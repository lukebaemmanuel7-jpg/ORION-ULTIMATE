# ORION BRIDGE

**Version initiale : 0.1.0 — diagnostic local en lecture seule**

ORION BRIDGE est un petit outil Python destiné à être lancé par l'utilisateur dans Termux, sur le téléphone qui héberge ORION. Il produit un état technique compréhensible sans ouvrir de terminal distant et sans exécuter de commandes système.

## Ce que fait cette version

- vérifie la présence de quelques fichiers ORION connus ;
- calcule leur taille et leur empreinte SHA-256, sans afficher leur contenu ;
- compte les fichiers visibles dans les dossiers de code autorisés ;
- teste uniquement les points de santé locaux `127.0.0.1:8002/health` et `127.0.0.1:8080/health` ;
- affiche un rapport JSON ; l'enregistrement est facultatif.

## Ce qu'elle ne fait volontairement pas

- aucun serveur HTTP, socket d'écoute ou accès depuis Internet ;
- aucune commande shell, installation, suppression ou modification du code ;
- aucune lecture de mot de passe, jeton, clé secrète, base SQLite, conversation ou modèle GGUF ;
- aucun redémarrage de processus et aucune modification de configuration.

## Installation dans Termux

Copier `bridge.py` dans le dossier racine de l'installation ORION, puis exécuter :

```sh
python bridge.py --root .
```

Pour enregistrer également un rapport local :

```sh
python bridge.py --root . --save-report
```

Le rapport enregistré se trouve dans `bridge_reports/latest.json`. Il ne contient ni secret ni contenu de conversation.

## Étapes prévues

1. **0.1 — Diagnostic sûr** : cette version.
2. **0.2 — Inventaire approfondi** : cartographie des modules et dépendances, toujours sans toucher aux données.
3. **0.3 — Préparation de correctifs** : génération de patchs dans un espace séparé, sans application automatique.
4. **0.4 — Application contrôlée** : sauvegarde, aperçu du diff, confirmation explicite et vérification après changement.

Les versions futures conserveront le principe : périmètre limité au projet, aucune exposition réseau et validation humaine avant toute écriture sensible.
