# ORION V10 — audit des 50 capacités cognitives de référence

**Date :** 26 décembre 2026  
**Branche :** `audit/orion-v10-paper-readiness-20261225`  
**Statut :** AUDIT DOCUMENTAIRE — non gelé, non opérationnel  
**Référentiel :** capacités 01–50 du registre historique ORION, rapprochées de la liste de référence fournie le 26/12/2026.

## 1. Conclusion exécutive

Les 50 capacités doivent être conservées comme exigences du socle cognitif ORION V10. Elles ne sont pas toutes démontrées par le code actuellement audité. Le registre historique place encore les 64 capacités en `audit_pending`, et les contrats documentaires 64/64 sont des propositions sans preuve directe par capacité.

Le code examiné établit néanmoins des éléments partiels :
- `OrionMainDomainIntelligenceHandlers.ts` contient quatre handlers du domaine 01 (compréhension multilingue, désambiguïsation, extraction des contraintes, reconnaissance d’intention) et quatre handlers du domaine 02 (raisonnement multi-étapes, analyse causale, résolution de problèmes, vérification logique). Ils appellent un `modelGateway`, bornent les entrées, contrôlent l'annulation et demandent une validation CORE.
- `OrionMasterAgent.ts` normalise les textes, détecte certaines intentions par listes de mots-clés, prépare des tâches de mémoire/recherche/calcul/synthèse et exécute un graphe de tâches séquentiel par défaut. Cette détection déterministe ne démontre pas une compréhension générale des intentions implicites ou des formulations libres.
- `OrionCore.ts` assemble les fabriques des handlers des 32 domaines. L'assemblage ne prouve pas l'exécution complète de chaque capacité par le pipeline CORE.
- Certains appels de génération observés transmettent `conversation: []` et `memories: []`. Ces chemins ne démontrent donc pas, à eux seuls, la conservation du contexte conversationnel ou l'utilisation de mémoire.
- Le dossier maître signale un risque de confidentialité dans la migration mémoire : un déchiffreur compatible legacy peut restituer du texte en clair alors que la migration n'est pas complète. Le garde-fou fail-closed reste bloquant avant l'activation de la mémoire personnelle/conversationnelle.

**Verdict :** aucune des 50 capacités n'est certifiée « opérationnelle de bout en bout » par cet audit. Certaines ont des implémentations candidates partielles. Le statut global doit rester **PARTIEL / NON VALIDÉ**, et non 50/50.

## 2. Légende des statuts

- **Candidat partiel** : mécanisme ou handler source identifié, mais couverture fonctionnelle directe et intégration CORE non prouvées.
- **Présence architecturale** : composants ou contrats pertinents identifiés, sans preuve suffisante de la capacité demandée.
- **Non vérifié** : aucune preuve suffisamment spécifique relevée dans le périmètre inspecté.
- **Bloqué** : ne doit pas être activé avant résolution d'un garde-fou sécurité/confidentialité.

Ces statuts ne sont pas des notes de qualité du modèle. Ils décrivent uniquement le niveau de preuve trouvé.

## 3. Matrice des 50 capacités

