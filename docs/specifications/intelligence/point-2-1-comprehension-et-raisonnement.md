# POINT 2 — INTELLIGENCE D'ORION
## CATÉGORIE 2.1 — COMPRÉHENSION ET RAISONNEMENT
### PHASE 1 — Référentiel des capacités de référence

**STATUT : PILIER FONDATEUR PRIORITAIRE D'ORION. Les 50 capacités de la Phase 1 et les 14 sous-capacités de la Phase 2 sont des fonctionnalités que le produit ORION doit réellement posséder. Elles constituent le premier socle de développement, avant l'ajout de domaines secondaires. Une ligne documentaire, une interface ou une classe isolée ne suffit pas : chaque comportement doit être raccordé au parcours conversationnel, testé et validé.**

Ce document transforme la liste fournie en exigences fonctionnelles traçables. Chaque capacité devra être comparée à l'implémentation réelle d'ORION, classée comme absente, partielle, présente ou validée, puis améliorée et testée si nécessaire. Ne pas confondre la présence d'une classe ou d'une interface avec un comportement réellement opérationnel.

## A. Compréhension du langage

| N° | Capacité cible | Requise |
|---:|---|:---:|
| 1 | Compréhension du langage naturel | Oui |
| 2 | Compréhension des phrases complexes | Oui |
| 3 | Compréhension des synonymes et formulations équivalentes | Oui |
| 4 | Compréhension du langage familier | Oui |
| 5 | Interprétation des fautes de frappe et de langue | Oui |
| 6 | Compréhension des instructions complexes | Oui |
| 7 | Reconnaissance de l'intention d'une demande | Oui |
| 8 | Compréhension des demandes implicites | Oui |
| 9 | Interprétation du sens d'une phrase selon son contexte | Oui |
| 10 | Compréhension de plusieurs langues | Oui |
| 11 | Traduction entre différentes langues | Oui |

## B. Compréhension conversationnelle

| N° | Capacité cible | Requise |
|---:|---|:---:|
| 12 | Conservation du contexte d'une conversation | Oui |
| 13 | Prise en compte des messages précédents | Oui |
| 14 | Compréhension des références aux éléments précédents | Oui |
| 15 | Maintien du sujet d'une conversation | Oui |
| 16 | Gestion des changements de sujet | Oui |
| 17 | Suivi des conversations longues | Oui |
| 18 | Adaptation des réponses au contexte | Oui |
| 19 | Prise en compte des instructions et préférences mémorisées | Oui |
| 20 | Demande de précisions lorsque nécessaire | Oui |

## C. Raisonnement et résolution de problèmes

| N° | Capacité cible | Requise |
|---:|---|:---:|
| 21 | Raisonnement logique | Oui |
| 22 | Raisonnement en plusieurs étapes | Oui |
| 23 | Résolution de problèmes | Oui |
| 24 | Décomposition de problèmes complexes | Oui |
| 25 | Analyse de situations | Oui |
| 26 | Comparaison de plusieurs possibilités | Oui |
| 27 | Identification des relations entre différents éléments | Oui |
| 28 | Formulation et examen d'hypothèses | Oui |
| 29 | Raisonnement causal | Oui |
| 30 | Vérification de la cohérence d'une réponse | Oui |
| 31 | Détection de contradictions | Oui |
| 32 | Révision d'une réponse après réception de nouvelles informations | Oui |

## D. Construction des réponses

| N° | Capacité cible | Requise |
|---:|---|:---:|
| 33 | Production de réponses structurées | Oui |
| 34 | Explication de concepts complexes | Oui |
| 35 | Adaptation du niveau de détail | Oui |
| 36 | Présentation de plusieurs solutions | Oui |
| 37 | Présentation des avantages et inconvénients | Oui |
| 38 | Formulation de recommandations | Oui |
| 39 | Justification des recommandations | Oui |
| 40 | Reconnaissance des limites de ses connaissances | Oui |
| 41 | Reconnaissance de l'incertitude | Oui |
| 42 | Correction des erreurs détectées | Oui |

