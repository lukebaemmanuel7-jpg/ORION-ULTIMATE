# ORION V10 — matrice des preuves de code et de tests (32 domaines / 64 capacités)

**Statut :** audit statique documentaire, sans exécution de tests dans cette étape.  
**Référence code :** `feat/orion-architecture-contracts-20261222` (`c39aea36f396a5500493dc8eb5836334673f94c5`).  
**Référence registre :** `feat/orion-32-main-domains-v1-20261222` (`b6720687435b3bc8471b10eacf4c411b523748f0`).  
**Branche du dossier :** `audit/orion-v10-paper-readiness-20261225`.

## 1. Résultat de l'inspection des 32 domaines

Les 32 domaines ont des factories de handlers réparties dans 17 fichiers et 17 fichiers de tests associés. Le comptage statique retrouve 77 déclarations `it(...)` dans ces 17 suites. Ce nombre mesure les cas de test déclarés, pas les tests exécutés ni leur résultat.

| Domaine | Fichier source candidat | Suite de test | Cas déclarés | Portée de preuve |
|---:|---|---|---:|---|
| 10 | `src/core/OrionMainDomainPlanningHandlers.ts` | `src/test/OrionMainDomainPlanningHandlers.test.ts` | 4 | Handler isolé ; E2E CORE non prouvé |
| 11 | `src/core/OrionMainDomainProjectHandlers.ts` | `src/test/OrionMainDomainProjectHandlers.test.ts` | 3 | Handler isolé ; E2E CORE non prouvé |
| 12 | `src/core/OrionMainDomainAssistanceHandlers.ts` | `src/test/OrionMainDomainAssistanceHandlers.test.ts` | 3 | Handler isolé ; E2E CORE non prouvé |
| 13 | `src/core/OrionMainDomainResearchHandlers.ts` | `src/test/OrionMainDomainResearchHandlers.test.ts` | 4 | Handler isolé ; E2E CORE non prouvé |
| 14 | `src/core/OrionMainDomainScientificHandlers.ts` | `src/test/OrionMainDomainScientificHandlers.test.ts` | 5 | Handler isolé ; E2E CORE non prouvé |
| 15 | `src/core/OrionMainDomainDocumentHandlers.ts` | `src/test/OrionMainDomainDocumentHandlers.test.ts` | 5 | Handler isolé ; E2E CORE non prouvé |
| 16 | `src/core/OrionMainDomainKnowledgeHandlers.ts` | `src/test/OrionMainDomainKnowledgeHandlers.test.ts` | 5 | Handler isolé ; E2E CORE non prouvé |
| 17 | `src/core/OrionMainDomainSoftwareHandlers.ts` | `src/test/OrionMainDomainSoftwareHandlers.test.ts` | 3 | Handler isolé ; E2E CORE non prouvé |
| 18 | `src/core/OrionMainDomainSystemHandlers.ts` | `src/test/OrionMainDomainSystemHandlers.test.ts` | 4 | Handler isolé ; E2E CORE non prouvé |
| 19 | `src/core/OrionMainDomainNetworkHandlers.ts` | `src/test/OrionMainDomainNetworkHandlers.test.ts` | 3 | Handler isolé ; E2E CORE non prouvé |
| 20 | `src/core/OrionMainDomainHardwareHandlers.ts` | `src/test/OrionMainDomainHardwareHandlers.test.ts` | 4 | Handler isolé ; E2E CORE non prouvé |
| 21 | `src/core/OrionMainDomainRemainingHandlers.ts` | `src/test/OrionMainDomainRemainingHandlers.test.ts` | 7 | Handler isolé ; E2E CORE non prouvé |
| 22 | `src/core/OrionMainDomainRemainingHandlers.ts` | `src/test/OrionMainDomainRemainingHandlers.test.ts` | 7 | Handler isolé ; E2E CORE non prouvé |
| 23 | `src/core/OrionMainDomainRemainingHandlers.ts` | `src/test/OrionMainDomainRemainingHandlers.test.ts` | 7 | Handler isolé ; E2E CORE non prouvé |
| 24 | `src/core/OrionMainDomainRemainingHandlers.ts` | `src/test/OrionMainDomainRemainingHandlers.test.ts` | 7 | Handler isolé ; E2E CORE non prouvé |
| 25 | `src/core/OrionMainDomainRemainingHandlers.ts` | `src/test/OrionMainDomainRemainingHandlers.test.ts` | 7 | Handler isolé ; E2E CORE non prouvé |
| 26 | `src/core/OrionMainDomainRemainingHandlers.ts` | `src/test/OrionMainDomainRemainingHandlers.test.ts` | 7 | Handler isolé ; E2E CORE non prouvé |
| 27 | `src/core/OrionMainDomainRemainingHandlers.ts` | `src/test/OrionMainDomainRemainingHandlers.test.ts` | 7 | Handler isolé ; E2E CORE non prouvé |
| 28 | `src/core/OrionMainDomainRemainingHandlers.ts` | `src/test/OrionMainDomainRemainingHandlers.test.ts` | 7 | Handler isolé ; E2E CORE non prouvé |
| 29 | `src/core/OrionMainDomainRemainingHandlers.ts` | `src/test/OrionMainDomainRemainingHandlers.test.ts` | 7 | Handler isolé ; E2E CORE non prouvé |
| 30 | `src/core/OrionMainDomainRemainingHandlers.ts` | `src/test/OrionMainDomainRemainingHandlers.test.ts` | 7 | Handler isolé ; E2E CORE non prouvé |
| 31 | `src/core/OrionMainDomainRemainingHandlers.ts` | `src/test/OrionMainDomainRemainingHandlers.test.ts` | 7 | Handler isolé ; E2E CORE non prouvé |
| 32 | `src/core/OrionMainDomainRemainingHandlers.ts` | `src/test/OrionMainDomainRemainingHandlers.test.ts` | 7 | Handler isolé ; E2E CORE non prouvé |
| 01 | `src/core/OrionMainDomainIntelligenceHandlers.ts` | `src/test/OrionMainDomainIntelligenceHandlers.test.ts` | 7 | Handler isolé ; E2E CORE non prouvé |
| 02 | `src/core/OrionMainDomainIntelligenceHandlers.ts` | `src/test/OrionMainDomainIntelligenceHandlers.test.ts` | 7 | Handler isolé ; E2E CORE non prouvé |
| 03 | `src/core/OrionMainDomainIntelligenceHandlers.ts` | `src/test/OrionMainDomainIntelligenceHandlers.test.ts` | 7 | Handler isolé ; E2E CORE non prouvé |
| 04 | `src/core/OrionMainDomainIntelligenceHandlers.ts` | `src/test/OrionMainDomainIntelligenceHandlers.test.ts` | 7 | Handler isolé ; E2E CORE non prouvé |
| 05 | `src/core/OrionMainDomainIntelligenceHandlers.ts` | `src/test/OrionMainDomainIntelligenceHandlers.test.ts` | 7 | Handler isolé ; E2E CORE non prouvé |
| 06 | `src/core/OrionMainDomainVoiceHandlers.ts` | `src/test/OrionMainDomainVoiceHandlers.test.ts` | 4 | Handler isolé ; E2E CORE non prouvé |
| 07 | `src/core/OrionMainDomainVisualHandlers.ts` | `src/test/OrionMainDomainVisualHandlers.test.ts` | 7 | Handler isolé ; E2E CORE non prouvé |
| 08 | `src/core/OrionMainDomainMultimodalHandlers.ts` | `src/test/OrionMainDomainMultimodalHandlers.test.ts` | 4 | Handler isolé ; E2E CORE non prouvé |
| 09 | `src/core/OrionMainDomainTaskHandlers.ts` | `src/test/OrionMainDomainTaskHandlers.test.ts` | 5 | Handler isolé ; E2E CORE non prouvé |

