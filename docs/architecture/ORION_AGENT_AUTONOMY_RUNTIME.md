# ORION — autonomie d'exécution des agents

## But et périmètre

Ce document décrit le cycle réellement pris en charge par le runtime Android. Une déclaration dans l'organigramme ne constitue pas une activation : un rôle n'est exécutable que si son provider est explicitement enregistré et si la politique d'autorisation accepte la tâche.

## Cycle d'une mission

1. Une mission est créée dans le CORE avec un identifiant stable, une équipe, un agent déclaré et un prompt borné.
2. Le CORE vérifie la déclaration du rôle, le périmètre hiérarchique et les règles de délégation avant d'insérer la tâche dans le journal chiffré.
3. Le scheduler WorkManager ajoute un travail unique à la file durable. Il ne crée pas de processus ou de modèle par agent.
4. Le Worker demande au CORE d'exécuter une seule tâche. Le routeur de modèles partagé choisit le moteur configuré (local en priorité).
5. Le CORE vérifie l'autorisation et le binding du provider avant l'appel au modèle.
6. Le résultat est persisté dans le journal chiffré. Les spécialistes non-QA déclenchent une revue QA indépendante.
7. S'il reste des tâches en attente, un nouveau réveil WorkManager est ajouté. Les statuts du journal, et non le statut WorkManager seul, font foi.
8. Les erreurs transitoires du Worker bénéficient d'un nombre de tentatives borné. L'épuisement des tentatives produit un résultat d'échec observable au lieu d'une boucle de retry infinie.

## Politique d'autonomie

- Les agents peuvent analyser, rédiger, proposer des plans et déléguer dans leur chaîne hiérarchique autorisée.
- Les agents ne reçoivent pas implicitement les permissions Android, GitHub, réseau, shell ou déploiement.
- Les écritures externes restent derrière le gateway contrôlé et une approbation humaine vérifiable.
- QA-01 reste indépendant des équipes de réalisation et ne peut pas approuver ses propres changements de périmètre.
- Les tâches, prompts et sorties restent bornés; les secrets et jetons ne sont jamais placés dans les prompts.
- Une panne ou une indisponibilité du modèle ne doit jamais être présentée comme un travail terminé.
- Aucun rôle n'est déclaré « actif » sans binding de provider et trace persistée d'exécution.

## États et preuves attendues

| Niveau | Preuve |
|---|---|
| Déclaré | Rôle présent dans l'organigramme |
| Activé | Provider enregistré pour cet agent |
| Autorisé | Politique d'autorisation validée pour cette tâche |
| En file | Tâche persistée avec statut QUEUED |
| En exécution | Tâche persistée avec statut RUNNING |
| Terminé | Sortie persistée et statut COMPLETED |
| Contrôlé | Tâche QA indépendante terminée avec verdict explicite |
| Opération externe | Journal d'audit + preuve d'approbation + résultat du système externe |

## Limites connues

- Le runtime décrit ici est Android/WorkManager; ce n'est pas un service cloud permanent. Android peut différer l'exécution selon les contraintes batterie, stockage et gestion du système.
- Le Worker traite la file séquentiellement; il n'y a pas de parallélisme multi-agents sur le téléphone.
- Un routeur partagé signifie qu'il n'y a pas 60 modèles indépendants. Les rôles sont des configurations de mission.
- L'autonomie de modification du dépôt, d'exécution de tests et de commit n'est pas activée pour les agents. La passerelle GitHub reste séparée.
- Aucun build, test instrumenté ou essai physique n'est revendiqué par ce document.

## Conditions avant activation générale

1. Exécuter les tests CORE et Android sur un runner disponible.
2. Valider sur appareil la reprise après fermeture forcée, redémarrage et indisponibilité du modèle.
3. Mesurer la consommation mémoire, batterie et stockage sur le téléphone cible.
4. Ajouter une vue de supervision des files, tâches bloquées, tentatives et verdicts QA.
5. Activer les rôles par lots, après validation de leurs autorisations, plutôt que d'activer automatiquement les 60 rôles.


## Architecture extension — direct facet conversations and sequential coordination

### One ORION identity, multiple governed conversation endpoints

