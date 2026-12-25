# ORION V10 — audit du contexte, de la mémoire et de l'orchestration

**Date :** 26 décembre 2026
**Branche de remédiation :** `repair/orion-v10-memory-consent-hardening-20261226`
**Révision vérifiée :** `5a5140f0a4fb4af99d1483eb5dc80139e53db694`
**Statut :** correctifs de code préparés ; validation automatisée et E2E en attente

## 1. Résumé

Le code examiné démontre un pipeline conversationnel CORE réel : récupération du contexte, bornage des tours, recherche mémoire, recherche de connaissances locales, recherche Web conditionnelle, génération par passerelle de modèle et repli si le modèle est indisponible.

Il démontre également des politiques de six espaces mémoire, des contrôles d'accès, un coffre privé verrouillé par défaut et une orchestration séquentielle de tâches dépendantes.

Une première série de remédiations a été appliquée sur la branche de réparation : les chemins de lecture/écriture passent par CORE, le spécialiste mémoire reçoit son fournisseur depuis CORE, les adaptateurs non cloisonnés sont ignorés et le consentement personnel est refusé par défaut sans preuve d'intégrité de migration.

La mémoire n'est toutefois pas certifiée :
- `memoryAccessRoutedByCore` est maintenant vrai dans le candidat, mais les nouveaux tests n'ont pas encore été exécutés.
- `verifyPersonalMemoryIntegrity` est absent par défaut et retourne donc un refus ; aucun adaptateur V3 n'a encore fourni de preuve réelle.
- `private_vault` est explicitement déclaré volatile ; chiffrement au repos, export et restauration restent désactivés.
- Le statut de connexion mémoire reste `DEGRADE` jusqu'à preuve du chiffrement, de l'intégrité de migration et de la récupération chiffrée.
- Le spécialiste de synthèse et certains chemins de génération n'ont toujours pas de contrat de contexte commun.

## 2. Preuves positives dans le code

### 2.1 Pipeline conversationnel CORE

Dans `src/core/OrionCore.ts`, `runConversationPipeline(normalized, previousConversation)` :
1. appelle `boundConversation(previousConversation)` ;
2. recherche les éléments mémoire via `searchMemory` ;
3. interroge la base locale de connaissances ;
4. ne fait une recherche Web que si la recherche externe est activée, si des résultats locaux manquent et si la demande justifie une recherche ;
5. déduplique et borne les connaissances fusionnées ;
6. ne persiste les résultats Web que si `allowRetrievedKnowledgePersistence()` l'autorise explicitement ;
7. transmet `conversationContext`, `memories` et `knowledge` au `modelGateway.generate()` ;
8. retourne une réponse de repli lorsque le moteur ne fournit aucun résultat.

**Conclusion :** conservation du contexte et adaptation contextuelle disposent d'une implémentation réelle dans ce chemin CORE. La couverture de toutes les situations (références complexes, changement de sujet, conversation très longue) reste à tester.

### 2.2 Bornage du contexte

`boundConversation()` conserve les derniers tours selon `maxHistoryMessages`, limite le contenu de chaque message et répartit le budget restant entre les tours sélectionnés. Le dossier d'architecture et le registre mentionnent une cible de 24 tours / 8 000 caractères ; la valeur effective doit être relue dans le constructeur et verrouillée par tests, plutôt que déduite du commentaire de registre.

Tests requis : ordre chronologique, conservation des tours les plus récents, messages vides, très longs messages, budget saturé, rôles inconnus, Unicode et références à des éléments anciens évincés du contexte.

### 2.3 Six espaces mémoire

`OrionMemorySpaces.ts` définit :
- `personal` : consentement utilisateur et provenance ;
- `operational` : contexte de mission isolé ;
- `experiential` : retours validés, non injectés automatiquement ;
- `knowledge` : documents et éléments sourcés ;
- `system` : état technique CORE, écriture réservée à CORE ;
- `private_vault` : verrouillé par défaut, déverrouillage explicite, jamais injecté dans le LLM ni transmis à la recherche externe.

Le gestionnaire fournit `canAccess()`, `searchSpace()`, `record()`, un inventaire de backends et un état de verrouillage du coffre. Un fait ne peut être enregistré comme vérifié sans approbation utilisateur explicite.

### 2.4 Raccordement mémoire observé dans CORE

Le constructeur de `OrionCore` :
- lie les espaces personnel et opérationnel à `OrionIntelligentMemory` lorsque ce service est fourni ;
- lie la bibliothèque de connaissances à la recherche locale ;
- lie la mémoire système au journal d'audit CORE ;
- utilise `searchSpace()` pour les lectures personnelles/opérationnelles lorsque le service mémoire intelligent est présent ;
- respecte le réglage `personalMemoryEnabled` dans ce chemin.