## 2. Ce que prouve réellement le code CORE

Inspection de `src/core/OrionCore.ts` :
- Le constructeur importe et assemble les factories de handlers pour les domaines 01 à 32 dans `mainDomainCapabilityHandlers`.
- L'exécution passe par `executeMainDomainCapability()`, qui récupère l'exécuteur du domaine et lui transmet les handlers et l'autorisateur CORE.
- L'autorisateur est défini au niveau CORE et applique des contrôles d'entrée, de consentement et de disponibilité selon le domaine.
- Huit adaptateurs externes sont explicitement suivis dans `mainDomainAdapterReadiness` : domaines 07, 15, 18, 19, 20, 26, 27 et 32. Leur état dépend de l'injection par l'hôte ; sans adaptateur, ils ne doivent pas être annoncés prêts.

## 3. Écart de validation d'intégration

- `OrionMainDomainExecutors.ts` crée 32 emplacements d'exécuteur génériques à partir du catalogue. Ces emplacements ne constituent pas en eux-mêmes 32 implémentations métier.
- La fonction `getOrionMainDomainExecutorCoverage()` de ce fichier renvoie des valeurs statiques `capabilityHandlers: 0` et `connectedDomains: 0`. C'est un résumé de la couche générique, pas la mesure dynamique de l'instance CORE.
- `OrionCore.getMainDomainExecutorCoverage()` calcule, lui, les handlers réellement assemblés, les domaines couverts, les capacités manquantes et les adaptateurs absents.
- Aucun test trouvé dans les suites inspectées n'appelle `executeMainDomainCapability()` ni `getMainDomainExecutorCoverage()`. Les suites de handlers testent leurs factories isolément ; la liaison complète CORE → autorisation → exécuteur → handler → audit doit donc recevoir une suite E2E dédiée.
- `OrionMainDomainRegistry.getSnapshot()` rapporte `executableDomains: 0` et `validationStatus: NOT_VALIDATED` parce qu'il s'agit du registre de récupération des fiches historiques, pas du compteur dynamique de handlers CORE. Ne pas confondre les deux registres.

