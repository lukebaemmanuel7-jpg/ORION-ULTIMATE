# ORION — catalogue de modèles v1

## Objectif
Le catalogue décrit les modèles et leurs capacités sans confondre :
- un modèle connu dans la documentation ;
- un fichier réellement installé ;
- un fichier dont l'en-tête GGUF a été validé ;
- un fichier dont le SHA-256 a été vérifié ;
- un modèle compatible avec le matériel et le moteur courant.

Aucun modèle n'est ajouté automatiquement sur la seule base de son nom. Les modèles chinois, internationaux ou locaux doivent être inscrits individuellement avec une provenance, une licence, une quantification, une taille et des plateformes vérifiées.

## Contrat
Chaque entrée décrit l'identifiant, la famille, le nombre de paramètres, la quantification, le nom de fichier, la taille, le contexte maximal, la RAM minimale recommandée, les plateformes, architectures, backend, spécialités, rang qualitatif, licence, URL source, disponibilité locale et niveau d'intégrité.

Les niveaux d'intégrité :
- `UNVERIFIED` : entrée documentaire seulement, non sélectionnable.
- `HEADER_VALIDATED` : fichier local présent et format contrôlé.
- `CHECKSUM_VERIFIED` : SHA-256 obligatoire et contrôlé par le composant qui importe ou vérifie le fichier.

## Sélection
La sélection filtre d'abord les modèles selon l'installation, l'intégrité, la tâche, le contexte, le backend, la plateforme et l'architecture. Le broker de ressources vérifie ensuite la RAM réellement disponible et les limites thermiques. Un modèle trop volumineux est refusé même s'il est mieux classé.

Le catalogue ne télécharge, n'installe, ne supprime et ne charge aucun modèle. Il ne réalise aucun accès réseau. Le chargement reste la responsabilité du runtime après validation.

## Limites de cette étape
- Le contrat partagé et les tests sont ajoutés.
- Aucun catalogue prérempli n'est fourni : aucun fichier modèle supplémentaire n'a été inspecté dans cette branche.
- L'écran de gestion des modèles, le scan du dossier `data/models`, les empreintes SHA-256 à l'import, le déchargement automatique et le routage par spécialité dans l'application restent à intégrer.
- Les tests JUnit ne sont pas exécutés dans cet environnement; build Android et tests sur Infinix restent NOT TESTED.
