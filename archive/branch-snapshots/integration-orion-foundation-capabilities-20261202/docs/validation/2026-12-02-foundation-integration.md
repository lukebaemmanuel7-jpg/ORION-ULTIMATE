# ORION — intégration du référentiel fondateur

Date : 2026-12-02

## Source et conservation
- Archive source : `/ORION/Archives/ORION_FOUNDATION_CLEAN_0.5.0.zip`.
- L'archive originale reste intacte et n'est jamais utilisée comme répertoire de travail.
- Le référentiel de 50 exigences Phase 1 est repris depuis `capabilities/category_2_1.json`.
- Les 14 sous-capacités Phase 2 sont reprises depuis la matrice du document `docs/specifications/intelligence/point-2-1-comprehension-et-raisonnement.md`.
- Les 10 comportements détaillés de catégorie 2.4 dans l'archive sont des comportements de soutien ; ils ne remplacent pas les 14 exigences Phase 2.

## Installation dans le CORE
- Ajout de `OrionFoundationCapabilityCatalog`, référentiel exécutable et typé contenant exactement 50 + 14 = 64 exigences.
- Chaque exigence possède un identifiant stable, une phase, un numéro, un nom, un module et un statut.
- `OrionCore.foundationCapabilities()` expose le référentiel depuis le CORE.
- Les 64 entrées démarrent volontairement à `AUDIT_REQUIRED`. Le catalogue n'affirme pas que ces comportements sont déjà opérationnels.
- Un test vérifie les cardinalités, l'unicité des identifiants, l'état explicite et l'accès depuis le CORE.

## Audit de l'archive
- ZIP source : 167 entrées, contrôle CRC valide.
- 15 entrées de répertoires/chemins parasites contenaient des accolades ou des virgules et dupliquaient des chemins Kotlin sous une forme corrompue.
- Une copie réparée a été produite en conservant les chemins canoniques et en supprimant uniquement ces entrées parasites : 152 entrées, contrôle CRC valide.
- L'original n'a pas été modifié.
- Le fichier Gradle de la fondation inclut bien les dix modules déclarés et le module Android ; les chemins de projet canoniques existent.
- La compilation Gradle/APK n'a pas pu être exécutée dans cet environnement (Gradle/SDK non disponibles).

## Suite de l'intégration
1. Auditer chaque capacité au niveau des chemins réellement exécutés, et non seulement des classes.
2. Relier chaque capacité à un ou plusieurs points d'entrée du CORE.
3. Renforcer les mécanismes existants et ajouter les modules manquants.
4. Ajouter tests unitaires, intégration modèle/gateway et tests d'appareil lorsque pertinents.
5. Mettre à jour les statuts uniquement avec preuves : PARTIAL, IMPLEMENTED, TESTED, VALIDATED_ON_DEVICE.

## Limites de cette tranche
- Cette tranche installe le référentiel et l'expose au CORE ; elle ne prétend pas avoir implémenté les 64 comportements.
- Les modules spécialisés de la fondation ne sont pas encore tous fusionnés dans l'architecture actuelle.
- Les problèmes de packaging ZIP sont corrigés dans une copie séparée, pas dans l'archive originale.
- Aucune modification de `main`.

## Vérifications après création des fichiers du référentiel
- Compilation isolée du fichier Kotlin du catalogue avec `kotlinc` et un stub minimal de `OrionCore` : PASS (contrôle syntaxique seulement).
- Le test JUnit du projet n'a pas été exécuté ; le build Gradle global et l'APK restent NOT RUN.
- Le commit du rapport et du catalogue est vérifié sur la branche dédiée. Aucun statut CI n'est encore retourné pour le dernier commit.
- Copie réparée de l'archive également conservée dans la bibliothèque : `/ORION/Archives/ORION_FOUNDATION_CLEAN_0.5.0_REPAIRED.zip`.
- SHA-256 de la copie réparée : `becc19e5f7d758bd6a82e7851aeeda68017a0deace2aff4d6215e0a7cce68f40`.
- Correction de précision par rapport à l'analyse initiale : le `settings.gradle.kts` de la fondation déclare bien les modules CORE, Intelligence et Android. Le défaut de packaging observé concerne les 15 entrées ZIP parasites, pas l'absence de déclarations Gradle.
