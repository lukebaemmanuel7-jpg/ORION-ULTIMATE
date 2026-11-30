# ORION — exécution des sauvegardes incrémentales

## Intégration

Le pipeline de capture utilise directement `PortableDataIncrementalBackupPlanner` dans `PortableDataSnapshotStore.createSnapshot()`.

1. Le store acquiert le verrou racine partagé et valide l'arborescence `data/`.
2. Il lit l'historique canonique et choisit le manifeste de génération la plus élevée.
3. Avant de faire confiance à ce manifeste comme base incrémentale, il re-vérifie le type, la taille et le SHA-256 de chaque objet référencé.
4. Il capture les fichiers dans le magasin d'objets adressés par contenu. Un objet déjà présent n'est réutilisé qu'après vérification de son SHA-256 et de sa taille.
5. Il construit l'index attendu et exécute le planificateur incrémental contre la base vérifiée.
6. Si le plan est invalide, aucun nouveau manifeste n'est publié. Les éventuels nouveaux objets non référencés restent des orphelins inoffensifs; ils ne sont jamais supprimés automatiquement.
7. Le manifeste complet du nouvel état est publié en dernier, par déplacement atomique obligatoire.

## Sémantique

- Chaque snapshot conserve un inventaire complet et autonome du contenu logique de `data/`.
- L'incrémentalité physique est réalisée par les objets SHA-256 partagés/dédupliqués.
- Le plan classe les chemins : nouveaux, modifiés, inchangés/réutilisables et supprimés.
- Les suppressions sont des tombstones logiques; aucune suppression d'objet n'est déclenchée.
- Le dernier snapshot doit être vérifié avant de servir de base; un objet manquant ou altéré bloque la nouvelle capture.
- Optimisation de capture : le fichier source est d'abord haché sans créer de copie temporaire. Si l'objet adressé par ce hash existe et est intègre, il est réutilisé sans réécriture temporaire. Pour un nouvel objet, une seconde lecture alimente le fichier temporaire et son hash doit correspondre au premier passage avant publication.
- `PortableDataSnapshotResult.incrementalPlan` expose le plan contrôlé avant publication.

## Limites

- Android utilise encore `filesDir/data/`; le dossier portable partagé relève du point 4.
- Android SAF n'est pas couvert par l'adaptateur JVM NIO.
- Signatures, clés protégées et ancre anti-retour arrière relèvent du point 5.
- Le GC reste séparé, explicite et protégé.
- Les tests source sont ajoutés mais leur exécution réelle reste à obtenir.

## Validation

- Revue statique de l'intégration : PASS.
- Tests ajoutés pour le plan complet et incrémental : NOT RUN.
- Compilation Kotlin/JVM : BLOCKED (job GitHub échoue avant les étapes; aucun journal disponible).
- Compilation Android : NOT RUN (aucun APK demandé).
- Essai sur Infinix : NOT TESTED; nécessite une validation sur appareil.
