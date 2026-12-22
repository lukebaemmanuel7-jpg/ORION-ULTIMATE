# ORION — catalogue de modèles v1

## Objectif
Le catalogue décrit les modèles et leurs capacités sans confondre :
- un modèle connu dans la documentation ;
- un fichier réellement installé ;
- un fichier dont l'en-tête GGUF a été validé ;
- un fichier dont le SHA-256 a été recalculé et comparé à l'empreinte attendue ;
- un modèle compatible avec le matériel et le moteur courant.

Aucun modèle n'est ajouté automatiquement sur la seule base de son nom. Les modèles chinois, internationaux ou locaux doivent être inscrits individuellement avec une provenance, une licence, une quantification, une taille et des plateformes vérifiées.

## Contrat
Chaque entrée décrit l'identifiant, la famille, le nombre de paramètres, la quantification, le nom de fichier, la taille, le contexte maximal, la RAM minimale recommandée, les plateformes, architectures, backend, spécialités, rang qualitatif, licence, URL source, disponibilité locale et niveau d'intégrité.

Les niveaux d'intégrité :
- `UNVERIFIED` : entrée documentaire seulement, non sélectionnable.
- `HEADER_VALIDATED` : fichier local présent et format contrôlé.
- `CHECKSUM_VERIFIED` : SHA-256 obligatoire et comparé au contenu réel par le composant qui vérifie le fichier.

## Validation des imports locaux
`LocalModelCatalogFactory` refuse un fichier si :
- le fichier n'existe pas, est trop court ou n'a pas l'extension GGUF ;
- l'architecture est absente ;
- le magic GGUF ou la version (2 ou 3) est invalide ;
- le SHA-256 fourni est absent, mal formé ou ne correspond pas au contenu recalculé.

La famille, le nombre de paramètres, la quantification, la licence et les spécialités restent `unknown` ou limitées au chat général. Une empreinte calculée prouve l'identité du contenu vérifié, pas sa provenance, sa licence ni l'authenticité de l'éditeur.

## Manifeste local version 1
Un fichier `<modele.gguf>.orion.properties` peut déclarer les métadonnées vérifiées. `ModelManifestCodec` impose le schéma v1, une liste blanche stricte de clés, tous les champs obligatoires, des tâches connues, des valeurs numériques valides et une taille maximale de 16 Kio. Le codec recalcule lui-même le SHA-256 du GGUF avant de produire une entrée `CHECKSUM_VERIFIED`.

Si aucun manifeste n'existe, le fichier reste un modèle générique limité au chat général. Si un manifeste existe mais est invalide, le fichier est rejeté au lieu de masquer l'erreur en le reclassant comme modèle générique. Un manifeste est une déclaration locale, pas une preuve indépendante de licence ou de provenance : ces valeurs ne sont fiables que si elles ont été vérifiées par une source externe.

L'inventaire local lit le sidecar sans modifier le GGUF. Limites génériques : 32 fichiers, 2 Gio par fichier et 2 Gio de hachage cumulé par défaut. La bibliothèque Android passe un budget de hachage de 8 Gio, mais applique aussi un plafond de stockage de 8 Gio ou 20 % du volume, avec 512 Mio de réserve libre.

## Sélection
La sélection filtre d'abord les modèles selon l'installation, l'intégrité, la tâche, le contexte, le backend, la plateforme et l'architecture. Le broker de ressources vérifie ensuite la RAM réellement disponible et les limites thermiques. Un modèle trop volumineux est refusé même s'il est mieux classé.

Le catalogue ne télécharge, n'installe, ne supprime et ne charge aucun modèle. Il ne réalise aucun accès réseau. Le chargement reste la responsabilité du runtime après validation.

## Limites de cette étape
- Le contrat partagé et les tests sont ajoutés.
- Aucun catalogue prérempli n'est fourni : aucun fichier modèle supplémentaire n'a été inspecté dans cette branche.
- Android possède désormais une bibliothèque multi-modèles séparée dans `filesDir/models/library`, un import non destructif, une liste et une activation explicite vers le slot actif historique. Un seul modèle peut être chargé à la fois. Le dossier exportable `data/models`, les manifestes personnalisés et le routage automatique par spécialité restent à intégrer.
- Les tests JUnit ne sont pas exécutés dans cet environnement; build Android et tests sur Infinix restent NOT TESTED.
