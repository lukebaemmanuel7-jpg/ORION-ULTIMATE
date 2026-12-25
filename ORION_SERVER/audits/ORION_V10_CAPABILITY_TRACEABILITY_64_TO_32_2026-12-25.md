# ORION V10 — matrice provisoire de traçabilité des 64 capacités historiques vers les 32 domaines

**Statut :** PROPOSITION TECHNIQUE — revue métier et validation utilisateur requises  
**Date :** 25 décembre 2026  
**Branche :** `audit/orion-v10-paper-readiness-20261225`  
**Références :** `docs/coordination/ORION_CAPABILITY_REGISTER_64.json` sur `feat/orion-32-main-domains-v1-20261222` ; `src/core/OrionMainDomainCatalog.ts` sur la même branche.

## 1. Objet

Le registre historique contient 64 capacités (50 P1 et 14 P2), mais ne comporte aucun lien explicite vers les 32 domaines. La présente matrice propose un premier rattachement sémantique à partir des libellés et missions des domaines.

**Ce rattachement n'est pas une décision historique ni une validation utilisateur.** Il doit être revu. Les capacités du module ORION_CORE sont marquées comme transversales : CORE porte la politique et la restitution, et non un domaine métier exclusif. Les domaines secondaires indiquent les fonctions métier qui soutiennent la capacité.

## 2. Convention

- Les numéros de domaine sont ceux du catalogue V1.
- Plusieurs domaines peuvent contribuer à une capacité.
- Le premier domaine indiqué est le rattachement principal proposé, sauf les entrées « CORE transverse ».
- Les capacités peuvent se recouvrir ; conserver les 64 identifiants historiques et ne pas fusionner les lignes.
- Le statut source reste `audit_pending` jusqu'à audit du code, preuve de raccordement et tests exécutés.
- Les lignes P1/P2 restent dans leurs phases historiques ; le rattachement ne change pas leur priorité.

## 3. Matrice

