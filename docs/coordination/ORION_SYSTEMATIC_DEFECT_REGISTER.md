# ORION — registre systématique des défauts

**Branche :** `fix/orion-systematic-stabilization-20261218`  
**Base de départ de cette étape :** `fff85fccae34884667811e25ecf70b9deaf54c59`

> Première consolidation opérationnelle, non certifiée exhaustive. Les tests/builds GitHub sont actuellement bloqués par l'épuisement du quota. Aucun test de cette branche ni validation Infinix n'est déclaré réussi sans exécution effective.

## Statuts
- **À corriger** — défaut confirmé, correction requise.
- **Correction enregistrée** — code modifié, tests à revalider.
- **Relu et raccordé** — code relu depuis HEAD et raccordements contrôlés.
- **Tests réussis** — tests réellement exécutés avec succès.
- **Validé sur Infinix** — vérifié sur l'appareil cible.
- **Bloqué / à vérifier** — preuve manquante ou vérification impossible.

## A. Corrections déjà enregistrées

| ID | Domaine | Correction / défaut traité | État |
|---|---|---|---|
| FIX-01 | CORE | Limite d'entrée 8192 caractères, rejet avant retrieval/génération, tests dédiés | Correction enregistrée |
| FIX-02 | Routage | Mentions neutres ne déclenchent plus les personas; délégation HARMONIA bornée; null-safety | Correction enregistrée |
| FIX-03 | Provenance | Connaissance web exige une source HTTPS valide avant usage/persistance | Correction enregistrée |
| FIX-04 | Retrieval | Exceptions repository/provider signalées via retrievalWarnings au lieu de faux résultats vides | Correction enregistrée |
| FIX-05 | Mémoire | Recherche personnelle filtre PERSONAL avant ranking/limit; métadonnées réservées malformées traitées fail-closed | Correction enregistrée |
| FIX-06 | UI mémoire | personalSnapshot()/clearPersonal() limitent l'écran et l'effacement au domaine personnel | Correction enregistrée |
| FIX-07 | Capabilities | memory.search générique limité à PERSONAL, test couvrant TASK/KNOWLEDGE | Correction enregistrée |
| FIX-08 | SESHAT | Permissions READ_KNOWLEDGE/WRITE_KNOWLEDGE séparées de la mémoire personnelle | Correction enregistrée |
| FIX-09 | Inbox | Recherche générique knowledge exclut orion://inbox/ et utilise les permissions knowledge | Correction enregistrée |
| FIX-10 | Identité inbox | Identifiants d'agents enregistrés et bornes titre/contenu/query vérifiés | Correction enregistrée |
| FIX-11 | Routage SESHAT | Requester CORE fixé à orion; demande urgente limitée à l'inbox de la facette appelante | Correction enregistrée |
| FIX-12 | SESHAT spécialiste | decodeForCore/acquireForCore: SESHAT retourne les preuves au CORE sans distribution autonome | Correction enregistrée |
| FIX-13 | Collaboration | Destinataires autorisés par type de message et dépendances du plan CORE | Correction enregistrée |
| FIX-14 | Tentatives | taskId scoped; nettoyage des messages lors retry/échec/annulation; test de régression ajouté | Relu et raccordé |
| FIX-15 | CORE/Termux | Verrou Qwen séparé du verrou des opérations lourdes; une mission spécialiste reste séquentielle sous un verrou d'admission dédié, sans retenir le verrou Qwen entre étapes/handoffs/QA. Tests de concurrence ajoutés, non exécutés | Correction enregistrée |
| FIX-16 | Android agents | Runtime déconnecté du dispatcher hiérarchique; submitMission enregistre une seule étape du responsable; les anciennes missions préfixées sont exécutées comme une seule étape, sans création de tâches enfants. Tests adaptés, non exécutés | Correction enregistrée |
| FIX-17 | Android CORE | `enqueueDelegatedAgentTask` ne fabrique plus le préfixe historique de délégation : le responsable reçoit l'objectif brut comme étape unique, cohérente avec le runtime sans fan-out. La continuation dynamique reste OPEN-20. Pas de test ajouté/exécuté pour ce nettoyage | Correction enregistrée, validation requise |

Les tests associés à FIX-01..FIX-14 ont été ajoutés historiquement, mais ne sont pas réputés exécutés sur le HEAD actuel. FIX-14 a été relu dans les fichiers collaboration et MasterAgent à la base indiquée.

## B. Défauts connus à solder