| N° | Capacité | État de preuve actuel | Lacune / vérification nécessaire |
|---:|---|---|---|
| 1 | Compréhension du langage naturel | Candidat partiel | Jeu d'intentions et de demandes variées exécuté via CORE |
| 2 | Compréhension des phrases complexes | Non vérifié | Phrases imbriquées, négations, portées et ambiguïtés |
| 3 | Synonymes et formulations équivalentes | Non vérifié | Tests de paraphrase et conservation d'intention |
| 4 | Langage familier | Non vérifié | Variantes orales, expressions familières et registres |
| 5 | Fautes de frappe et de langue | Présence architecturale | Corpus bruité, fautes multilingues et mesure de robustesse |
| 6 | Instructions complexes | Candidat partiel | Instructions multi-étapes et contraintes combinées |
| 7 | Reconnaissance de l'intention | Candidat partiel | Couverture des intentions libres, implicites et concurrentes |
| 8 | Demandes implicites | Non vérifié | Tests d'implicite avec abstention lorsque l'intention est incertaine |
| 9 | Sens selon le contexte | Présence architecturale | Même phrase dans plusieurs contextes et résolution des références |
| 10 | Compréhension multilingue | Candidat partiel | Tests par langue, mélange de langues et conservation des termes |
| 11 | Traduction entre langues | Non vérifié | Tests de traduction dédiés, fidélité, registre et termes techniques |
| 12 | Conservation du contexte conversationnel | Présence architecturale | Persistance/assemblage du contexte et tests de tours successifs |
| 13 | Prise en compte des messages précédents | Présence architecturale | Vérifier que le pipeline transmet les tours autorisés au modèle |
| 14 | Références aux éléments précédents | Non vérifié | Références anaphoriques, éléments multiples et désambiguïsation |
| 15 | Maintien du sujet | Non vérifié | Conversations longues avec dérives de sujet |
| 16 | Gestion des changements de sujet | Non vérifié | Changement explicite/implicite et séparation des contextes |
| 17 | Suivi des conversations longues | Bloqué / non validé | Fenêtre, résumé, récupération, oubli et tests de non-confusion |
| 18 | Adaptation au contexte | Candidat partiel | Vérifier contexte complet, provenance et contraintes transmises |
| 19 | Préférences mémorisées | Bloqué | Garde-fou fail-closed, opt-in, cloisonnement et tests de révocation |
| 20 | Demande de précisions | Candidat partiel | Tests d'ambiguïté matérielle, question minimale et abstention |
| 21 | Raisonnement logique | Candidat partiel | Jeux de preuves, prémisses invalides et contre-exemples |
| 22 | Raisonnement en plusieurs étapes | Candidat partiel | Vérification intermédiaire et exécution complète via CORE |
| 23 | Résolution de problèmes | Candidat partiel | Scénarios réels, données manquantes et critères de réussite |
| 24 | Décomposition de problèmes complexes | Candidat partiel | Dépendances, ordre, limites et recomposition des résultats |
| 25 | Analyse de situations | Présence architecturale | Scénarios contextualisés avec séparation faits/hypothèses |
| 26 | Comparaison de possibilités | Candidat partiel | Critères, pondérations explicites et données manquantes |
| 27 | Relations entre éléments | Non vérifié | Tests de relations, dépendances et liens contradictoires |
| 28 | Formulation et examen d'hypothèses | Candidat partiel | Tests d'hypothèses alternatives et falsifiabilité |
| 29 | Raisonnement causal | Candidat partiel | Contre-exemples, facteurs confondants et limites causales |
| 30 | Vérification de cohérence | Candidat partiel | Validation indépendante des sorties et preuves |
| 31 | Détection de contradictions | Candidat partiel | Contradictions internes, inter-messages et inter-sources |
| 32 | Révision après nouvelles informations | Non vérifié | Réexécution contrôlée après ajout/correction d'une donnée |
| 33 | Réponses structurées | Présence architecturale | Tests de formats, complétude et respect du schéma demandé |
| 34 | Explication de concepts complexes | Non vérifié | Corpus pédagogique et vérification de l'exactitude |
| 35 | Adaptation du niveau de détail | Non vérifié | Tests de consignes de longueur et de profondeur |
| 36 | Présentation de plusieurs solutions | Présence architecturale | Couverture et non-duplication des options |
| 37 | Avantages et inconvénients | Présence architecturale | Comparaison équilibrée et critères traçables |
| 38 | Recommandations | Présence architecturale | Recommandations fondées sur objectifs et contraintes explicites |
| 39 | Justification des recommandations | Présence architecturale | Chaîne de justification vérifiable et limites |
| 40 | Reconnaissance des limites | Présence architecturale | Tests de questions hors périmètre et abstention |
| 41 | Reconnaissance de l'incertitude | Présence architecturale | Calibration, niveaux d'incertitude et sources manquantes |
| 42 | Correction des erreurs détectées | Non vérifié | Tests de correction sans introduire de nouvelles erreurs |
| 43 | Profondeur adaptative | Présence architecturale | Politique explicite de sélection de profondeur selon la tâche |
| 44 | Réponses rapides aux demandes simples | Présence architecturale | Mesures de latence par profil et qualité minimale |
| 45 | Réflexion approfondie sur problèmes complexes | Candidat partiel | Escalade de profondeur, budget et validation du résultat |
| 46 | Gestion de plusieurs consignes simultanées | Candidat partiel | Tests de priorité, conflit, conservation et refus de consignes incompatibles |
| 47 | Demandes multi-objectifs | Candidat partiel | Décomposition, dépendances, suivi d'état et synthèse finale |
| 48 | Adaptation du style | Non vérifié | Tests de styles tout en préservant exactitude et sécurité |
| 49 | Adaptation au niveau de connaissance | Non vérifié | Tests de calibration pédagogique sans supposer le niveau |
| 50 | Amélioration à partir des corrections reçues | Non vérifié | Tests de prise en compte dans la session et règles de persistance opt-in |