| ID | Phase | Capacité historique | Domaine(s) proposé(s) | Justification synthétique | Statut source |
|---:|---|---|---|---|---|
| 01 | P1 | Compréhension du langage naturel | 01 | Intention, entités et contraintes de la demande. | `audit_pending` |
| 02 | P1 | Compréhension des phrases complexes | 01,02 | Analyse syntaxique et logique de formulations imbriquées. | `audit_pending` |
| 03 | P1 | Synonymes et formulations équivalentes | 01 | Normalisation sémantique sans perte d'intention. | `audit_pending` |
| 04 | P1 | Langage familier | 01 | Compréhension des variantes non formelles. | `audit_pending` |
| 05 | P1 | Tolérance aux fautes de frappe et de langue | 01 | Robustesse linguistique et signalement d'ambiguïté. | `audit_pending` |
| 06 | P1 | Compréhension d'instructions complexes | 01,04 | Extraction des consignes, priorités et contraintes. | `audit_pending` |
| 07 | P1 | Reconnaissance des intentions | 01 | Classification d'intention proposée à CORE. | `audit_pending` |
| 08 | P1 | Compréhension des demandes implicites | 01,04 | Inférence prudente, clarification en cas d'incertitude. | `audit_pending` |
| 09 | P1 | Interprétation contextuelle du sens | 04,01 | Résolution selon contexte autorisé. | `audit_pending` |
| 10 | P1 | Compréhension multilingue | 01 | Traitement linguistique multilingue. | `audit_pending` |
| 11 | P1 | Traduction entre langues | 01,21 | Transformation linguistique et rédaction. | `audit_pending` |
| 12 | P1 | Conservation du contexte conversationnel | 05,04 | Continuité de dialogue, sans persistance implicite. | `audit_pending` |
| 13 | P1 | Prise en compte des messages précédents | 05,04 | Réutilisation du contexte conversationnel autorisé. | `audit_pending` |
| 14 | P1 | Résolution des références implicites | 04,01 | Résolution des pronoms et référents. | `audit_pending` |
| 15 | P1 | Suivi du sujet | 05,04 | Suivi du fil conversationnel. | `audit_pending` |
| 16 | P1 | Gestion des changements de sujet | 05,04 | Détection de rupture et réinitialisation du contexte utile. | `audit_pending` |
| 17 | P1 | Conversations longues | 05,04 | Gestion du contexte étendu et des limites de fenêtre. | `audit_pending` |
| 18 | P1 | Adaptation au contexte | 04 | Adaptation à l'objectif, contraintes et ressources. | `audit_pending` |
| 19 | P1 | Préférences mémorisées | 04,12 | Lecture mémoire personnelle uniquement selon opt-in. | `audit_pending` |
| 20 | P1 | Demandes de précisions | 01,04 | Clarification ciblée avant action ambiguë. | `audit_pending` |
| 21 | P1 | Raisonnement logique | 02 | Chaînes logiques vérifiables. | `audit_pending` |
| 22 | P1 | Raisonnement en plusieurs étapes | 02,11 | Décomposition et séquençage d'une tâche. | `audit_pending` |
| 23 | P1 | Résolution de problèmes | 02 | Analyse et résolution avec limites explicites. | `audit_pending` |
| 24 | P1 | Décomposition des problèmes | 02,11 | Sous-problèmes, dépendances et ordre. | `audit_pending` |
| 25 | P1 | Analyse de situations | 02,03 | Analyse de contexte et critères. | `audit_pending` |
| 26 | P1 | Comparaison de possibilités | 03 | Comparaison multi-critères. | `audit_pending` |
| 27 | P1 | Identification des relations | 02 | Relations logiques, causales ou structurelles. | `audit_pending` |
| 28 | P1 | Formulation et examen d'hypothèses | 02,14 | Hypothèses, preuves, réfutation et incertitude. | `audit_pending` |
| 29 | P1 | Raisonnement causal | 02,14 | Distinction corrélation/causalité et conditions. | `audit_pending` |
| 30 | P1 | Vérification de cohérence | 02,31 | Contrôle logique et cohérence des données. | `audit_pending` |
| 31 | P1 | Détection de contradictions | 02,31 | Détection et qualification de contradictions. | `audit_pending` |
| 32 | P1 | Révision après nouvelles informations | 02,04 | Mise à jour contrôlée des conclusions. | `audit_pending` |
| 33 | P1 | Réponses structurées | CORE transverse; domaine 05 | Format de restitution sous contrôle CORE. | `audit_pending` |
| 34 | P1 | Explication de concepts complexes | CORE transverse; domaines 02,21 | Synthèse explicative et adaptation du contenu. | `audit_pending` |
| 35 | P1 | Adaptation du niveau de détail | CORE transverse; domaines 04,05 | Politique de présentation selon demande. | `audit_pending` |
| 36 | P1 | Présentation de plusieurs solutions | CORE transverse; domaines 03,05 | Restitution de plusieurs options comparables. | `audit_pending` |
| 37 | P1 | Avantages/inconvénients | CORE transverse; domaine 03 | Présentation des compromis. | `audit_pending` |
| 38 | P1 | Recommandations | CORE transverse; domaine 03 | Recommandation conditionnelle soumise à validation CORE. | `audit_pending` |
| 39 | P1 | Justification des recommandations | CORE transverse; domaines 02,03 | Traçabilité des critères et arguments. | `audit_pending` |
| 40 | P1 | Reconnaissance des limites | CORE transverse; domaines 02,05 | Signalement des limites et dépendances absentes. | `audit_pending` |
| 41 | P1 | Reconnaissance de l'incertitude | CORE transverse; domaines 02,31 | Qualification de l'incertitude et des preuves. | `audit_pending` |
| 42 | P1 | Correction des erreurs détectées | CORE transverse; domaines 02,31 | Correction avec conservation de la provenance. | `audit_pending` |
| 43 | P1 | Profondeur adaptative | 04,02 | Ajustement du niveau d'analyse aux enjeux. | `audit_pending` |
| 44 | P1 | Réponses rapides | 05,04 | Réponse courte lorsque les règles le permettent. | `audit_pending` |
| 45 | P1 | Analyse approfondie | 02,03 | Analyse approfondie avec ressources bornées. | `audit_pending` |
| 46 | P1 | Gestion de plusieurs consignes | 01,04,11 | Extraction et hiérarchisation des consignes. | `audit_pending` |
| 47 | P1 | Gestion de demandes multi-objectifs | 03,11,09 | Arbitrage objectifs, dépendances et planification. | `audit_pending` |
| 48 | P1 | Adaptation du style | 05,21 | Présentation et rédaction adaptées. | `audit_pending` |
| 49 | P1 | Adaptation au niveau de connaissance | 04,05 | Ajustement pédagogique. | `audit_pending` |
| 50 | P1 | Amélioration à partir des corrections reçues | 04,05 | Application dans la session ; apprentissage durable interdit sans autorisation. | `audit_pending` |
| 51 | P2 | Compréhension du langage naturel renforcée | 01 | Extension de la capacité 01, même domaine principal. | `audit_pending` |
| 52 | P2 | Compréhension contextuelle approfondie | 04,05 | Extension de contexte et dialogue. | `audit_pending` |
| 53 | P2 | Reconnaissance avancée des intentions et formulations | 01,04 | Extension de l'analyse d'intention. | `audit_pending` |
| 54 | P2 | Gestion avancée des conversations longues | 05,04 | Fenêtrage, résumé contrôlé et reprise. | `audit_pending` |
| 55 | P2 | Raisonnement et résolution de problèmes renforcés | 02 | Extension du raisonnement. | `audit_pending` |
| 56 | P2 | Analyse des situations complexes | 02,03 | Analyse multidimensionnelle. | `audit_pending` |
| 57 | P2 | Comparaison approfondie de plusieurs solutions | 03 | Analyse multicritère approfondie. | `audit_pending` |
| 58 | P2 | Argumentation et explication | 02,05 | Arguments, justification et restitution. | `audit_pending` |
| 59 | P2 | Détection avancée des contradictions | 02,31 | Contradictions entre sources, hypothèses et résultats. | `audit_pending` |
| 60 | P2 | Autocorrection | 02,04 | Révision contrôlée sans masquer l'historique d'erreur. | `audit_pending` |
| 61 | P2 | Réflexion adaptative | 04,02 | Ajustement du raisonnement ; aucune modification durable automatique. | `audit_pending` |
| 62 | P2 | Questions de clarification intelligentes | 01,04 | Question minimale utile pour lever l'ambiguïté. | `audit_pending` |
| 63 | P2 | Initiatives et suggestions pertinentes | CORE transverse; domaines 09,12 | Suggestion seulement ; aucune action externe implicite. | `audit_pending` |
| 64 | P2 | Gestion avancée de demandes multiples | CORE transverse; domaines 09,11 | File, priorité et séquencement gouvernés par CORE. | `audit_pending` |

