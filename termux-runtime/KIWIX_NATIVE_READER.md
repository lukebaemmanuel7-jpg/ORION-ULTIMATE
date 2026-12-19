# Bibliothèque ZIM native d'ORION

## Principe
Kiwix/OPDS est une source de découverte et d'acquisition uniquement. Les archives vérifiées sont conservées dans `data/library/KNOWLEDGE/Books/kiwix`, sous le référentiel documentaire ORION. ORION ne lance pas `kiwix-serve` et n'a pas besoin de l'application Kiwix pour lire les archives.

Le lecteur local `python-libzim` ouvre les fichiers ZIM et utilise leur index de recherche lorsqu'il existe. Les articles sont extraits à la demande en texte brut, avec une limite de taille, sans exécuter le HTML embarqué. La recherche n'est donc pas garantie pour une archive qui ne contient pas d'index de recherche.

## Installation Termux
Sur Android, les roues libzim publiées prennent en charge les ABI ARM64-v8a et x86_64 avec CPython 3.13 ou supérieur. Vérifier la compatibilité réelle de la version Python et de l'appareil avant de compter sur le lecteur natif.

Depuis le dossier `termux-runtime` :

```bash
bash install_orion_termux.sh --install --kiwix
```

L'option est facultative. Sans libzim, le runtime ORION démarre normalement, mais la lecture et la recherche ZIM affichent une indisponibilité explicite. Aucun serveur Kiwix n'est lancé en secours.

## Sélection et acquisition automatiques
- Le sélecteur CORE compare les 30 disciplines du référentiel de couverture aux sujets déjà enregistrés.
- Il classe les ressources selon les disciplines manquantes, la langue (français prioritaire, anglais en second), les métadonnées et la taille.
- Il écarte les doublons, les langues hors priorité, les tailles inconnues/non vérifiables, les archives sans SHA-256 officiel et les ressources refusées par la politique de sécurité.
- Les téléchargements sont strictement séquentiels et reprenables.
- Une confirmation globale est demandée au lancement depuis l'interface. Aucun accord individuel n'est demandé pour chaque archive sélectionnée.
- Le plafond cumulatif de 2 Gio s'applique à toutes les acquisitions Kiwix, automatiques comme manuelles. L'espace libre local est aussi vérifié avant chaque acquisition.
- Chaque archive est vérifiée par SHA-256 et par sa signature ZIM avant d'être enregistrée dans le manifeste ORION.

Le sélecteur ne télécharge pas en tâche de fond. Une nouvelle acquisition exige une action explicite dans l'interface.

## Routes CORE
- `knowledge.kiwix.catalogue` : découverte OPDS.
- `knowledge.kiwix.auto_acquire` : sélection et acquisition séquentielles.
- `knowledge.kiwix.download` : acquisition manuelle approuvée.
- `knowledge.kiwix.open` : vérification et ouverture native d'une archive.
- `knowledge.kiwix.search` : recherche locale dans les index ZIM.
- `knowledge.kiwix.article` : lecture textuelle bornée d'un article.

Les routes de lecture restent locales et passent par CORE. PRIVATE n'est jamais utilisé pour stocker les archives documentaires.