## 4. Architecture cible pour couvrir ces capacités

Le socle doit être orchestré par un seul CORE autorité par tâche :

1. **CORE — qualification** : reçoit la demande, identifie objectifs, contraintes, langue, ambiguïtés et niveau de risque.
2. **Contexte autorisé** : assemble uniquement les tours, préférences et éléments mémoire auxquels la politique donne accès.
3. **Moteur linguistique interchangeable** : Qwen/GGUF ou autre moteur disponible traite langage, interprétation, raisonnement et rédaction. Il ne possède ni identité ORION ni autorité de permission.
4. **Outils déterministes** : calcul, recherche, validation de schémas et opérations spécialisées lorsque nécessaires.
5. **Vérification** : contrôle cohérence, contradictions, provenance, incertitude, respect des consignes et limites.
6. **CORE — restitution** : corrige ou demande une précision, puis construit la réponse finale.
7. **Mémoire** : aucune écriture durable sans opt-in ; aucune lecture personnelle/conversationnelle avant validation du garde-fou de migration et d'intégrité.

La sélection de profondeur doit tenir compte de la complexité, du risque, de l'incertitude, des ressources et du délai. Une demande simple doit suivre un chemin court ; une demande complexe peut être décomposée en étapes séquentielles, sans parallélisme lourd non contrôlé.

## 5. Tests d'acceptation obligatoires

La certification future des 50 capacités nécessite au minimum :

- 50 tests fonctionnels dédiés, un par identifiant historique, avec entrées, sortie attendue, critères et cas négatifs.
- Des suites de tests transversales pour le contexte multi-tour, les conversations longues, les changements de sujet et les références antérieures.
- Des tests multilingues et de robustesse aux fautes, synonymes, formulations familières et phrases complexes.
- Des tests de raisonnement avec prémisses fausses, contradictions, hypothèses alternatives et nouvelles informations.
- Des tests de consignes contradictoires, multi-objectifs, priorités, demandes de clarification et limites de ressources.
- Des tests CORE end-to-end : qualification → permission → contexte autorisé → moteur → vérification → réponse.
- Des tests de non-régression, d'indisponibilité du modèle, de délai dépassé, d'annulation et de sortie mal formée.
- Des tests de confidentialité : opt-in, cloisonnement, migration incomplète, données legacy en clair, révocation et absence de persistance implicite.
- Des mesures séparées sur Android APK autonome, Termux/serveur, Linux PC et Web/PWA.

## 6. Conditions de reclassement

Une capacité ne peut passer à **VALIDÉE** que si :
1. son propriétaire CORE et son contrat sont explicites ;
2. le chemin d'exécution réel est identifié ;
3. un test dédié l'exerce dans le pipeline CORE ;
4. les cas négatifs et les permissions sont vérifiés ;
5. la sortie est contrôlée et les erreurs/incertitudes sont traitées ;
6. les environnements annoncés ont des preuves distinctes.

Un handler présent, une instruction de prompt, un nom dans un catalogue ou un test isolé ne suffisent pas. L'absence d'un test dédié signifie « non démontré », pas nécessairement « inexistant ».

## 7. Décision de périmètre recommandée

Ajouter ces 50 capacités comme **socle cognitif obligatoire de V10**, distinct des capacités produit et des 32 domaines. Conserver les identifiants historiques 01–50, relier les domaines comme une table de traçabilité versionnée, et ne pas fusionner les lignes qui se ressemblent : les recouvrements peuvent partager un moteur, mais chaque exigence doit garder son propre test.

**État final de cet audit :** 50 exigences recensées ; 0 certifiée end-to-end dans le périmètre de preuves inspecté ; plusieurs briques candidates identifiées ; validation fonctionnelle et multiplateforme à réaliser. Aucun statut opérationnel global n'est attribué.