The user may converse either with the general ORION butler or directly with a declared facet (Athena, Seshat, Harmonia, Thoth, and future approved facets). A direct facet conversation is a distinct interaction mode, not a separate autonomous identity or independent assistant.

Each facet conversation must have:
- a stable conversation/session identifier and an isolated conversation history;
- its declared role, communication style, domain boundaries and capability bindings;
- access only to the shared memory and knowledge scopes authorized for that session;
- explicit provenance for context transferred from another session;
- the ability to resume its own available history without merging unrelated conversations.

The CORE remains the owner of session creation, routing, context projection, permissions, persistence and lifecycle. A facet must not silently read another facet's private session history. Cross-session context is transferred only when relevant and permitted.

### Knowledge sharing and durable learning

A user may explain an idea, provide a document or share a discovery directly with any facet. The receiving facet may discuss, question, analyze and organize the material within its scope. Conversation content is not automatically promoted to durable shared knowledge.

When retention is requested or otherwise authorized by policy, the CORE routes the material through the governed knowledge/memory services. The system distinguishes:
- transient conversation context;
- user-approved or policy-authorized durable knowledge, with source and provenance;
- personal or confidential memory, protected by narrower access controls.

The shared knowledge library is accessible to eligible facets through CORE-mediated retrieval. Shared availability does not imply unrestricted access to personal memory.

### Sequential, staged execution is the default

Reliability and resource stability take precedence over minimum latency. The default coordination policy is one active model-intensive step at a time, with explicit handoffs between stages and facets:

1. CORE classifies the request, checks permissions and creates a bounded execution plan.
2. CORE selects only the first required specialist or deterministic service.
3. That component receives the minimum relevant context and performs its bounded task.
4. Its result, provenance, status and any uncertainty are returned to CORE.
5. CORE validates the handoff and selects the next stage only if needed.
6. The next specialist/service receives only the required prior result and context.
7. CORE assembles and validates the final response before ORION sends it.

No multi-agent brainstorming, duplicate model calls, or parallel heavy inference is the default. Deterministic lightweight checks may be performed without starting another model inference. Any future parallel execution must be an explicit, measured exception approved by resource policy, not an implicit behavior.

The CORE should remain a lightweight coordinator: it routes, bounds, authorizes, records and validates; it does not repeat the specialist's work or inject the entire conversation/library into every stage. Context is summarized or projected to the smallest sufficient form, while preserving source references and facts needed for verification.

### Domain boundaries and handoff behavior

A facet answers within its declared competence. For an out-of-domain request it must identify the boundary and recommend or request a handoff to the appropriate facet. For mixed-domain requests, CORE may construct a sequential chain of specialists. A handoff must carry a bounded task brief, relevant evidence and explicit user/session context; it must not copy unrelated private history.

A user may accept or decline a suggested handoff. Directly addressing a facet does not bypass CORE governance, service permissions, resource limits or final response controls.

### Final response authority

The CORE owns final response assembly and release. It checks, as applicable:
- whether the requested stages completed and whether any stage failed or was skipped;
- evidence, source provenance, calculation outputs and internal consistency;
- uncertainty, unsupported claims and conflicting results;
- domain and permission boundaries, privacy and safety;
- whether the answer accurately represents what was and was not verified.

The existing independent QA-01 mission review remains a separate quality-control mechanism for agent deliverables. It does not replace or supersede the CORE's final authority over user-facing responses. No facet or model may self-authorize release of a final response.

### Resource and reliability invariants

- One model-intensive task at a time by default, across direct conversations and delegated work, subject to a central scheduler/resource gate.
- Bounded prompts, context, output sizes, retries, review cycles and delegation depth.
- No automatic retry loops or repeated specialist consultations without a defined limit and reason.
- Preserve intermediate results and status so interrupted work can resume without silently repeating completed stages.
- Report unavailable providers, incomplete stages and failed validation honestly.
- Optimize for correctness, reproducibility, low memory pressure and predictable recovery before optimizing latency.

### Implementation status

This section is the target architecture and does not assert that direct facet chat sessions, cross-session knowledge transfer, a global model-intensive scheduler, or all described handoff policies are already implemented. Each capability must be traced to its Android and Termux adapters, connected CORE path, persistence/permission contract and tests before being marked implemented or verified.
