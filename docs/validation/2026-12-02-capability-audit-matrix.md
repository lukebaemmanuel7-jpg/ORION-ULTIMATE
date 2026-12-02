# ORION — matrice individuelle des 64 capacités

Date : 2026-12-02  
Source de vérité : `OrionFoundationCapabilityCatalog.kt`

## Résultat de l'audit de code

- Phase 1 : 29 PARTIAL, 21 AUDIT_REQUIRED.
- Phase 2 : 14 PARTIAL (dont l'initiative et les suggestions, désormais intégrées au CORE).
- Total : **43 PARTIAL, 21 AUDIT_REQUIRED, 0 TESTED, 0 VALIDATED_ON_DEVICE**.

PARTIAL signifie qu'un chemin de code existe. Cela ne signifie ni que le comportement complet est atteint, ni que le test est passé. Aucun statut TESTED n'est attribué tant que les tests correspondants n'ont pas été exécutés avec un résultat observé.

## État individuel

| ID | Capacité | Statut actuel |
|---|---|---|
| P1-01 | Compréhension du langage naturel | PARTIAL |
| P1-02 | Compréhension des phrases complexes | PARTIAL |
| P1-03 | Compréhension des synonymes et formulations équivalentes | PARTIAL |
| P1-04 | Compréhension du langage familier | PARTIAL |
| P1-05 | Interprétation des fautes de frappe et de langue | PARTIAL |
| P1-06 | Compréhension des instructions complexes | PARTIAL |
| P1-07 | Reconnaissance de l'intention d'une demande | PARTIAL |
| P1-08 | Compréhension des demandes implicites | PARTIAL |
| P1-09 | Interprétation du sens d'une phrase selon son contexte | PARTIAL |
| P1-10 | Compréhension de plusieurs langues | AUDIT_REQUIRED |
| P1-11 | Traduction entre différentes langues | AUDIT_REQUIRED |
| P1-12 | Conservation du contexte d'une conversation | PARTIAL |
| P1-13 | Prise en compte des messages précédents | PARTIAL |
| P1-14 | Compréhension des références aux éléments précédents | PARTIAL |
| P1-15 | Maintien du sujet d'une conversation | PARTIAL |
| P1-16 | Gestion des changements de sujet | PARTIAL |
| P1-17 | Suivi des conversations longues | PARTIAL |
| P1-18 | Adaptation des réponses au contexte | PARTIAL |
| P1-19 | Prise en compte des instructions et préférences mémorisées | PARTIAL |
| P1-20 | Demande de précisions lorsque nécessaire | PARTIAL |
| P1-21 | Raisonnement logique | AUDIT_REQUIRED |
| P1-22 | Raisonnement en plusieurs étapes | AUDIT_REQUIRED |
| P1-23 | Résolution de problèmes | AUDIT_REQUIRED |
| P1-24 | Décomposition de problèmes complexes | AUDIT_REQUIRED |
| P1-25 | Analyse de situations | AUDIT_REQUIRED |
| P1-26 | Comparaison de plusieurs possibilités | AUDIT_REQUIRED |
| P1-27 | Identification des relations entre différents éléments | AUDIT_REQUIRED |
| P1-28 | Formulation et examen d'hypothèses | AUDIT_REQUIRED |
| P1-29 | Raisonnement causal | AUDIT_REQUIRED |
| P1-30 | Vérification de la cohérence d'une réponse | AUDIT_REQUIRED |
| P1-31 | Détection de contradictions | PARTIAL |
| P1-32 | Révision d'une réponse après réception de nouvelles informations | PARTIAL |
| P1-33 | Production de réponses structurées | AUDIT_REQUIRED |
| P1-34 | Explication de concepts complexes | AUDIT_REQUIRED |
| P1-35 | Adaptation du niveau de détail | PARTIAL |
| P1-36 | Présentation de plusieurs solutions | AUDIT_REQUIRED |
| P1-37 | Présentation des avantages et inconvénients | AUDIT_REQUIRED |
| P1-38 | Formulation de recommandations | AUDIT_REQUIRED |
| P1-39 | Justification des recommandations | AUDIT_REQUIRED |
| P1-40 | Reconnaissance des limites de ses connaissances | PARTIAL |
| P1-41 | Reconnaissance de l'incertitude | PARTIAL |
| P1-42 | Correction des erreurs détectées | PARTIAL |
| P1-43 | Adaptation de la profondeur du raisonnement selon la demande | PARTIAL |
| P1-44 | Réponses rapides aux demandes simples | PARTIAL |
| P1-45 | Réflexion approfondie sur les problèmes complexes | PARTIAL |
| P1-46 | Gestion de plusieurs consignes simultanées | PARTIAL |
| P1-47 | Gestion de demandes comportant plusieurs objectifs | PARTIAL |
| P1-48 | Adaptation du style de communication | AUDIT_REQUIRED |
| P1-49 | Adaptation aux connaissances de l'interlocuteur | AUDIT_REQUIRED |
| P1-50 | Amélioration d'une réponse à partir des corrections reçues | AUDIT_REQUIRED |
| P2-01 | Compréhension du langage naturel | PARTIAL |
| P2-02 | Compréhension contextuelle | PARTIAL |
| P2-03 | Reconnaissance des intentions et formulations | PARTIAL |
| P2-04 | Gestion des conversations longues | PARTIAL |
| P2-05 | Raisonnement et résolution de problèmes | PARTIAL |
| P2-06 | Analyse des situations complexes | PARTIAL |
| P2-07 | Comparaison de plusieurs solutions | PARTIAL |
| P2-08 | Argumentation et explication | PARTIAL |
| P2-09 | Détection des contradictions | PARTIAL |
| P2-10 | Autocorrection | PARTIAL |
| P2-11 | Réflexion adaptative | PARTIAL |
| P2-12 | Questions de clarification | PARTIAL |
| P2-13 | Initiatives et suggestions pertinentes | PARTIAL |
| P2-14 | Gestion de demandes multiples | PARTIAL |

## Suites de tests déjà présentes

Les suites suivantes couvrent plusieurs familles, sans prouver à elles seules que chacune des capacités individuelles est validée :

- Compréhension, contexte, continuité et conversations : `OrionIntelligencePipelineTest`, `OrionCoreConversationBoundsTest`.
- Raisonnement, contradictions et autocorrection : `OrionTextConflictDetectorTest`, `OrionCoreEvidenceIntegrationTest`.
- Gestion des requêtes et demandes multiples : `OrionMultiTaskOrchestrator` et tests du CORE.
- Mémoire : `OrionIntelligentMemoryTest`, `OrionMemoryJournalCodecIntegrationTest`, `OrionStructuredMemoryFileRepositoryTest`.
- Sources, preuves et vérification Web : `OrionCoreEvidenceIntegrationTest`, tests des extracteurs et politiques de sources.
- Routage des modèles : `OrionModelGatewayRouterTest`, `OrionModelSelectionPolicyTest`.

## Critères obligatoires avant promotion d'une capacité

Chaque identifiant doit disposer de :
1. un test positif représentatif ;
2. un test négatif (entrée invalide, ambiguë ou contradictoire) ;
3. un test de limite (longueur, volume, délai ou contexte) ;
4. un test d'intégration avec le CORE ;
5. un résultat d'exécution vérifiable.

Une capacité ne passe à VALIDATED_ON_DEVICE qu'après essai réel sur Android 15 / Infinix X6725. Les tests ajoutés dans le dépôt mais non exécutés ne sont pas comptés comme réussis.

## Travail restant

Les 21 capacités AUDIT_REQUIRED sont : P1-10, P1-11, P1-21 à P1-30, P1-33, P1-34, P1-36 à P1-39 et P1-48 à P1-50. Elles nécessitent une implémentation ou une preuve de code, puis les tests individuels. Les 43 capacités PARTIAL nécessitent encore leurs tests positifs/négatifs/limites et la validation d'intégration. Aucun statut de réussite n'est inventé.
