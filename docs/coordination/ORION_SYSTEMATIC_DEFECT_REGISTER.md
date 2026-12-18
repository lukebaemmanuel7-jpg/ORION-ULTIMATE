# ORION — registre systématique des défauts

**Branche :** `fix/orion-systematic-stabilization-20261218`  
**Base vérifiée :** `590223db4e002c4fd687616e5e8a7a8d67f71814`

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
| OPEN-08 | P1 | Architecture | Premier raccordement CORE enregistré dans `orion_termux_runtime.py` : le runtime conserve le moteur brut dans `model_backend`, crée une seule instance `OrionCore(model_backend)`, puis expose `self.model = self.core.model` (`SerializedModel`). Les quatre chemins de génération du runtime (conversation et fallbacks) utilisent désormais cette façade; `TranslationService` reçoit la même instance via `LocalModelTranslationProvider`; `OrionAgentSwarm` reçoit également `self.model`, donc ses générations passent par le même coordinateur lorsqu'il est actif. `health()` et les méthodes de gestion restent déléguées au moteur brut; le statut runtime expose `core.status()`. Test d'intégration ajouté pour vérifier l'instance CORE unique, l'identité de la façade partagée avec le fournisseur de traduction, la délégation health et le passage conversationnel. Tests unitaires `test_orion_core.py` ajoutés à l'étape précédente. Tests non exécutés (quota indisponible). Reste à vérifier le câblage sur Termux, ajouter une preuve de génération via l'agent actif, et migrer l'ancien swarm/commandes `/agents run` et `/agents run-all` vers les facettes séquentielles sans perdre les compétences lecture seule/catalogue de rôles. | À corriger |
| OPEN-09 | P1 | Sessions | Vérifier isolation des historiques, styles, identités de session ORION/ATHENA/SESHAT/HARMONIA/THOTH et transfert minimal de contexte. Point concret à traiter : les messages sont adressés à `agentId` et `receive()` ne filtre pas par `taskId`; si un plan réutilise le même spécialiste dans plusieurs tâches, une tâche peut consommer un message destiné au rôle de ce spécialiste dans une autre tâche | À corriger |
| OPEN-10 | P1 | Qwen/Termux | Readiness ne prouve pas la génération réelle; vérifier llama-server, port 8080, fallback adaptatif, erreurs et diagnostics | Bloqué / à vérifier |
| OPEN-11 | P1 | Routage | Cartographie partielle confirmée : la calculatrice (`calculate_simple`), l'analyse d'intention, la recherche mémoire et le retrieval Web sont déterministes/réseau et ne doivent pas attendre le verrou Qwen; la synthèse finale, la traduction locale, le fallback Qwen et les appels agent sont des inférences à sérialiser. Le verrou CORE unique n'est pas encore raccordé au runtime (voir OPEN-08). Vérifier le routage avant toute génération pour éviter Qwen inutile, puis tester concurrence et absence de blocage des chemins déterministes | À corriger |
| OPEN-12 | P1 | Android-Termux | Vérifier bridge, démarrage/arrêt, permissions, identité commune, disponibilité et erreurs bout en bout | Bloqué / à vérifier |
| OPEN-13 | P1 | Mémoire/sécurité | Vérifier chiffrement verrouillé, séparation PERSONAL/KNOWLEDGE/TASK/inbox et refus fail-closed en situation réelle | Bloqué / à vérifier |
| OPEN-14 | P2 | Bibliothèque | OrionResearchKnowledgeService est conçu mais non prouvé implémenté; inventorier composants existants et éviter les doublons | À corriger |
| OPEN-15 | P2 | Bibliothèque | Vérifier droits, intégrité, extraction/OCR, chunking, déduplication, indexation plein texte, récupération, quotas et reprise | À corriger |
| OPEN-16 | P2 | Diagnostics | Vérifier propagation des causes Qwen jusqu'à l'interface et confidentialité/rotation des journaux | Bloqué / à vérifier |
| OPEN-17 | P2 | Tests | Reconstituer matrice unitaires/intégration/smoke/non-régression; résultats historiques ne prouvent pas le HEAD actuel | Bloqué / à vérifier |
| OPEN-18 | P2 | Infinix | Validation finale Termux + Android sur Infinix après tests; aucun verdict opérationnel avant preuve | Bloqué / à vérifier |
| OPEN-19 | P2 | Bibliothèque ZIM/Kiwix | Nouvelle exigence architecturale approuvée : catalogue OPDS facultatif, découverte/présentation des archives, confirmation utilisateur, téléchargement direct avec reprise et contrôle d'intégrité, stockage documentaire, indexation et recherche ZIM hors ligne sans dépendance à l'application Kiwix. Architecture à concevoir; aucune implémentation/test revendiqué | À corriger |

## C. Ordre de traitement
1. Autorité CORE et validation finale : OPEN-01 à OPEN-03.
2. Collaboration : OPEN-04 à OPEN-07, puis revalidation FIX-13/FIX-14.
3. Architecture unifiée et sessions : OPEN-08/OPEN-09.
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
