# ORION — architecture de référence actuelle

**Nom :** Omniscient Responsive Information & Operations Network  
**Devise :** Comprendre. Anticiper. Analyser. Agir.

Ce document est la base canonique de conception pour l'inspection et la consolidation d'ORION. Il décrit la cible architecturale; il ne constitue pas une preuve que toutes les capacités sont déjà implémentées ou validées.

## 1. Identité et autorité

ORION est un majordome numérique personnel à identité unique, mémoire cohérente et capacités évolutives gouvernées. ORION CORE est l'autorité centrale de décision, coordination, orchestration et validation. Android et Termux sont deux environnements d'exécution/adaptateurs du même ORION, pas deux identités distinctes.

## 2. CORE et moteur linguistique

Le CORE reçoit chaque demande, en détermine la nature, les permissions, les ressources et les étapes nécessaires. Qwen/GGUF est uniquement un moteur linguistique local pour la compréhension, le raisonnement, la rédaction et la synthèse. Qwen n'est ni ORION ni le CORE.

Les calculs, recherches, opérations documentaires, mémoire, planification et fonctions système utilisent les services spécialisés appropriés lorsque cela est possible.

## 3. Agents/facettes

Les agents sont des facettes spécialisées d'ORION, pas des assistants indépendants :
- **Athena :** analyse, stratégie et réflexion.
- **Seshat :** connaissances, documentation et curation.
- **Harmonia :** communication, coordination et médiation.
- **Thoth :** mathématiques, physique, chimie et sciences.

L'utilisateur peut converser directement avec ORION ou avec chaque facette. Chaque facette possède son domaine, son style, ses conversations et son contexte propres. Elle reconnaît ses limites et recommande ou sollicite la facette la plus appropriée.

## 4. Conversations et partage des connaissances

Les conversations des facettes sont distinctes, identifiables et reprenables. Le CORE contrôle les sessions, les permissions et les transferts de contexte. Une facette ne consulte pas librement les conversations privées des autres.

L'utilisateur peut partager idées, documents et connaissances avec chaque facette. Le contenu temporaire ne devient pas automatiquement une connaissance durable. Avec autorisation, les informations pertinentes peuvent rejoindre la bibliothèque commune, avec provenance et contrôles d'accès.

## 5. Collaboration séquentielle et économie des ressources

La fiabilité, la stabilité et la maîtrise des ressources priment sur la vitesse.

Le CORE coordonne les missions étape par étape :
1. Comprendre et découper la demande.
2. Sélectionner un seul agent ou service pour la première étape.
3. Lui transmettre uniquement le contexte nécessaire.
4. Récupérer et contrôler son résultat.
5. Décider de l'étape suivante.
6. Transmettre les éléments utiles au prochain intervenant.
7. Assembler et valider le résultat final.

Une seule tâche lourde ou inférence de modèle à la fois par défaut. Pas de générations parallèles inutiles, de répétitions, de boucles infinies ni de duplication de travail. Les services déterministes sont privilégiés lorsqu'ils suffisent. Les résultats intermédiaires sont conservés pour permettre une reprise fiable.



### 5.1 Centralisation des décisions sans goulot d'étranglement

La centralisation du CORE concerne l'autorité de décision et de gouvernance, pas l'exécution physique de toutes les opérations. Le CORE classe, route, autorise, coordonne et valide ; les services spécialisés réalisent les opérations dans leur périmètre, avec des contrats et des limites explicites. Le routage courant doit rester léger et éviter les analyses ou appels au modèle lorsqu'une règle déterministe suffit.

La sérialisation des ressources doit être ciblée :
- Le verrou exclusif du moteur Qwen protège chaque génération locale, afin d'éviter plusieurs inférences simultanées sur un appareil aux ressources limitées.
- Ce verrou est acquis uniquement pendant l'appel de génération Qwen et libéré dès son retour ; il ne doit pas couvrir toute une mission, les handoffs entre facettes, les validations locales, les calculs purs ou les accès mémoire/recherche indépendants.
- Les missions multi-étapes restent séquentielles à l'intérieur de chaque mission, sous pilotage du CORE. Le CORE ne doit pas conserver un verrou global pendant les périodes où aucun moteur partagé n'est utilisé.
- Les services déterministes indépendants peuvent travailler sans attendre le verrou Qwen, sous réserve de leurs propres verrous de données, limites de ressources et règles de concurrence.
- Les missions concurrentes restent bornées par une file/priorité et des limites explicites de nombre, durée et consommation. Un verrou de coordination protégeant un état réellement partagé doit être distinct du verrou Qwen et ne doit pas englober inutilement les opérations longues.

Ainsi, le CORE demeure l'unique autorité et chef d'orchestre sans devenir un exécutant central ni un goulot d'étranglement. La règle « une seule inférence Qwen à la fois » ne signifie pas « une seule opération ORION à la fois » : les opérations indépendantes non génératives peuvent progresser sans bloquer le moteur linguistique, et inversement.

## 6. Services spécialisés

Les services exécutent des fonctions opérationnelles précises sous gouvernance du CORE. Ils ne sont pas des agents autonomes. Ils couvrent notamment :
- calculs et traitements déterministes ;
- mémoire, planification et gestion des sessions ;
- recherche et vérification des sources ;
- documents, données et système ;
- sécurité, permissions et audit ;
- gestion de la bibliothèque documentaire.

Un agent peut solliciter plusieurs services. Plusieurs agents peuvent utiliser un même service.

## 7. Bibliothèque et connaissances

Le service prévu **OrionResearchKnowledgeService**, gouverné par le CORE et utilisé notamment par Seshat, doit gérer le cycle documentaire complet : repérage, évaluation des sources et des droits, téléchargement autorisé, contrôle d'intégrité et de sécurité, extraction, OCR, normalisation, découpage, classement, métadonnées, déduplication, indexation, recherche et récupération des passages pertinents, maintenance et quotas.

ORION doit pouvoir retrouver et exploiter le contenu des documents, pas seulement leurs noms. La bibliothèque documentaire reste distincte de la mémoire personnelle et conversationnelle, avec des accès contrôlés.

## 8. Validation finale

Aucune facette ni aucun modèle ne s'auto-autorise à publier une réponse finale. Le CORE est responsable de l'assemblage et de la validation avant envoi : faits, sources, calculs, cohérence, incertitudes, permissions, confidentialité et sécurité.

La revue QA indépendante des livrables d'agents complète ce contrôle sans remplacer l'autorité finale du CORE. En cas de défaut, le CORE demande une correction, une vérification ou signale honnêtement la limite.

## 9. Gouvernance et sécurité

Permissions minimales, chiffrement, intégrité, traçabilité, confirmations humaines pour les actions sensibles, limites de taille, profondeur, tentatives et durée. Aucun accès implicite au shell, réseau, comptes, fichiers ou opérations externes. Les actions non autorisées sont refusées.

## 10. Règles de développement et preuves

Ne jamais confondre conception, implémentation, raccordement, tests réussis et validation sur appareil. Chaque capacité doit être vérifiée dans le code et ses connexions Android/Termux. Réutiliser les composants existants plutôt que créer des systèmes concurrents. Ne pas déclarer une fonctionnalité opérationnelle sans preuves.

**Principe directeur :** ORION doit être un système cohérent, séquentiel, gouverné, économe en ressources, vérifiable et fiable. La qualité et la stabilité passent avant la vitesse.