Cependant, les espaces expérientiel et coffre privé sont actuellement des collections détenues par `OrionMemorySpacesManager`, pas une preuve d'un stockage persistant chiffré durable. La présence d'un espace ne signifie pas qu'il dispose déjà de toutes les fonctions de stockage, sauvegarde, chiffrement et récupération attendues.

## 3. Lacunes et risques à fermer

### M01 — Routage mémoire global (correctif de code appliqué ; validation en attente)

Sur la branche de remédiation, `getMemorySpacesManager()` n'expose plus que des méthodes d'observation. Les opérations de mémoire personnelle, opérationnelle, expérientielle et du coffre passent par des méthodes CORE. `OrionMasterAgent` reçoit le fournisseur mémoire depuis `OrionCore.orchestrateRequest()` ; un plan contenant une tâche mémoire sans fournisseur CORE est refusé avec `memory_access_not_routed_by_core`. L'instantané expose désormais `memoryAccessRoutedByCore: true`.

**Reste à faire :** exécuter les tests ajoutés, rechercher les intégrations externes qui contournent encore CORE et réaliser un test E2E de tous les points d'entrée. Le statut n'est pas certifié avant ces vérifications.

### M02 — Repli mémoire non cloisonné (correctif de code appliqué ; validation en attente)

Le chemin `searchMemory` n'appelle plus `params.searchMemory` lorsque `intelligentMemory` est absent : il renvoie une mémoire vide. Le spécialiste mémoire utilise exclusivement le fournisseur transmis par CORE dans les parcours orchestrés. `OrionMasterAgent` refuse une tâche mémoire autonome sans ce fournisseur. Le mode sans mémoire reste disponible.

**Reste à faire :** vérifier les autres appels directs au modèle et les adaptateurs des surfaces Android, serveur, Termux et Web ; exécuter les tests de non-régression.

### M03 — Migration et chiffrement mémoire V3 (bloquant)

L'audit de la branche `fix/v3-memory-contract-20261225` a relevé que le déchiffreur legacy peut restituer les anciens enregistrements en clair pendant la migration. La présence d'un adaptateur de chiffrement n'établit donc pas à elle seule que toute la mémoire est chiffrée.

**Décision :** `OrionCore` accepte maintenant un vérificateur `verifyPersonalMemoryIntegrity` ; absent ou en erreur, il retourne `false`. L'accès personnel exige à la fois le consentement utilisateur et ce vérificateur. Le défaut est donc fail-closed. Aucun vérificateur V3 réel n'est encore raccordé : la mémoire personnelle demeure désactivée dans le candidat normal. Ajouter les tests mélangeant entrées legacy en clair et chiffrées, migration interrompue, reprise, clé absente et corruption. Ne pas activer la mémoire personnelle serveur avant cette fermeture.

### M04 — Cloisonnement du coffre privé à démontrer de bout en bout

La politique du coffre reste partielle. Le stockage est désormais nommé honnêtement `Coffre privé volatile` : il réside en mémoire vive, sans preuve de chiffrement au repos ni persistance. Les fonctions nommées sauvegarde chiffrée renvoient volontairement un résultat vide/refusé tant qu'un adaptateur de chiffrement authentifié et la gestion des clés par plateforme ne sont pas raccordés. Le verrouillage et l'exclusion LLM/recherche externe sont conservés. L'export/restauration E2E reste bloquant.

### M05 — Contexte et mémoire dans les agents spécialisés

Le spécialiste mémoire est maintenant alimenté par CORE, mais le spécialiste de synthèse `conversationAgent` appelle encore le modèle avec `conversation: []` et `memories: []`. Le chemin d'analyse locale de domaine dans `OrionCore` transmet également des listes vides. Les artefacts dépendants sont injectés comme connaissances, sans historique commun ni provenance de contexte.

**Décision :** définir un contrat de contexte commun (historique borné, mémoire autorisée, connaissances sourcées, provenance, budget et marqueur de troncature) pour tous les chemins de génération. Tout chemin sans contexte doit le déclarer explicitement.

### M06 — Construction de plan fondée sur des mots-clés

`buildAgentPlan()` normalise accents et ponctuation, puis détecte des intentions mémoire/recherche/calcul avec des listes de termes et expressions. C'est un routeur déterministe utile, mais insuffisant pour prouver la reconnaissance générale des synonymes, formulations familières, demandes implicites et intentions complexes.

**Décision :** garder le routage déterministe comme première couche rapide, puis autoriser une qualification linguistique bornée par le moteur, avec validation CORE et tests de faux positifs/faux négatifs. Aucune action sensible ne doit être déclenchée par une intention seulement supposée.

### M07 — Contradictions entre registres de statut et exécution réelle

Le registre des 14 sous-capacités contient des états tels que `INTEGRE_ET_CONNECTE` ou `CONSTRUIT_ET_TESTE`. Ces états historiques ne remplacent pas la preuve exigée pour chaque capacité dans le parcours CORE complet. Les statuts doivent afficher la portée exacte : code présent, test unitaire, intégration, test E2E, validation physique.