## E. Adaptation de l'intelligence

| N° | Capacité cible | Requise |
|---:|---|:---:|
| 43 | Adaptation de la profondeur du raisonnement selon la demande | Oui |
| 44 | Réponses rapides aux demandes simples | Oui |
| 45 | Réflexion approfondie sur les problèmes complexes | Oui |
| 46 | Gestion de plusieurs consignes simultanées | Oui |
| 47 | Gestion de demandes comportant plusieurs objectifs | Oui |
| 48 | Adaptation du style de communication | Oui |
| 49 | Adaptation aux connaissances de l'interlocuteur | Oui |
| 50 | Amélioration d'une réponse à partir des corrections reçues | Oui |

## Règles d'intégration et de validation

1. **Audit de l'existant :** pour chacune des 50 exigences, retrouver le code et les flux réellement exécutés dans ORION. Une simple mention dans la documentation ne suffit pas.
2. **Comparaison :** distinguer les capacités déjà présentes, celles qui sont partielles ou fragiles, et celles qui sont absentes. Préserver toute conception ORION déjà supérieure lorsqu'elle est démontrée.
3. **Intégration :** renforcer ou ajouter les mécanismes manquants dans l'architecture multiplateforme et offline-first d'ORION. Le raisonnement doit pouvoir utiliser un moteur local adapté aux ressources de l'appareil, avec recours à des services externes seulement lorsqu'ils sont disponibles et autorisés.
4. **Contexte et mémoire :** séparer le contexte temporaire de conversation des préférences et souvenirs persistants. Respecter les autorisations, la confidentialité, l'effacement et les règles de sécurité.
5. **Fiabilité :** ne pas inventer de faits, de souvenirs, de sources ou de certitudes. Savoir signaler une ambiguïté, une limite ou un manque de preuve et demander une précision lorsqu'elle est réellement nécessaire.
6. **Tests :** associer à chaque capacité des tests unitaires et, lorsque nécessaire, des tests d'intégration couvrant formulations équivalentes, fautes, ambiguïtés, changements de sujet, conversations longues, consignes multiples, contradictions, corrections et incertitude.
7. **Adaptation aux ressources :** ajuster la profondeur et le modèle de raisonnement à la mémoire, au processeur, à la batterie et à la connectivité disponibles, sans désactiver les fonctions essentielles.
8. **Traçabilité :** maintenir pour chaque numéro un état explicite : ABSENT, PARTIEL, IMPLÉMENTÉ, TESTÉ ou VALIDÉ SUR APPAREIL. N'utiliser VALIDÉ que si les tests correspondants ont effectivement réussi.

**Résultat attendu :** ORION doit comprendre les demandes dans leur sens et leur contexte, suivre une conversation cohérente, raisonner de façon fiable, construire des réponses utiles et adapter son effort au besoin. Les 50 lignes constituent des exigences à traiter, pas une déclaration d'équivalence actuelle avec ChatGPT.

## PHASE 2 — Matrice comparative : apport de référence et capacités propres à ORION

Cette matrice complémentaire reprend les 14 sous-capacités et les cases transmises. Les colonnes « Apport ChatGPT » et « Propre à ORION » décrivent l'origine fonctionnelle visée : s'inspirer des comportements d'assistants conversationnels avancés et développer les mécanismes spécifiques à l'architecture ORION. Il s'agit d'une comparaison de conception, pas d'une copie de composants propriétaires.

**Légende de l'état fourni :** 🟢 confirmé/validé ; 🟡 partiel ou à renforcer ; ❓ état à auditer. Les états ci-dessous sont conservés tels qu'ils ont été fournis et restent préliminaires tant qu'ils n'ont pas été vérifiés par le code et les tests.

