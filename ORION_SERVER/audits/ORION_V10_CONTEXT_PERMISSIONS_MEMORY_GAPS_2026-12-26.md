# ORION V10 — Audit ciblé des raccordements de contexte, permissions et mémoire
Date : 2026-12-26
Branche inspectée : `repair/orion-v10-memory-consent-hardening-20261226`
Dernier commit de code examiné : `388fb8bddbcb7320fa4280465a65c5a550ab4ffc`

## Portée
Inspection ciblée des contrats de contexte des spécialistes, du contrôle d'accès aux 32 domaines, de la façade mémoire CORE et des opérations de sauvegarde/restauration. Ce document distingue les constats de code des validations d'exécution. Aucun test local n'a été exécuté dans cet environnement.

## Constats confirmés

### C01 — Le spécialiste conversationnel perd le contexte commun
Fichier : `src/core/OrionMasterAgent.ts`
Dans `createBuiltInSpecialists()`, l'appel à `modelGateway.generate()` construisait des tableaux vides. Le raccordement est maintenant partiellement corrigé : `OrionAgentSharedContext` est un contrat en lecture seule ; CORE assemble les mémoires personnelles uniquement si son contrôle de consentement/intégrité l'autorise, les mémoires opérationnelles et les connaissances locales sourcées dans des champs distincts ; les entrées documentaires sans source sont exclues. Seul le spécialiste conversationnel reçoit ce contexte ; les autres spécialistes ne reçoivent pas ces données. Les mémoires sont étiquetées par catégorie à la frontière du modèle et conservent leur source.
Limite connue : `orchestrateRequest()` ne reçoit pas d'historique de conversation ; le champ conversation reste donc vide sur ce parcours, sans fabrication de contexte. Le pipeline `respond()` continue d'utiliser son historique borné propre. Le contexte mission est porté par la demande et la tâche. Tests de non-régression ajoutés, mais non exécutés dans cet environnement.

### C02 — Les opérations de snapshot/restauration expérientielle n'ont pas toutes une autorisation explicite
Fichiers : `src/core/OrionMemorySpaces.ts`, `src/core/OrionCore.ts`
- L'export et la restauration exigent désormais `explicitUserApproval=true` et un contrôle d'accès ; CORE journalise les opérations.
- La restauration vérifie l'ensemble du lot avant mutation, exige une source non vide et refuse un lot mal formé sans toucher aux enregistrements existants.
- Les affirmations importées `userApproved` / `verified_fact` ne sont pas considérées comme preuves : les éléments restaurés sont ramenés à `hypothesis` (ou `uncertain`) et `userApproved=false`.
- Un export autorisé d'un espace vide est journalisé comme succès, et non comme refus.

### C03 — L'exécuteur de domaine refuse correctement sans autorisateur, mais le branchement doit être prouvé
Fichier : `src/core/OrionMainDomainExecutors.ts`
CORE fournit effectivement un autorisateur par défaut dans son constructeur : il vérifie l'identité d'appel CORE, l'appartenance de la capacité au domaine et des préconditions propres à plusieurs domaines (consentement micro/caméra, état du groupe de perception, consentement mobilité, disponibilité recherche externe, etc.). `executeMainDomainCapability()` transmet cet autorisateur à l'exécuteur.
Un risque supplémentaire a été corrigé : auparavant, `params.mainDomainAuthorizer` remplaçait entièrement la politique CORE. Désormais, la politique CORE doit autoriser d'abord ; un autorisateur hôte facultatif ne peut qu'ajouter un refus, jamais élargir les permissions. Un test vérifie le refus d'une entrée invalide malgré un override permissif et le refus d'une entrée valide par un override restrictif.
Limite restante : la politique par défaut est surtout fondée sur le domaine, la capacité et les préconditions d'entrée. Le raccordement systématique de `evaluateOrionDataAccess()` à une classification `entityId`/sensibilité pour les données réelles n'est pas encore démontré. Les états de cycle de vie et la disponibilité des adaptateurs doivent aussi être audités au niveau de chaque domaine ; les métriques de couverture ne prouvent pas l'exécution E2E.

