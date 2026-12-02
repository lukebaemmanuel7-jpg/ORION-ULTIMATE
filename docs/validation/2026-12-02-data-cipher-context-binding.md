# ORION — liaison cryptographique des fichiers DATA (2026-12-02)

## Objectif

Empêcher qu'un fichier mémoire, connaissance ou historique chiffré puisse être déplacé/copier dans une autre catégorie DATA et accepté comme s'il appartenait à cette destination.

## Réalisation

- Extension rétrocompatible de `OrionDataCipher` avec des opérations qui reçoivent un contexte cryptographique.
- Le magasin DATA transmet un contexte stable fondé sur le chemin relatif du fichier (`memory/memory.tsv`, `knowledge/knowledge.tsv`, `conversations/history.tsv`) à chaque chiffrement et déchiffrement.
- Le chiffreur Android utilise AES-256-GCM avec un AAD versionné qui inclut ce contexte. La catégorie et le fichier sont ainsi authentifiés par le tag GCM, et non simplement indiqués par leur nom.
- Nouveau format d'enveloppe `ORIONDATA2`.
- Lecture rétrocompatible des enveloppes `ORIONDATA1` existantes. Les prochaines écritures utilisent le format lié au contexte.
- Les implémentations historiques de `OrionDataCipher` restent compatibles grâce aux méthodes par défaut ; les adaptateurs peuvent adopter progressivement le contexte authentifié.

## Fichiers modifiés

- `android-app/app/src/main/java/com/orion/assistant/core/OrionFileDataRepository.kt`
- `android-app/app/src/main/java/com/orion/assistant/AndroidKeystoreOrionDataCipher.kt`
- `android-app/app/src/test/java/com/orion/assistant/core/OrionFileDataRepositoryTest.kt`

## Tests ajoutés

- Test du refus de lecture lorsqu'un payload mémoire est copié dans le répertoire des connaissances.
- Les tests existants de migration, d'écriture chiffrée et d'échec de déchiffrement restent présents.

## Validation

- Modifications poussées sur `integration/orion-foundation-capabilities-20261202`.
- Les fichiers et le HEAD GitHub ont été relus après écriture.
- Les tests JUnit n'ont pas été exécutés dans cet environnement.
- Aucun résultat CI, aucune compilation APK et aucun essai sur Infinix X6725 ne sont revendiqués.
- Le format v1 est accepté pour assurer la compatibilité ; il ne bénéficie pas de la liaison de catégorie ajoutée en v2 tant qu'il n'a pas été réécrit sous le nouveau format.

## Limites restantes

Ce correctif renforce l'authenticité et l'intégrité entre catégories. Il ne remplace pas l'audit complet du cycle de vie des clés, la migration exhaustive au démarrage, les essais de restauration sur appareil, ni les validations Android/Keystore réelles.