## 4. Contrats d'architecture

Le test `src/test/OrionArchitectureRuntime.test.ts` vérifie notamment :
- 32 contrats de domaine maintenus en `SPECIFICATION_ONLY`, avec `executorId: null` ;
- 11 regroupements couvrant les 32 domaines ;
- 10 domaines spécialisés activés à la demande ;
- six espaces mémoire avec des limites d'accès ;
- 12 attentes de connexion, dont `core-to-domains` en `DEGRADED` et `memory-to-core` en `PARTIAL`.

Ce test valide la cohérence du modèle d'architecture, pas l'exécution de chaque domaine.

## 5. Traçabilité des 64 capacités historiques

Le registre source `docs/coordination/ORION_CAPABILITY_REGISTER_64.json` contient 64 entrées, réparties en 39 `ORION_INTELLIGENCE`, 12 `ORION_CONTEXT`, 10 `ORION_CORE`, 1 `ORION_LEARNING` et 2 `ORION_TASK`. Toutes les listes source `evidence` et `tests` sont vides et tous les statuts restent `audit_pending`.

Les références de module suivantes sont des pistes d'audit, pas des preuves individuelles par capacité. Les chemins sont épinglés aux révisions ci-dessus et ne signifient pas que le même chemin existe dans chaque branche runtime. Le rattachement provisoire actuel ne mobilise que 11 des 32 domaines ; 21 domaines ne sont pas couverts par le registre historique 64, qui porte principalement sur langage, raisonnement, contexte, réponse et tâches. Ils restent couverts par le catalogue produit des 32 domaines et ses propres contrats :