| N° | Sous-capacité | Apport ChatGPT | Propre à ORION | État actuel communiqué |
|---:|---|:---:|:---:|:---:|
| 1 | Compréhension du langage naturel | ☑ | ☐ | 🟡 |
| 2 | Compréhension contextuelle | ☑ | ☐ | 🟡 |
| 3 | Reconnaissance des intentions et formulations | ☑ | ☐ | ❓ |
| 4 | Gestion des conversations longues | ☑ | ☐ | 🟡 |
| 5 | Raisonnement et résolution de problèmes | ☑ | ☐ | ❓ |
| 6 | Analyse des situations complexes | ☑ | ☐ | ❓ |
| 7 | Comparaison de plusieurs solutions | ☑ | ☐ | ❓ |
| 8 | Argumentation et explication | ☑ | ☐ | ❓ |
| 9 | Détection des contradictions | ☑ | ☐ | ❓ |
| 10 | Autocorrection | ☑ | ☐ | ❓ |
| 11 | Réflexion adaptative | ☑ | ☑ | 🟡 |
| 12 | Questions de clarification | ☑ | ☐ | ❓ |
| 13 | Initiatives et suggestions pertinentes | ☑ | ☑ | ❓ |
| 14 | Gestion de demandes multiples | ☑ | ☑ | 🟡 |

### Règles d'interprétation de la matrice

- Une case ☑ dans « Apport ChatGPT » signifie qu'ORION doit prendre ce comportement comme référence fonctionnelle observable. Cela ne signifie pas accéder au code, aux poids ou aux mécanismes internes propriétaires de ChatGPT.
- Une case ☑ dans « Propre à ORION » signifie que la capacité doit aussi exploiter les mécanismes spécifiques d'ORION : fonctionnement local/offline-first, mémoire DATA exportable et chiffrée, adaptation aux ressources, coopération facultative entre appareils, outils et actions autorisées.
- Les cases ☐ sont conservées telles que fournies. Elles n'interdisent pas d'utiliser un mécanisme ORION partagé lorsqu'il est nécessaire à l'implémentation.
- Les états 🟡 et ❓ ne doivent pas être transformés automatiquement en PASS. Ils déclenchent un audit du code, des tests ciblés et une mise à jour de la matrice avec des preuves.
- La réflexion adaptative et la gestion des demandes multiples doivent préserver les deux apports : comportements conversationnels avancés et orchestration native ORION.

### Vérifications attendues pour les 14 sous-capacités

Pour chaque ligne, identifier les classes, services et points d'entrée réellement utilisés ; vérifier les chemins d'exécution Android et CORE ; créer ou compléter des tests représentatifs ; consigner les résultats et limites. En particulier :
- vérifier la compréhension avec des synonymes, formulations familières, fautes et demandes implicites ;
- vérifier la continuité sur plusieurs tours et la reprise correcte des références antérieures ;
- tester raisonnement, analyse, comparaison, argumentation et détection de contradictions sur des cas avec résultats attendus ;
- tester l'autocorrection après signalement d'une erreur et après réception d'informations nouvelles ;
- vérifier que les questions de clarification apparaissent uniquement lorsque l'ambiguïté empêche une réponse fiable ;
- encadrer les initiatives et suggestions par la pertinence, les préférences, les autorisations et la sécurité ;
- vérifier qu'une demande multiple est décomposée, suivie et exécutée sans perdre ses contraintes ni prétendre avoir accompli une action non réalisée.

**Décision fondatrice :** les 14 sous-capacités ne sont ni décoratives ni une simple grille d'évaluation. Elles sont des capacités fonctionnelles de première classe qu'ORION doit lui-même posséder. Elles reprennent des comportements observables d'assistants conversationnels avancés, notamment ChatGPT, comme références fonctionnelles ; ORION doit les réimplémenter dans sa propre architecture, sans dépendre du code ou des composants propriétaires de ChatGPT. Les 50 capacités et les 14 sous-capacités forment ensemble le premier pilier produit. Certaines se recouvrent : elles doivent être reliées par une matrice de traçabilité, mais aucune nuance ne doit être supprimée. Le développement prioritaire porte sur leur implémentation réelle, leur raccordement au CORE et aux moteurs, leurs tests et leur validation. Les autres capacités pourront être ajoutées après la réalisation de ce socle.
