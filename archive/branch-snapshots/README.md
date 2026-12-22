# Archives de consolidation des branches historiques

Les sources spécifiques à dix branches historiques et prototypes retenus ont été préservées sous ce dossier, avec leur arborescence d'origine : **1 290 fichiers distinctifs**. Elles sont isolées des répertoires actifs et ne doivent pas être compilées ni exécutées automatiquement.

## Branches sources conservées
- `integration/orion-foundation-capabilities-20261202` : 74 fichier(s) distinctif(s) archivé(s)
- `feat/android-statistics-core-integration-20261216` : 51 fichier(s) distinctif(s) archivé(s)
- `feature/seshat-knowledge-intelligence-20261213` : 11 fichier(s) distinctif(s) archivé(s)
- `integration/orion-v0.4.1-runtime-connectors` : 23 fichier(s) distinctif(s) archivé(s)
- `feature/orion-data-vault-foundation` : 412 fichier(s) distinctif(s) archivé(s)
- `fix/orion-local-generation-timeout` : 25 fichier(s) distinctif(s) archivé(s)
- `integration/orion-v4-extended` : 0 fichier(s) distinctif(s) archivé(s)
- `integration/orion-0.8.9-local-generation-keyboard-theme` : 36 fichier(s) distinctif(s) archivé(s)

## Règles
- Les sources archivées ne constituent pas des composants actifs.
- Ne pas réintroduire de CORE, stockage de mémoire ou orchestrateur concurrent.
- Vérifier contrats, dépendances, permissions et limites avant toute réactivation.
- Les workflows GitHub Actions, APK, ZIP, JAR, archives tar, dépendances vendoriées et fichiers d'environnement sont exclus.
- Les historiques Git des branches d'origine restent préservés.

Les composants actifs et les intégrations vérifiées sont décrits dans les dossiers `docs/integration/`. L'archive sert à conserver les variantes non encore réconciliées pour audit AI Studio, sans les mélanger au runtime canonique.

- `architecture/adaptive-multiplatform-core-v2` : 465 fichiers distinctifs supplémentaires archivés.
- `integration/orion-v4-extended` : 193 fichiers distinctifs supplémentaires archivés.
