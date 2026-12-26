# ORION V10 — Audit ciblé des raccordements de contexte, permissions et mémoire
Date : 2026-12-26
Branche inspectée : `repair/orion-v10-memory-consent-hardening-20261226`
Commit inspecté : `f1ca2a3f8569783751bcda96ab4745df33cd3f91`

## Portée
Inspection ciblée des contrats de contexte des spécialistes, du contrôle d'accès aux 32 domaines, de la façade mémoire CORE et des opérations de sauvegarde/restauration. Ce document distingue les constats de code des validations d'exécution. Aucun test local n'a été exécuté dans cet environnement.

## Constats confirmés

### C01 — Le spécialiste conversationnel perd le contexte commun
Fichier : `src/core/OrionMasterAgent.ts`
Dans `createBuiltInSpecialists()`, l'appel à `modelGateway.generate()` construit `conversation: []` et `memories: []`. Seuls les artefacts des tâches dépendantes sont transmis comme `knowledge`.
Conséquences :
- l'historique conversationnel n'est pas transmis au spécialiste ;
- les souvenirs autorisés perdent leur provenance et leur catégorie ;
- le modèle ne peut pas distinguer conversation, mémoire personnelle, contexte opérationnel et connaissance documentaire.
Correction requise : un contrat immuable `OrionAgentSharedContext` préparé exclusivement par CORE, borné et filtré par consentement, propagé dans `OrionAgentTaskContext` à chaque spécialiste. Les champs doivent séparer conversation, mémoire autorisée, contexte de mission et connaissances sourcées. Le spécialiste ne reçoit aucun accès aux dépôts.

### C02 — Les opérations de snapshot/restauration expérientielle n'ont pas toutes une autorisation explicite
Fichiers : `src/core/OrionMemorySpaces.ts`, `src/core/OrionCore.ts`
- `snapshotExperiential()` copie directement les enregistrements sans contrôle d'accès.
- `restoreExperiential(items)` remplace le contenu de l'espace sans demander une approbation explicite.
- Les méthodes CORE `snapshotExperientialMemory()` et `restoreExperientialMemory(items)` exposent ces opérations sans paramètre de confirmation.
Correction requise : faire passer export et restauration par une autorisation CORE explicite, vérifier la provenance et la validité des enregistrements, auditer l'opération, et préserver les données existantes en cas d'échec. Ne pas assimiler une restauration à une simple écriture interne.

### C03 — L'exécuteur de domaine refuse correctement sans autorisateur, mais le branchement doit être prouvé
Fichier : `src/core/OrionMainDomainExecutors.ts`
Le moteur refuse l'exécution si aucun `authorize` n'est fourni, puis appelle cet autorisateur avant le gestionnaire. C'est une bonne propriété fail-closed.
En revanche, le registre déclare les domaines non validés et le catalogue d'exécution ne prouve pas, à lui seul, que CORE fournit systématiquement un autorisateur dérivé des contrats de données et des permissions de chaque domaine.
Correction requise : un unique point d'entrée CORE qui résout le contrat de domaine, contrôle rôle, permissions, sensibilité des données, consentement, état du cycle de vie et adaptateur hôte avant chaque appel. Ajouter des tests d'intégration par classe de risque, y compris refus par défaut.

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
1. Fermer C02 (export/restauration expérientielle) avec consentement explicite et tests.
2. Définir et propager le contexte commun CORE (C01), en conservant la séparation des provenances.
3. Prouver le branchement de l'autorisateur unique CORE (C03) pour les 32 domaines et les adaptateurs hôtes.
4. Corriger la télémétrie de couverture pour distinguer contrats, slots, handlers, adaptateurs et E2E (C04).
5. Clarifier la portée volatile/non durable de l'espace expérientiel (C05).
6. Ajouter tests d'intégration et de non-régression ; ne pas certifier une capacité sans E2E.

## Statut
Audit statique ciblé : terminé pour les extraits consultés.
Correction C02 appliquée dans les commits suivants :
- `f9300af3e57108efa1c8a6de3efad0a6e4d9b5c1` : l'export expérientiel exige désormais `explicitUserApproval=true` et un contrôle d'accès ; sans approbation, il renvoie une collection vide.
- `5df2913255e78b6b9de070cf86b7ac425fc07564` : la restauration expérientielle exige la même approbation, retourne un booléen et journalise succès/refus côté CORE.
Tests : non exécutés ; validation de compilation TypeScript encore requise.
Publication, fusion, compilation APK, modification Termux et lancement manuel de GitHub Actions : non effectués.
