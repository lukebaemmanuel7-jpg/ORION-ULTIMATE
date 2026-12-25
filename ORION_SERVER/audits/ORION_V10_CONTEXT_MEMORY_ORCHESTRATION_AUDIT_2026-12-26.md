# ORION V10 — audit du contexte, de la mémoire et de l'orchestration

**Date :** 26 décembre 2026  
**Branche :** `audit/orion-v10-paper-readiness-20261225`  
**Révision source principale :** `feat/orion-architecture-contracts-20261222`  
**Statut :** audit documentaire, aucune activation opérationnelle

## 1. Résumé

Le code examiné démontre un pipeline conversationnel CORE réel : récupération du contexte, bornage des tours, recherche mémoire, recherche de connaissances locales, recherche Web conditionnelle, génération par passerelle de modèle et repli si le modèle est indisponible.

Il démontre également des politiques de six espaces mémoire, des contrôles d'accès, un coffre privé verrouillé par défaut et une orchestration séquentielle de tâches dépendantes.

Cela ne suffit pas à déclarer la mémoire et le contexte entièrement sûrs ou complets :
- CORE expose explicitement `memoryAccessRoutedByCore: false` dans son instantané d'architecture.
- Les backends personnel/opérationnel ne sont liés à la façade que si `intelligentMemory` est fourni.
- Lorsque ce service n'est pas fourni, le chemin de recherche mémoire retombe sur `params.searchMemory`, dont le respect des politiques doit être garanti par l'adaptateur appelant.
- Le constat de migration mémoire V3 reste bloquant : la compatibilité avec les anciens enregistrements en clair ne doit pas être confondue avec un état intégralement chiffré.
- Le registre de connexion classe la mémoire en dégradé si la façade unifiée ou le routage de tous les accès n'est pas confirmé.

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

### M01 — Routage mémoire global non certifié (bloquant)

L'instantané d'architecture de CORE indique explicitement `memoryAccessRoutedByCore: false`. Le registre de connexion dit que les politiques mémoire sont présentes, mais que tous les chemins d'accès ne les utilisent pas nécessairement.

**Décision technique recommandée :** aucun point d'entrée mémoire ne doit appeler directement un backend sans passer par une façade CORE unique. Le statut de disponibilité doit être calculé à partir du routage réel, pas d'une simple présence de gestionnaire.

### M02 — Repli vers un backend mémoire externe à la façade (bloquant)

Lorsque `intelligentMemory` n'est pas fourni, le chemin `searchMemory` délègue à `params.searchMemory`. Cet adaptateur peut être correct, mais le CORE ne peut pas inférer qu'il applique les mêmes règles de consentement, de cloisonnement et de provenance.

**Décision :** exiger un adaptateur explicitement typé et testé avec les mêmes contrôles, ou désactiver la mémoire personnelle en mode fail-closed si la façade ne peut pas vérifier la politique. Le mode sans mémoire doit rester fonctionnel.

### M03 — Migration et chiffrement mémoire V3 (bloquant)

L'audit de la branche `fix/v3-memory-contract-20261225` a relevé que le déchiffreur legacy peut restituer les anciens enregistrements en clair pendant la migration. La présence d'un adaptateur de chiffrement n'établit donc pas à elle seule que toute la mémoire est chiffrée.

**Décision :** avant d'autoriser la lecture personnelle/conversationnelle, exiger une preuve d'intégrité et de migration complète, ou une garantie équivalente limitée aux espaces concernés. Ajouter des tests mélangeant entrées legacy en clair et entrées chiffrées, migration interrompue, reprise, clé absente et corruption. Ne pas activer la mémoire serveur personnelle avant cette fermeture.

### M04 — Cloisonnement du coffre privé à démontrer de bout en bout

La politique du coffre est correcte au niveau du gestionnaire : verrouillage initial, déverrouillage explicite, refus des appels LLM/recherche externe. Il faut cependant tester tous les chemins d'import, d'export, de sauvegarde, de restauration, de recherche et d'interface pour prouver qu'aucun chemin secondaire ne contourne le contrôle.

### M05 — Contexte et mémoire dans les agents spécialisés

Le pipeline principal de conversation transmet contexte et mémoire au modèle. En revanche, `createBuiltInSpecialists()` dans `OrionMasterAgent.ts` appelle le moteur de conversation avec `conversation: []` et `memories: []`, en ne transmettant que les artefacts des tâches dépendantes comme connaissances.

**Décision :** définir un contrat de contexte commun. Tout chemin qui ne dispose pas de contexte doit l'indiquer explicitement et ne pas être considéré comme équivalent au pipeline conversationnel principal.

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

Les blocages M01 à M05 doivent être clos avant l'activation de la mémoire personnelle/conversationnelle dans les parcours Android/serveur. M06 doit être couvert par des tests linguistiques avant de revendiquer une compréhension générale des intentions. M07 doit être traité dans le tableau de bord et les rapports d'état.

Aucune migration de données, modification de Termux, compilation APK ou activation de service n'est autorisée par ce document. Les modifications futures doivent être préparées dans le dépôt, testées localement et synchronisées selon le flux ORION défini.

## 7. Conclusion

ORION dispose d'une base réelle pour le contexte conversationnel, les six espaces mémoire, l'orchestration séquentielle et la sélection de ressources. Le pipeline conversationnel principal est plus avancé que ne le laissait entendre un audit limité aux handlers isolés.

Le point faible n'est pas l'absence totale de conception : c'est l'uniformité des contrôles, la preuve de migration/chiffrement, la propagation cohérente du contexte à tous les chemins, et les tests end-to-end. Le statut reste **PARTIEL — NON CERTIFIÉ** tant que ces critères ne sont pas satisfaits.
