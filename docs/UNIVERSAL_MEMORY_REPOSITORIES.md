# ORION — Repositories et mémoire universelle (Point 6)

## Objectif

Le point 6 introduit un contrat commun de mémoire pour les environnements ORION. Les plateformes ne doivent plus définir chacune leur propre sémantique de mémorisation, d'identité, de consentement et de recherche. Elles fournissent des adaptateurs de persistance derrière `UniversalMemoryRepository`.

## Domaines canoniques

| Domaine logique | Zone portable `data/` |
|---|---|
| PERSONAL | `data/memory/` |
| KNOWLEDGE | `data/knowledge/` |
| CONVERSATION | `data/conversations/` |
| DOCUMENT | `data/documents/` |
| TASK | `data/tasks/` |
| SYSTEM | `data/security/` |

Ces correspondances réutilisent `PortableDataArea`; elles ne créent pas encore ces dossiers et ne migrent aucune base existante.

## Contrat partagé

- `MemoryRecord` : identifiant stable, domaine, catégorie, sujet, contenu, source, tags, dates, importance et empreinte.
- `UniversalMemoryRepository` : upsert, lecture par identifiant, détection de doublon, recherche, comptage.
- `UniversalMemoryCoordinator` : validation de taille/métadonnées, empreinte SHA-256 déterministe, déduplication par domaine, consentement explicite pour les faits personnels et classement de recherche reproductible.
- `InMemoryUniversalMemoryRepository` : adaptateur de référence éphémère pour tests et sessions non persistantes uniquement.

## Règles de sûreté

- Un fait personnel n'est accepté que si la requête de mémorisation est explicite ET si le réglage de mémoire personnelle est activé.
- Les domaines sont filtrés avant le classement; une recherche Knowledge ne doit pas retourner des souvenirs personnels.
- La source et les dates sont conservées dans le contrat pour permettre la traçabilité.
- L'adaptateur éphémère n'est pas un stockage de production et ne prétend pas chiffrer les données.
- Les adaptateurs durables doivent appliquer le chiffrement au repos, les quotas de `PortableDataPathPolicy`, les transactions et les sauvegardes existantes.

## État d'intégration

Cette livraison établit le contrat partagé et sa référence testable. Elle ne remplace pas encore `LocalMemoryStore`, `NativeOrionEngine`, `DocumentStore` ni la mémoire Python de Termux. L'adaptateur Android chiffré, l'adaptateur Termux SQLite, le format portable commun, l'index de recherche, la migration sans perte et l'intégration dans `OrionCore.respond()` restent des sous-étapes du point 6.

## Validation

- 5 tests JUnit ajoutés : consentement, déduplication, classement, isolation des domaines, validation des limites.
- Tests ajoutés mais non exécutés faute de runner CI exploitable.
- Compilation Gradle/Kotlin et tests JUnit : NOT RUN.
- Android/Termux, migration et validation matérielle : NOT TESTED.