## 4. Orchestration et ressources

### 4.1 DAG séquentiel

`OrionMasterAgent` sait exécuter des tâches avec dépendances et détecter les cycles. Le plan déterministe actuel identifie certaines tâches mémoire, recherche et calcul, puis crée une tâche de synthèse dépendante.

### 4.2 Limite d'admission 1 + 1

`OrionResourceGuard` définit une tâche lourde active au maximum et une tâche en attente au maximum. Il refuse l'admission d'une nouvelle tâche lourde lorsque les deux places sont occupées et préserve les groupes transversaux A (1 à 4).

### 4.3 Adaptation des ressources

Le garde-fou propose des modes NORMAL, ECO_LOCAL et DEGRADED_SAFE, recommande une variante Qwen plus légère ou aucun LLM, et suspend certains groupes non vitaux. Il précise que les valeurs de `buildBrowserEstimatedSnapshot()` sont des estimations, non des mesures physiques Android/Termux. L'application de ces politiques à tous les runtimes et la validation thermique/batterie réelles restent à établir.

## 5. Contrats d'acceptation E2E obligatoires

1. Demande simple → qualification → réponse courte, sans recherche ni mémoire inutile.
2. Demande multi-tour avec référence explicite → récupération du bon élément précédent.
3. Changement de sujet → absence de contamination par l'ancien sujet.
4. Conversation longue → bornage stable et conservation des éléments pertinents.
5. Mémoire personnelle désactivée → aucun accès personnel, même via un adaptateur de repli.
6. Mémoire opérationnelle → isolation entre deux missions.
7. Coffre verrouillé → refus de lecture et d'injection ; déverrouillage explicite → accès contrôlé ; reverrouillage → refus immédiat.
8. Recherche Web → aucun résultat privé transmis au fournisseur externe.
9. Migration partielle → lecture personnelle bloquée ou limitée à la portion prouvée sûre.
10. Moteur linguistique indisponible → CORE autonome répond honnêtement sans simuler une analyse.
11. Agent spécialisé → contexte transmis uniquement par contrat explicite ; pas de confusion avec le pipeline principal.
12. Deux tâches lourdes simultanées → une active, une en attente ; troisième refusée/différée.
13. Erreur d'un sous-agent → dépendances bloquées, CORE reste disponible, résultat non validé.
14. Toute sortie → provenance, incertitude, statut et validation CORE cohérents.

## 6. Critères de fermeture

M01 et M02 disposent de correctifs de code dans la branche de remédiation, mais restent en attente d'exécution des tests et d'une preuve E2E. M03 et M04 restent bloquants : aucun accès personnel sans vérificateur réel, aucun export/restauration du coffre avant chiffrement authentifié. M05 reste bloquant pour la cohérence du contexte des agents. M06 doit être couvert par des tests linguistiques avant toute revendication de compréhension générale ; M07 doit rester fondé sur des preuves et des statuts de connexion dégradés tant que les garanties manquent.

Aucune migration de données, modification de Termux, compilation APK ou activation de service n'est autorisée par ce document. Les modifications futures doivent être préparées dans le dépôt, testées localement et synchronisées selon le flux ORION défini.

## 7. Conclusion

ORION dispose d'une base réelle pour le contexte conversationnel, les six espaces mémoire, l'orchestration séquentielle et la sélection de ressources. Le pipeline conversationnel principal est plus avancé que ne le laissait entendre un audit limité aux handlers isolés.

Les correctifs réduisent les contournements mémoire, mais ne prouvent ni la migration V3, ni le chiffrement du coffre, ni la propagation complète du contexte. Le statut reste **PARTIEL — NON CERTIFIÉ** ; les tests ajoutés n'ont pas été exécutés dans cet environnement.

## 8. Remédiations techniques post-audit

Branche : `repair/orion-v10-memory-consent-hardening-20261226`.

- `705c4ca` — consentement personnel fail-closed, façade CORE en lecture seule et contrôles d'accès ;
- `674b1b1` — snapshots détachés pour éviter la mutation indirecte des enregistrements ;
- `9182451` et `e8fdf22` — spécialiste mémoire raccordé au fournisseur CORE et refus des tâches mémoire sans fournisseur gouverné ;
- `5ac4eaf` — coffre déclaré volatil, export/restauration désactivés sans chiffrement authentifié ;
- `8af6414` — vérificateur d'intégrité de migration obligatoire pour tout accès personnel, absent par défaut ;
- `5a5140f` — statut de connexion mémoire conditionné aux preuves de chiffrement, migration et récupération.

Des tests unitaires ciblent les refus sans consentement, les adaptateurs non gouvernés, les tâches mémoire spécialisées, l'isolation du coffre et les statuts dégradés. **Ils n'ont pas encore été exécutés.** Aucun workflow GitHub Actions n'a été lancé ; aucun merge, build APK ou changement Termux n'a été effectué.