### C04 — La couverture d'exécution ne doit pas être confondue avec la couverture de contrat
Fichier : `src/core/OrionMainDomainExecutors.ts`
Les 32 emplacements d'exécuteur sont créés, mais la fonction locale `getOrionMainDomainExecutorCoverage()` rapporte zéro gestionnaire connecté car elle ne reçoit pas la table de gestionnaires de CORE. Ce zéro est une mesure locale du module, pas une preuve que CORE n'assemble aucun gestionnaire. Le tableau de bord doit exposer séparément emplacements, gestionnaires réellement assemblés par CORE, adaptateurs hôtes disponibles et validations E2E.

### C05 — L'accès mémoire expérientiel doit rester distinct de la mémoire personnelle
Fichier : `src/core/OrionMemorySpaces.ts`
Les six espaces sont distingués, mais l'espace expérientiel est conservé en mémoire du processus dans ce gestionnaire et n'a pas de preuve de persistance chiffrée durable. Ne pas le présenter comme un stockage durable, ni l'inclure dans une sauvegarde sans approbation et contrat de chiffrement.

## Contrats positifs confirmés
- `evaluateOrionDataAccess()` refuse les entités inconnues, les sensibilités non autorisées, la mémoire personnelle si `personalMemoryEnabled !== true`, le coffre verrouillé et les transferts LLM/recherche externe interdits.
- `OrionMainDomainExecutors` refuse l'exécution si le gestionnaire de capacité ou l'autorisateur CORE manque.
- Le gestionnaire de clés Android garde la révocation désactivée tant qu'un inventaire fiable des dépendances de données n'est pas disponible.
- `data_layout.py` exige une approbation explicite pour la migration additive v1→v2 et ne déplace ni ne supprime les fichiers utilisateur.

## Ordre de correction
1. C01 : compléter le parcours de contexte des missions si l'interface doit transporter un historique explicite, puis exécuter les tests ajoutés.
2. C02 : exécuter les tests d'autorisation, d'import atomique et de non-élévation des niveaux épistémiques.
3. C03 : relier les entrées réelles des domaines à `evaluateOrionDataAccess()` avec leur entité et leur sensibilité, puis vérifier cycle de vie/adaptateurs par domaine.
4. C04 : distinguer contrats, slots, handlers, adaptateurs et E2E dans la télémétrie.
5. C05 : conserver la portée volatile/non durable de l'espace expérientiel et ne pas le présenter comme une mémoire persistante.
6. Ne certifier aucune capacité sans validation d'exécution et E2E.

## Statut
Audit statique ciblé : complété pour les raccordements consultés.
- C01 : contrat partagé en lecture seule ajouté dans `src/core/types.ts`, préparé par CORE dans `orchestrateRequest()`, transmis uniquement au spécialiste conversationnel ; mémoires personnelles/opérationnelles et connaissances locales séparées. Historique de mission indisponible sur cette API et laissé vide.
- C02 : export/restauration soumis à approbation explicite ; restauration atomique et provenance obligatoire ; les déclarations d'approbation importées ne sont pas fiables ; niveau épistémique restauré au maximum comme hypothèse.
- C03 : politique CORE par défaut confirmée et composition durcie : un autorisateur hôte ne peut plus contourner les règles CORE ; le raccordement des sensibilités de données reste à faire.
- Tests ajoutés : `src/test/OrionMasterAgent.test.ts` et `src/test/OrionMemorySpaces.test.ts`.
- Tests, lint TypeScript et build : non exécutés. Les modifications ne sont donc pas déclarées validées.
- Publication, fusion, APK, modification Termux et lancement manuel de GitHub Actions : non effectués.