| ID | Priorité | Domaine | Point à solder | État |
|---|---:|---|---|---|
| OPEN-01 | P0 | CORE | Le pipeline conversationnel construit un Master Agent isolé par requête; c'est aussi une frontière d'isolation d'état, donc ne pas le fusionner avec le Master Agent des facettes sans preuve. Vérifier les contrats communs et confirmer si une unification est réellement nécessaire | Bloqué / à vérifier |
| OPEN-02 | P0 | Validation CORE | Fallback SESHAT direct retiré : la réponse générale repasse par le Master Agent configuré et son contrôle de tâche; test de non-régression ajouté, exécution en attente | Relu et raccordé |
| OPEN-03 | P0 | Autorité | `openMission()` rendu `internal` : la création d'espaces de collaboration n'est plus exposée comme API publique; `contextFor()` et le constructeur du contexte restent internes, et MasterAgent émet le contexte à partir des tâches validées. Limite : `internal` protège la frontière de module Kotlin, pas contre du code compromis dans le même module; aucun mécanisme cryptographique de capacité n'est justifié à ce stade. Tests/builds en attente | Relu et raccordé |
| OPEN-04 | P1 | Collaboration | TTL purgé avant envoi et réception; session fermable de façon idempotente, fermeture vide la file et bloque tout nouvel échange; MasterAgent ferme la session sur les sorties normales et les retours anticipés après création; tests TTL et fermeture ajoutés. Tests/builds non exécutés | Relu et raccordé |
| OPEN-05 | P1 | Collaboration | Politique corrigée : dépendances HARMONIA explicites = allowlist stricte; sans dépendances, HARMONIA reçoit les résultats des autres tâches comme synthèse finale. Test de régression ajouté, exécution en attente | Relu et raccordé |
| OPEN-06 | P1 | Knowledge | Vérification du contrat : le dépôt Android plafonne lui-même à 5 000 éléments (`MAX_KNOWLEDGE_ITEMS`), exactement la capacité demandée par `MAX_KNOWLEDGE_SCAN`; les entrées inbox sont filtrées après le scan complet, avant la limite utilisateur. Pas de perte due au plafond dans le dépôt actuel. Test de frontière ajouté avec 4 999 entrées privées puis une entrée partagée; exécution en attente. À revisiter si un dépôt paginé ou de capacité supérieure est introduit | Relu et raccordé |
| OPEN-07 | P1 | Intégration | Inspection statique sur HEAD : signatures `openMission`, `contextFor`, `receive`, `close`, `discardPendingMessagesFromTask` cohérentes entre implémentation, `OrionMasterAgent` et les deux suites de tests; visibilité `internal` des points de création/contexte/session cohérente. Aucun appel ancien relevé dans les fichiers collaboration concernés. Compilation et exécution des tests toujours en attente du quota | Relu et raccordé |
| OPEN-08 | P1 | Architecture | CORE Termux sélectionne les équipes, orchestre les étapes séquentielles, handoffs, budget et QA; le verrou Qwen ne couvre désormais que les générations, tandis qu'un verrou d'admission distinct garde une seule mission spécialiste active. Les services déterministes indépendants ne doivent pas utiliser le verrou Qwen. `OrionAgentSwarm` reste un exécuteur d'étape avec journal chiffré. Côté Android, l'ancien dispatcher hiérarchique est déconnecté du runtime; `submitMission` crée une seule étape et les anciennes missions préfixées sont migrées sans fan-out. Les tests concernés ont été adaptés mais non exécutés. Le planificateur `OrionMasterAgent`/ `OrionAgentPlanBuilder` qui construit encore un graphe complet avant exécution reste à harmoniser (OPEN-20). THOTH reste bloqué tant que ses services déterministes ne sont pas raccordés. | Correction enregistrée; validation requise |
| OPEN-09 | P1 | Sessions | Vérifier isolation des historiques, styles, identités de session ORION/ATHENA/SESHAT/HARMONIA/THOTH et transfert minimal de contexte. Point concret à traiter : les messages sont adressés à `agentId` et `receive()` ne filtre pas par `taskId`; si un plan réutilise le même spécialiste dans plusieurs tâches, une tâche peut consommer un message destiné au rôle de ce spécialiste dans une autre tâche | À corriger |
| OPEN-10 | P1 | Qwen/Termux | Readiness ne prouve pas la génération réelle; vérifier llama-server, port 8080, fallback adaptatif, erreurs et diagnostics | Bloqué / à vérifier |
| OPEN-11 | P1 | Routage/performance | Sous Termux, le verrou de génération Qwen et le verrou des opérations explicitement partagées sont désormais distincts; les missions spécialistes ne conservent plus le verrou Qwen entre les étapes. `run_heavy` ne doit être réservé qu'aux ressources réellement partagées. La calculatrice, l'analyse d'intention, la mémoire et le retrieval Web restent hors verrou Qwen. Aucun test de concurrence n'a encore été exécuté. | Validation requise |
| OPEN-12 | P1 | Android-Termux | Vérifier bridge, démarrage/arrêt, permissions, identité commune, disponibilité et erreurs bout en bout | Bloqué / à vérifier |
| OPEN-13 | P1 | Mémoire/sécurité | Vérifier chiffrement verrouillé, séparation PERSONAL/KNOWLEDGE/TASK/inbox et refus fail-closed en situation réelle | Bloqué / à vérifier |
| OPEN-14 | P2 | Bibliothèque | OrionResearchKnowledgeService est conçu mais non prouvé implémenté; inventorier composants existants et éviter les doublons | À corriger |
| OPEN-15 | P2 | Bibliothèque | Vérifier droits, intégrité, extraction/OCR, chunking, déduplication, indexation plein texte, récupération, quotas et reprise | À corriger |
| OPEN-16 | P2 | Diagnostics | Vérifier propagation des causes Qwen jusqu'à l'interface et confidentialité/rotation des journaux | Bloqué / à vérifier |
| OPEN-17 | P2 | Tests | Reconstituer matrice unitaires/intégration/smoke/non-régression; résultats historiques ne prouvent pas le HEAD actuel | Bloqué / à vérifier |
| OPEN-18 | P2 | Infinix | Validation finale Termux + Android sur Infinix après tests; aucun verdict opérationnel avant preuve | Bloqué / à vérifier |
| OPEN-20 | P1 | Android orchestration | `OrionAgentPlanBuilder` construit encore un graphe complet de tâches avant l'exécution; `OrionMasterAgent` déroule ensuite ce graphe séquentiellement. La séquentialité est bonne, mais le prochain spécialiste n'est pas encore recalculé par CORE après chaque résultat. En parallèle, le chemin de file `OrionAgentOrchestrator.submitMission` n'exécute désormais qu'une étape; il faut raccorder un pilote CORE qui examine le résultat et soumet explicitement l'étape suivante, sinon une mission complexe s'arrête après son responsable initial. Le point d'entrée `OrionCore.enqueueDelegatedAgentTask` a été nettoyé pour transmettre l'objectif brut, sans générer de marqueur de délégation devenu inutile; cela n'ajoute pas encore le pilote de continuation. Remplacer progressivement le graphe prédéfini par un cycle décision CORE → étape unique → résultat → décision suivante, sans casser checkpoints, cancellation, isolation de session ni QA indépendante. Le journal chiffré `OrionMissionCheckpoint` conserve uniquement la liste des tâches et résultats; `resumeMission` reconstruit un plan figé et `OrionMasterAgent.execute` exige une correspondance exacte avec le checkpoint. Une continuation dynamique doit donc persister chaque décision/étape ajoutée et sa version avant exécution, sinon la reprise après redémarrage devient impossible ou ambiguë. | À corriger |
| OPEN-22 | P1 | Reprise dynamique | Journal v2 : version de politique CORE et séquence bornée de décisions stockées dans le même snapshot chiffré que le graphe. Lecture v1 conservée avec étiquetage `legacy-static-plan-v1`, réécriture v2 au prochain save. `OrionMasterAgent` refuse désormais les reprises d'une politique incompatible. Le contrat `saveCoreTransition` construit décision + tâches dans un snapshot unique; l'implémentation Android compare d'abord le checkpoint courant à la dernière version authentifiée sous verrou, refusant les écritures périmées. Tests de modèle et test instrumenté de transition valide/périmée ajoutés, non exécutés. Reste à appeler ce contrat depuis le cycle CORE réel, persister avant dispatch, puis éprouver crash/reprise sur appareil | Schéma, contrôle de version et protection anti-écriture périmée enregistrés; raccordement CORE et validation requises |
| OPEN-21 | P2 | Android QA | La mise en file des revues QA et des corrections est déclenchée depuis `OrionAgentWorker` via `AndroidOrionAgentRuntime`. Vérifier que le Worker reste un adaptateur de cycle de vie et que CORE demeure propriétaire de la politique QA, des verdicts et des limites de correction | À corriger |
| OPEN-19 | P2 | Bibliothèque ZIM/Kiwix | Nouvelle exigence architecturale approuvée : catalogue OPDS facultatif, découverte/présentation des archives, confirmation utilisateur, téléchargement direct avec reprise et contrôle d'intégrité, stockage documentaire, indexation et recherche ZIM hors ligne sans dépendance à l'application Kiwix. Architecture à concevoir; aucune implémentation/test revendiqué | À corriger |

## C. Ordre de traitement
1. Autorité CORE et validation finale : OPEN-01 à OPEN-03.
2. Collaboration : OPEN-04 à OPEN-07, puis revalidation FIX-13/FIX-14.
3. Architecture unifiée et sessions : OPEN-08/OPEN-09/OPEN-20/OPEN-21.
4. Qwen, Termux, Android et mémoire : OPEN-10 à OPEN-13, OPEN-16.
5. Bibliothèque documentaire : OPEN-14/OPEN-15.
6. Tests et validation appareil : OPEN-17/OPEN-18.
7. Une fois les défauts connus soldés ou bloqués avec preuve : second scan exhaustif A à Z et corrections finales.

## D. Règles de clôture
- Pas de statut « Relu et raccordé » sans relecture depuis HEAD et contrôle des call sites.
- Pas de statut « Tests réussis » sans exécution réelle sur la version concernée.
- Pas de statut « Validé sur Infinix » sans observation sur le téléphone cible.
- Chaque correction reste petite, traçable et accompagnée de tests pertinents.
- Ne jamais modifier main ni fusionner sans autorisation explicite.