## 4. Règles de validation de chaque rattachement

Pour chaque ligne, le réviseur doit :
1. vérifier la mission et les capacités déclarées dans le domaine cible ;
2. vérifier qu'un propriétaire de service existe réellement ;
3. identifier les modules/fichiers et la branche/commit qui implémentent la capacité ;
4. confirmer le point d'entrée CORE et la politique d'autorisation ;
5. définir les entrées/sorties, dépendances et erreurs ;
6. définir au moins un test nominal, un test de refus/permission, un test de limite et un test de panne ;
7. vérifier les règles de mémoire, conservation et injection LLM ;
8. confirmer la parité Android autonome / Termux / PC, ou documenter explicitement les plateformes non prises en charge ;
9. conserver `audit_pending` tant que les preuves ne satisfont pas le niveau de maturité revendiqué.

## 5. Cas nécessitant une attention particulière

- **Capacités 12–20 :** distinguer le contexte conversationnel temporaire, la mémoire opérationnelle et la mémoire personnelle persistante. Le contexte de session ne donne pas le droit de persister.
- **Capacités 19 et 50 :** les préférences et corrections ne deviennent des données mémorisées durables qu'avec les contrôles d'opt-in applicables.
- **Capacités 33–42 :** elles relèvent en partie de la responsabilité transversale de CORE ; ne pas créer un « domaine CORE » parmi les 32 ni déléguer la validation finale.
- **Capacités 47 et 64 :** la gestion multi-objectifs et multi-demandes doit respecter la politique de file et la limite d'admission définie par le runtime retenu.
- **Capacités 50 et 61 :** aucune auto-modification ou apprentissage durable des paramètres/modèles sans autorisation explicite, provenance et mécanisme de retour arrière.
- **Capacités 63–64 :** une suggestion ou une file de tâches ne vaut pas autorisation d'exécuter une action externe.

## 6. Décisions restant à prendre

1. Confirmer ou corriger les rattachements proposés.
2. Identifier les capacités réellement transversales et les séparer des capacités métier.
3. Ajouter les liens de code et les preuves d'implémentation après inspection exhaustive.
4. Compléter le contrat détaillé de chaque ligne avec propriétaire, interfaces, permissions, dépendances, scénarios et critères d'acceptation.
5. Mettre à jour le registre canonique uniquement après revue, sans attribuer de statut positif sur la seule base de cette matrice.

**Conclusion :** 64/64 capacités sont maintenant représentées dans une première matrice de rattachement, mais 0/64 ne doit être considéré comme validé par ce document seul. Cette matrice accélère la revue ; elle ne remplace ni l'audit du code ni l'arbitrage utilisateur.