| Module historique | Sources candidates | Tests candidats | Constat |
|---|---|---|---|
| `ORION_INTELLIGENCE` (39) | `src/core/OrionCore.ts`, `OrionMasterAgent.ts`, `OrionMainDomainIntelligenceHandlers.ts` | `src/test/OrionCoreAndRouter.test.ts`, `OrionMasterAgent.test.ts`, `OrionMainDomainIntelligenceHandlers.test.ts` | Comportements linguistiques/raisonnement testés au niveau moteur/handlers ; pas de test dédié pour chaque ID historique. |
| `ORION_CONTEXT` (12) | `src/core/OrionCore.ts`, `OrionIntelligentMemory.ts`, `OrionMasterAgent.ts` | `src/test/OrionCoreAndRouter.test.ts`, `OrionIntelligentMemory.test.ts`, `OrionMasterAgent.test.ts` | Contexte de session et mémoire ont des tests ; couverture exacte de chaque capacité historique non établie. |
| `ORION_CORE` (10) | `src/core/OrionCore.ts`, `OrionMainDomainExecutors.ts`, `OrionArchitectureRuntime.ts` | `src/test/OrionCoreAndRouter.test.ts`, `OrionMasterArchitecture.test.ts`, `OrionArchitectureRuntime.test.ts` | Architecture et composants testés ; la validation finale CORE de chaque capacité historique n'est pas démontrée. |
| `ORION_LEARNING` (1) | Aucun module dédié nommé « learning » identifié dans le périmètre inspecté. | Aucun test dédié identifié. | Lacune à spécifier ; ne pas assimiler l'adaptation de session à un apprentissage durable. |
| `ORION_TASK` (2) | `src/core/OrionTaskManager.ts`, `OrionMasterAgent.ts`, `OrionMainDomainTaskHandlers.ts` | `src/test/OrionCoreAndRouter.test.ts`, `OrionMasterAgent.test.ts`, `OrionMainDomainTaskHandlers.test.ts` | Gestion de tâches et plan d'agents présents ; admission globale 1 active + 1 attente non prouvée dans ce runtime TypeScript. |

## 6. Suites complémentaires existantes

Les tests suivants couvrent des composants connexes, sans prouver une couverture individuelle des 64 IDs :
- `src/test/OrionCapabilityTraceability.test.ts` — réconciliation des 64 identifiants et des phases 50+14.
- `src/test/OrionMasterArchitecture.test.ts` — manifeste, contrats et politiques d'architecture.
- `src/test/OrionIntelligentMemory.test.ts` — mémoire intelligente.
- `src/test/OrionKiwixAndResourceGuard.test.ts` — Kiwix et garde de ressources.
- `src/test/OrionDocumentAndStorage.test.ts` et `OrionDocumentParser.integration.test.ts` — documents et stockage.
- `src/test/OrionSearchAndTermux.test.ts` — recherche et pont Termux.

## 7. Travaux de validation à ajouter

1. Test d'intégration instanciant `OrionCore` avec adaptateurs explicites et vérifiant les 32 domaines, le nombre de handlers, les domaines complets et les adaptateurs manquants.
2. Test d'exécution traversant réellement `executeMainDomainCapability()` pour une capacité de chaque domaine.
3. Tests de refus au niveau CORE : permission absente, adaptateur absent, entrée invalide, annulation, exception et capacité inconnue.
4. Test de cohérence entre la liste de capacités du catalogue, les clés des handlers et les contrats JSON.
5. Matrice de tests directs des 64 IDs historiques : un ID ne reçoit un statut positif qu'avec un test qui l'exerce explicitement.
6. Contrat et test séparés pour `ORION_LEARNING`, sans persistance automatique.
7. Test de file globale 1 active + 1 en attente pour le runtime canonique choisi.

**Conclusion :** les 32 domaines ont des handlers candidats et des suites de tests isolées ; leur assemblage dans `OrionCore` est visible dans le code. Le passage E2E de tous les domaines n'est pas encore prouvé. Les 64 capacités historiques n'ont toujours aucune preuve ou référence de test dans le registre source. Les statuts restent donc `audit_pending`.
