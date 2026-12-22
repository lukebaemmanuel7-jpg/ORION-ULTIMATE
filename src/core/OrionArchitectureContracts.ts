import {
  DATA_SENSITIVITY_RULES,
  OFFICIAL_FUNCTIONAL_FAMILIES,
  OFFICIAL_INTERNAL_ROLES,
  type OrionActionRiskLevel,
  type OrionDataSensitivity,
} from './OrionArchitectureRegistry';
import { ORION_MAIN_DOMAIN_DEFINITIONS } from './OrionMainDomainCatalog';

/**
 * Architecture-wide contracts reconstructed from the ORION master blueprint.
 * This module formalizes required metadata and access boundaries. It does not
 * claim that every referenced service or operation already has an executor.
 */

export type OrionInternalRoleId =
  | 'core'
  | 'family_lead'
  | 'domain_owner'
  | 'transversal_group'
  | 'specialist_agent'
  | 'engine'
  | 'tool'
  | 'adapter'
  | 'manager'
  | 'ui'
  | 'supervisor';

export interface OrionRoleContract {
  readonly id: OrionInternalRoleId;
  readonly label: string;
  readonly authority: string;
  readonly scope: string;
  readonly responsibilities: readonly string[];
  readonly permissions: readonly string[];
  readonly forbiddenActions: readonly string[];
  readonly readableData: readonly string[];
  readonly writableData: readonly string[];
  readonly mayDelegate: boolean;
  readonly delegationBoundary: string;
  readonly auditEvents: readonly string[];
}

export const ORION_ROLE_CONTRACTS: readonly OrionRoleContract[] = [
  {
    id: 'core', label: 'CORE',
    authority: 'Autorité centrale unique, identité ORION, arbitrage et validation finale.',
    scope: 'Système ORION entier.',
    responsibilities: ['Maintenir l’identité et la cohérence', 'Orchestrer les tâches et missions', 'Arbitrer les conflits', 'Vérifier permissions et consentements', 'Valider les résultats', 'Coordonner mémoire, ressources et continuité', 'Superviser et tracer les opérations'],
    permissions: ['CORE_INTERNAL', 'POLICY_DECISION', 'TASK_ORCHESTRATION', 'FINAL_VALIDATION', 'SYSTEM_STATE_WRITE'],
    forbiddenActions: ['Céder son autorité à un agent ou moteur', 'Contourner le consentement utilisateur', 'Présenter une connexion préparée comme opérationnelle'],
    readableData: ['architecture', 'task', 'mission', 'process', 'event', 'permission', 'consent', 'resource', 'dependency', 'connection', 'memory_metadata', 'knowledge_metadata', 'result', 'error', 'diagnostic', 'backup_metadata', 'configuration'],
    writableData: ['task', 'mission', 'process', 'event', 'permission_state', 'consent_state', 'resource_state', 'connection_state', 'system_memory', 'result', 'error', 'diagnostic', 'configuration'],
    mayDelegate: true,
    delegationBoundary: 'Délégation d’exécution uniquement ; aucune délégation d’autorité, de permission utilisateur ou de validation finale.',
    auditEvents: ['task_routed', 'permission_checked', 'component_activated', 'result_validated', 'fallback_used', 'recovery_started'],
  },
  {
    id: 'family_lead', label: 'Responsable de famille',
    authority: 'Coordination fonctionnelle de sa famille, sous arbitrage CORE.',
    scope: 'Une famille fonctionnelle et ses domaines rattachés.',
    responsibilities: ['Coordonner les domaines de la famille', 'Répartir les demandes entre domaines', 'Détecter les chevauchements', 'Remonter dépendances et indisponibilités'],
    permissions: ['READ_FAMILY_SCOPE', 'ROUTE_WITHIN_FAMILY', 'REPORT_STATUS'],
    forbiddenActions: ['Modifier les politiques globales', 'Autoriser une opération protégée', 'Remplacer le propriétaire d’un domaine'],
    readableData: ['family', 'domain_metadata', 'capability_metadata', 'task_metadata', 'dependency', 'connection_state', 'result_metadata'],
    writableData: ['routing_proposal', 'family_status', 'coordination_event'],
    mayDelegate: true,
    delegationBoundary: 'Peut proposer une délégation dans sa famille ; CORE valide l’admission et les permissions.',
    auditEvents: ['family_route_proposed', 'domain_conflict_reported', 'family_status_changed'],
  },
  {
    id: 'domain_owner', label: 'Responsable de domaine',
    authority: 'Propriété fonctionnelle d’un domaine et de ses contrats.',
    scope: 'Domaine attribué et capacités explicitement rattachées.',
    responsibilities: ['Maintenir mission et limites du domaine', 'Déclarer entrées, sorties et dépendances', 'Définir les besoins outils/moteurs', 'Signaler erreurs et critères de validation'],
    permissions: ['READ_OWN_DOMAIN', 'EXECUTE_OWN_DOMAIN', 'REPORT_DOMAIN_STATUS'],
    forbiddenActions: ['Accéder aux domaines non autorisés', 'Élargir ses permissions', 'Valider seul une mission inter-domaines'],
    readableData: ['domain', 'capability', 'function', 'action_input', 'authorized_knowledge', 'dependency', 'resource_snapshot', 'task_context'],
    writableData: ['domain_result', 'domain_error', 'domain_diagnostic', 'execution_trace'],
    mayDelegate: true,
    delegationBoundary: 'Délègue uniquement une sous-tâche bornée à un agent spécialisé ; CORE conserve l’autorisation et la validation.',
    auditEvents: ['domain_invoked', 'domain_completed', 'domain_failed', 'dependency_unavailable'],
  },
  {
    id: 'transversal_group', label: 'Groupe transversal',
    authority: 'Fournisseur de services partagés, sans propriété de la mission.',
    scope: 'Services communs du groupe et classification A/B/C.',
    responsibilities: ['Fournir des services communs', 'Appliquer les règles de disponibilité', 'Signaler les conflits de ressources', 'Respecter les règles de capteurs et consentement'],
    permissions: ['READ_GROUP_SCOPE', 'PROVIDE_SHARED_SERVICE', 'REPORT_GROUP_STATUS'],
    forbiddenActions: ['S’approprier une mission de domaine', 'Suspendre les groupes A', 'Activer un capteur sans consentement'],
    readableData: ['group', 'service_request', 'resource_snapshot', 'authorized_shared_context'],
    writableData: ['service_result', 'group_state', 'group_diagnostic'],
    mayDelegate: false,
    delegationBoundary: 'Aucune délégation autonome ; toute exécution reste commandée par CORE.',
    auditEvents: ['group_activated', 'group_suspended', 'shared_service_invoked', 'sensor_consent_checked'],
  },
  {
    id: 'specialist_agent', label: 'Agent spécialisé',
    authority: 'Exécutant borné d’une tâche déléguée.',
    scope: 'Une tâche et ses entrées explicitement autorisées.',
    responsibilities: ['Exécuter le mandat reçu', 'Respecter le périmètre et le budget', 'Retourner un résultat structuré', 'Signaler toute impossibilité'],
    permissions: ['READ_ASSIGNED_INPUT', 'EXECUTE_ASSIGNED_STEP', 'RETURN_RESULT'],
    forbiddenActions: ['Créer une mission autonome', 'Accéder à la mémoire privée', 'Modifier les permissions', 'Communiquer à l’extérieur sans autorisation'],
    readableData: ['assigned_task', 'assigned_inputs', 'declared_dependencies', 'authorized_context'],
    writableData: ['step_result', 'step_error', 'execution_metrics'],
    mayDelegate: false,
    delegationBoundary: 'Aucune sous-délégation ; l’agent retourne au propriétaire de tâche.',
    auditEvents: ['agent_task_started', 'agent_task_completed', 'agent_task_failed'],
  },
  {
    id: 'engine', label: 'Moteur',
    authority: 'Calcul ou génération selon le contrat du moteur ; aucune autorité de décision.',
    scope: 'Entrées explicitement transmises et sortie attendue.',
    responsibilities: ['Effectuer le calcul ou traitement demandé', 'Respecter le schéma d’entrée/sortie', 'Déclarer indisponibilité et incertitude'],
    permissions: ['READ_ENGINE_INPUT', 'COMPUTE', 'RETURN_ENGINE_OUTPUT'],
    forbiddenActions: ['Accéder directement au coffre privé', 'Écrire dans la mémoire durable', 'Router une mission', 'Accorder une permission'],
    readableData: ['engine_input', 'approved_context_excerpt', 'runtime_constraints'],
    writableData: ['engine_output', 'engine_metrics', 'engine_error'],
    mayDelegate: false,
    delegationBoundary: 'Aucune délégation ; Qwen reste un moteur linguistique et Thoth un moteur de calcul déterministe.',
    auditEvents: ['engine_called', 'engine_result_returned', 'engine_unavailable', 'engine_fallback_used'],
  },
  {
    id: 'tool', label: 'Outil',
    authority: 'Opération technique précise, sans décision autonome.',
    scope: 'Fonction et ressources explicitement autorisées.',
    responsibilities: ['Exécuter une opération déterminée', 'Valider paramètres et chemins', 'Retourner un statut vérifiable'],
    permissions: ['EXECUTE_DECLARED_OPERATION', 'READ_DECLARED_RESOURCE'],
    forbiddenActions: ['Étendre le périmètre', 'Masquer un échec', 'Effectuer une action externe non autorisée'],
    readableData: ['tool_parameters', 'declared_resource_metadata'],
    writableData: ['tool_output', 'tool_status', 'tool_error'],
    mayDelegate: false,
    delegationBoundary: 'Aucune délégation ; l’outil ne choisit pas la tâche suivante.',
    auditEvents: ['tool_invoked', 'tool_succeeded', 'tool_failed'],
  },
  {
    id: 'adapter', label: 'Adaptateur',
    authority: 'Passerelle technique bornée vers un moteur, appareil ou service.',
    scope: 'Endpoint, protocole et schéma déclarés.',
    responsibilities: ['Traduire les contrats', 'Contrôler endpoint et protocole', 'Appliquer délais et repli', 'Isoler les erreurs de transport'],
    permissions: ['CONNECT_DECLARED_ENDPOINT', 'TRANSLATE_DECLARED_SCHEMA'],
    forbiddenActions: ['Exposer un service local publiquement', 'Contourner l’authentification', 'Élargir les destinations autorisées'],
    readableData: ['connection_contract', 'endpoint_configuration', 'request_payload'],
    writableData: ['response_payload', 'connection_health', 'transport_error'],
    mayDelegate: false,
    delegationBoundary: 'Aucune délégation ; l’adaptateur ne décide pas du routage fonctionnel.',
    auditEvents: ['connection_attempted', 'connection_verified', 'connection_failed', 'fallback_triggered'],
  },
  {
    id: 'manager', label: 'Gestionnaire',
    authority: 'Administration d’un service transversal dans les limites de sa politique.',
    scope: 'Gestionnaire attribué : mémoire, tâches, ressources, sécurité ou continuité.',
    responsibilities: ['Appliquer les règles de gestion', 'Maintenir les états cohérents', 'Refuser les transitions ou accès interdits', 'Fournir snapshots et diagnostics'],
    permissions: ['READ_MANAGER_SCOPE', 'APPLY_MANAGER_POLICY', 'REPORT_MANAGER_STATE'],
    forbiddenActions: ['Modifier la politique globale sans CORE', 'Accéder à des données hors périmètre', 'Ignorer le consentement'],
    readableData: ['managed_records', 'policy_configuration', 'resource_snapshot', 'event_metadata'],
    writableData: ['managed_state', 'manager_result', 'manager_diagnostic', 'audit_metadata'],
    mayDelegate: false,
    delegationBoundary: 'Aucune délégation d’autorité ; toute opération externe reste soumise à CORE.',
    auditEvents: ['manager_policy_applied', 'state_transition', 'access_denied', 'recovery_completed'],
  },
  {
    id: 'ui', label: 'Interface',
    authority: 'Présentation de l’état réel et recueil des commandes utilisateur.',
    scope: 'Affichage et interaction utilisateur.',
    responsibilities: ['Présenter les statuts vérifiés', 'Recueillir demandes et consentements', 'Rendre visibles erreurs et indisponibilités'],
    permissions: ['READ_PRESENTATION_STATE', 'SUBMIT_USER_COMMAND', 'CAPTURE_EXPLICIT_CONSENT'],
    forbiddenActions: ['Déclarer une action réussie avant retour backend', 'Inventer un statut', 'Accéder directement au coffre privé'],
    readableData: ['presentation_snapshot', 'user_visible_result', 'permission_prompt', 'diagnostic_summary'],
    writableData: ['user_command', 'user_consent_event', 'user_confirmation_event'],
    mayDelegate: false,
    delegationBoundary: 'Aucune délégation ; l’interface ne lance pas directement un domaine.',
    auditEvents: ['user_command_submitted', 'consent_recorded', 'confirmation_recorded'],
  },
  {
    id: 'supervisor', label: 'Superviseur',
    authority: 'Contrôle et diagnostic, sans autorité d’exécution de mission.',
    scope: 'État système, métriques et journaux minimisés.',
    responsibilities: ['Surveiller composants et connexions', 'Détecter anomalies', 'Produire diagnostics', 'Vérifier la traçabilité'],
    permissions: ['READ_HEALTH_METADATA', 'READ_MINIMIZED_AUDIT', 'REPORT_DIAGNOSTIC'],
    forbiddenActions: ['Lire le contenu personnel ou le coffre privé', 'Modifier les données métier', 'Exécuter une action utilisateur'],
    readableData: ['health_metadata', 'resource_metrics', 'connection_state', 'lifecycle_state', 'audit_metadata'],
    writableData: ['diagnostic', 'alert', 'supervision_snapshot'],
    mayDelegate: false,
    delegationBoundary: 'Aucune délégation ; les remédiations sont proposées à CORE.',
    auditEvents: ['health_check', 'anomaly_detected', 'diagnostic_emitted'],
  },
] as const;

export interface OrionDataEntityContract {
  readonly id: string;
  readonly label: string;
  readonly requiredFields: readonly string[];
  readonly optionalFields: readonly string[];
  readonly defaultSensitivity: OrionDataSensitivity;
  readonly allowedSensitivities: readonly OrionDataSensitivity[];
  readonly ownerRole: OrionInternalRoleId;
  readonly provenanceRequired: boolean;
  readonly retention: 'TASK_SCOPE' | 'LOCAL_PERSISTENT' | 'BOUNDED_SYSTEM_LOG' | 'USER_CONTROLLED' | 'EXPLICIT_APPROVAL';
  readonly llmAccess: 'NEVER' | 'POLICY_GATED' | 'APPROVED_EXCERPT_ONLY' | 'PUBLIC_OR_NON_SENSITIVE';
  readonly externalSearch: 'NEVER' | 'PUBLIC_ONLY' | 'EXPLICITLY_AUTHORIZED';
}

const data = (
  id: string,
  label: string,
  requiredFields: readonly string[],
  ownerRole: OrionInternalRoleId,
  defaultSensitivity: OrionDataSensitivity,
  retention: OrionDataEntityContract['retention'],
  llmAccess: OrionDataEntityContract['llmAccess'],
  externalSearch: OrionDataEntityContract['externalSearch'],
  optionalFields: readonly string[] = [],
  provenanceRequired = true,
): OrionDataEntityContract => ({
  id, label, requiredFields, optionalFields, ownerRole, defaultSensitivity,
  allowedSensitivities: Object.keys(DATA_SENSITIVITY_RULES) as OrionDataSensitivity[],
  provenanceRequired, retention, llmAccess, externalSearch,
});

export const ORION_DATA_ENTITY_CATALOG: readonly OrionDataEntityContract[] = [
  data('user', 'Utilisateur', ['userId', 'preferencesConsentState'], 'core', 'personnelle', 'USER_CONTROLLED', 'POLICY_GATED', 'NEVER', ['displayName', 'locale', 'createdAt']),
  data('orion_identity', 'Identité ORION', ['identityId', 'name', 'authorityOwner'], 'core', 'interne', 'LOCAL_PERSISTENT', 'PUBLIC_OR_NON_SENSITIVE', 'NEVER', ['motto', 'version']),
  data('family', 'Famille fonctionnelle', ['familyId', 'code', 'name', 'ownerRoleId'], 'family_lead', 'interne', 'LOCAL_PERSISTENT', 'PUBLIC_OR_NON_SENSITIVE', 'NEVER', ['mission', 'status']),
  data('domain', 'Domaine', ['domainId', 'familyId', 'name', 'mission', 'ownerRoleId'], 'domain_owner', 'interne', 'LOCAL_PERSISTENT', 'APPROVED_EXCERPT_ONLY', 'NEVER', ['responsibilities', 'capabilities', 'inputs', 'outputs', 'dependencies', 'permissions', 'lifecycle']),
  data('group', 'Groupe transversal', ['groupId', 'name', 'classification', 'mission'], 'transversal_group', 'interne', 'LOCAL_PERSISTENT', 'APPROVED_EXCERPT_ONLY', 'NEVER', ['state', 'enabledByDefault']),
  data('role', 'Rôle interne', ['roleId', 'label', 'authority', 'scope', 'permissions'], 'core', 'interne', 'LOCAL_PERSISTENT', 'PUBLIC_OR_NON_SENSITIVE', 'NEVER', ['responsibilities', 'forbiddenActions', 'delegationBoundary']),
  data('capability', 'Capacité', ['capabilityId', 'label', 'owner', 'status'], 'domain_owner', 'interne', 'LOCAL_PERSISTENT', 'APPROVED_EXCERPT_ONLY', 'NEVER', ['inputs', 'outputs', 'dependencies', 'tests']),
  data('function', 'Fonction', ['functionId', 'owner', 'inputSchema', 'outputSchema'], 'domain_owner', 'interne', 'LOCAL_PERSISTENT', 'APPROVED_EXCERPT_ONLY', 'NEVER', ['errorCodes', 'resourceBudget']),
  data('action', 'Action', ['actionId', 'riskLevel', 'requestedBy', 'authorizationState'], 'core', 'interne', 'TASK_SCOPE', 'APPROVED_EXCERPT_ONLY', 'NEVER', ['consentId', 'confirmationId', 'resultId']),
  data('tool', 'Outil', ['toolId', 'operation', 'inputSchema', 'outputSchema'], 'tool', 'interne', 'LOCAL_PERSISTENT', 'APPROVED_EXCERPT_ONLY', 'NEVER', ['version', 'resourceRequirements']),
  data('engine', 'Moteur', ['engineId', 'engineType', 'interface', 'availabilityState'], 'engine', 'interne', 'LOCAL_PERSISTENT', 'APPROVED_EXCERPT_ONLY', 'NEVER', ['modelId', 'version', 'resourceRequirements']),
  data('agent', 'Agent', ['agentId', 'roleId', 'taskScope', 'permissionSet'], 'specialist_agent', 'interne', 'TASK_SCOPE', 'APPROVED_EXCERPT_ONLY', 'NEVER', ['status', 'resultSchema']),
  data('service', 'Service', ['serviceId', 'ownerRoleId', 'contract', 'availabilityState'], 'manager', 'interne', 'LOCAL_PERSISTENT', 'APPROVED_EXCERPT_ONLY', 'NEVER', ['dependencies', 'healthCheck']),
  data('adapter', 'Adaptateur', ['adapterId', 'endpointPolicy', 'protocol', 'schemaVersion'], 'adapter', 'interne', 'LOCAL_PERSISTENT', 'APPROVED_EXCERPT_ONLY', 'NEVER', ['timeoutMs', 'fallback']),
  data('connector', 'Connecteur', ['connectorId', 'provider', 'permissionScope', 'connectionState'], 'adapter', 'confidentielle', 'USER_CONTROLLED', 'NEVER', 'EXPLICITLY_AUTHORIZED', ['accountSelector', 'lastVerifiedAt']),
  data('task', 'Tâche', ['taskId', 'ownerRoleId', 'priority', 'state'], 'core', 'interne', 'TASK_SCOPE', 'APPROVED_EXCERPT_ONLY', 'NEVER', ['dependencies', 'inputs', 'outputs', 'resourceBudget', 'dueAt']),
  data('mission', 'Mission', ['missionId', 'objective', 'ownerRoleId', 'taskIds'], 'core', 'interne', 'TASK_SCOPE', 'APPROVED_EXCERPT_ONLY', 'NEVER', ['priority', 'deadline', 'acceptanceCriteria']),
  data('process', 'Processus', ['processId', 'steps', 'executionPolicy'], 'core', 'interne', 'TASK_SCOPE', 'APPROVED_EXCERPT_ONLY', 'NEVER', ['trigger', 'rollbackPolicy']),
  data('event', 'Événement', ['eventId', 'type', 'timestamp', 'actorRoleId'], 'manager', 'interne', 'BOUNDED_SYSTEM_LOG', 'APPROVED_EXCERPT_ONLY', 'NEVER', ['correlationId', 'outcome']),
  data('permission', 'Permission', ['permissionId', 'subjectId', 'scope', 'decision'], 'core', 'confidentielle', 'USER_CONTROLLED', 'NEVER', 'NEVER', ['expiresAt', 'reason']),
  data('consent', 'Consentement', ['consentId', 'subjectId', 'purpose', 'grantedAt'], 'core', 'confidentielle', 'USER_CONTROLLED', 'NEVER', 'NEVER', ['expiresAt', 'revokedAt', 'evidence']),
  data('resource', 'Ressource', ['resourceId', 'kind', 'availability', 'constraints'], 'manager', 'interne', 'BOUNDED_SYSTEM_LOG', 'APPROVED_EXCERPT_ONLY', 'NEVER', ['capacity', 'usage', 'measuredAt']),
  data('dependency', 'Dépendance', ['dependencyId', 'sourceId', 'targetId', 'kind'], 'domain_owner', 'interne', 'LOCAL_PERSISTENT', 'APPROVED_EXCERPT_ONLY', 'NEVER', ['versionConstraint', 'optional']),
  data('connection', 'Connexion', ['connectionId', 'origin', 'destination', 'protocol', 'status'], 'adapter', 'interne', 'LOCAL_PERSISTENT', 'APPROVED_EXCERPT_ONLY', 'NEVER', ['schema', 'permissions', 'timeoutMs', 'fallback', 'lastCheckedAt']),
  data('memory', 'Mémoire', ['memoryId', 'space', 'source', 'sensitivity', 'createdAt'], 'manager', 'personnelle', 'USER_CONTROLLED', 'POLICY_GATED', 'NEVER', ['content', 'epistemicStatus', 'userApproved']),
  data('document', 'Document', ['documentId', 'format', 'source', 'sensitivity'], 'manager', 'interne', 'USER_CONTROLLED', 'POLICY_GATED', 'EXPLICITLY_AUTHORIZED', ['title', 'hash', 'sizeBytes', 'importedAt']),
  data('knowledge', 'Connaissance', ['knowledgeId', 'contentRef', 'source', 'epistemicStatus'], 'manager', 'interne', 'LOCAL_PERSISTENT', 'APPROVED_EXCERPT_ONLY', 'PUBLIC_ONLY', ['observedAt', 'confidence', 'version', 'expiry']),
  data('source', 'Source', ['sourceId', 'uriOrReference', 'publisher', 'retrievedAt'], 'supervisor', 'publique', 'LOCAL_PERSISTENT', 'PUBLIC_OR_NON_SENSITIVE', 'PUBLIC_ONLY', ['publishedAt', 'reliability', 'license']),
  data('proof', 'Preuve', ['proofId', 'claimId', 'sourceId', 'verificationState'], 'supervisor', 'interne', 'LOCAL_PERSISTENT', 'APPROVED_EXCERPT_ONLY', 'NEVER', ['hash', 'checkedAt', 'reviewer']),
  data('result', 'Résultat', ['resultId', 'taskId', 'status', 'producedAt'], 'core', 'interne', 'TASK_SCOPE', 'APPROVED_EXCERPT_ONLY', 'NEVER', ['payloadRef', 'warnings', 'confidence']),
  data('error', 'Erreur', ['errorId', 'componentId', 'code', 'occurredAt'], 'manager', 'interne', 'BOUNDED_SYSTEM_LOG', 'APPROVED_EXCERPT_ONLY', 'NEVER', ['message', 'recoverable', 'correlationId']),
  data('diagnostic', 'Diagnostic', ['diagnosticId', 'componentId', 'severity', 'checkedAt'], 'supervisor', 'interne', 'BOUNDED_SYSTEM_LOG', 'APPROVED_EXCERPT_ONLY', 'NEVER', ['findings', 'recommendations', 'evidenceRefs']),
  data('backup', 'Sauvegarde', ['backupId', 'createdAt', 'integrityHash', 'encryptionState'], 'manager', 'confidentielle', 'USER_CONTROLLED', 'NEVER', 'NEVER', ['sourceScope', 'sizeBytes', 'restorePoint']),
  data('version', 'Version', ['versionId', 'componentId', 'versionLabel', 'sourceRevision'], 'supervisor', 'interne', 'LOCAL_PERSISTENT', 'PUBLIC_OR_NON_SENSITIVE', 'NEVER', ['releasedAt', 'compatibility']),
  data('configuration', 'Configuration', ['configurationId', 'componentId', 'schemaVersion', 'updatedAt'], 'manager', 'confidentielle', 'USER_CONTROLLED', 'NEVER', 'NEVER', ['valuesRef', 'secretRefs', 'changeApproval']),
] as const;

export interface OrionFamilySubdomainIndexEntry {
  readonly id: string;
  readonly familyId: number;
  readonly familyName: string;
  readonly domainId: string;
  readonly name: string;
  readonly origin: 'CURRENT_DOMAIN_CATALOG';
  readonly implementationStatus: string;
}

export const ORION_FAMILY_SUBDOMAIN_INDEX: readonly OrionFamilySubdomainIndexEntry[] =
  ORION_MAIN_DOMAIN_DEFINITIONS.map((domain) => ({
    id: `family-${domain.familyId}-subdomain-${String(domain.ordinal).padStart(2, '0')}`,
    familyId: domain.familyId,
    familyName: domain.familyName,
    domainId: domain.id,
    name: domain.name,
    origin: 'CURRENT_DOMAIN_CATALOG',
    implementationStatus: domain.implementationStatus,
  }));

export interface OrionArchitectureGovernanceContract {
  readonly id: string;
  readonly rule: string;
  readonly enforcementOwner: 'CORE' | 'MANAGER' | 'DOMAIN_OWNER' | 'ADAPTER' | 'UI';
  readonly requiredEvidence: readonly string[];
}

export const ORION_ARCHITECTURE_GOVERNANCE_CONTRACTS: readonly OrionArchitectureGovernanceContract[] = [
  { id: 'single-core-authority', rule: 'CORE reste l’unique autorité d’identité, d’orchestration, d’arbitrage et de validation finale.', enforcementOwner: 'CORE', requiredEvidence: ['core-authority-check', 'delegation-boundary-check'] },
  { id: 'sequential-task-admission', rule: 'Une tâche active au maximum et une tâche en attente au maximum ; aucune exécution parallèle lourde non maîtrisée.', enforcementOwner: 'CORE', requiredEvidence: ['queue-snapshot', 'admission-test'] },
  { id: 'explicit-permission', rule: 'Toute action protégée est refusée par défaut sans permission, consentement ou confirmation requis.', enforcementOwner: 'CORE', requiredEvidence: ['authorization-decision', 'consent-record'] },
  { id: 'least-privilege', rule: 'Chaque rôle, domaine, outil et adaptateur n’accède qu’aux données et opérations déclarées.', enforcementOwner: 'CORE', requiredEvidence: ['role-contract', 'access-decision'] },
  { id: 'private-vault-isolation', rule: 'Le coffre privé reste verrouillé par défaut et exclu du LLM et de la recherche externe.', enforcementOwner: 'MANAGER', requiredEvidence: ['vault-lock-state', 'denied-llm-access-test'] },
  { id: 'sensor-explicit-activation', rule: 'Caméra et microphone restent désactivés par défaut et nécessitent une activation explicite et visible.', enforcementOwner: 'CORE', requiredEvidence: ['sensor-state', 'consent-event'] },
  { id: 'truthful-status', rule: 'Une connexion préparée, un moteur absent ou un domaine non exécutable ne peut être déclaré opérationnel.', enforcementOwner: 'UI', requiredEvidence: ['connection-probe', 'runtime-health-state'] },
  { id: 'provenance-preservation', rule: 'Les connaissances et preuves conservent source, date, fiabilité et état épistémique.', enforcementOwner: 'MANAGER', requiredEvidence: ['source-reference', 'epistemic-status'] },
  { id: 'no-unapproved-learning', rule: 'Toute écriture durable de connaissance ou mémoire expérientielle requiert l’approbation prévue.', enforcementOwner: 'MANAGER', requiredEvidence: ['approval-event', 'write-audit'] },
  { id: 'external-action-confirmation', rule: 'Les communications externes et actions sensibles ou irréversibles exigent consentement et confirmation.', enforcementOwner: 'CORE', requiredEvidence: ['risk-policy', 'confirmation-event'] },
  { id: 'resource-aware-lifecycle', rule: 'Les composants non vitaux sont activés selon la demande et les ressources ; CORE et protections A sont préservés.', enforcementOwner: 'MANAGER', requiredEvidence: ['resource-snapshot', 'lifecycle-transition'] },
  { id: 'recovery-and-continuity', rule: 'Les erreurs sont isolées, tracées et récupérées sans masquer les échecs ni détruire les données.', enforcementOwner: 'MANAGER', requiredEvidence: ['error-record', 'recovery-result'] },
] as const;

export interface OrionArchitectureContractValidation {
  readonly valid: boolean;
  readonly errors: readonly string[];
  readonly counts: {
    readonly roles: number;
    readonly dataEntities: number;
    readonly familySubdomains: number;
    readonly governanceContracts: number;
  };
}

export function validateOrionArchitectureContracts(): OrionArchitectureContractValidation {
  const errors: string[] = [];
  const roleIds = new Set(ORION_ROLE_CONTRACTS.map((role) => role.id));
  const entityIds = new Set(ORION_DATA_ENTITY_CATALOG.map((entity) => entity.id));
  if (ORION_ROLE_CONTRACTS.length !== 11 || roleIds.size !== 11) errors.push('ROLE_CONTRACT_COUNT_OR_ID_COLLISION');
  if (OFFICIAL_INTERNAL_ROLES.length !== 11 || OFFICIAL_INTERNAL_ROLES.some((role) => !roleIds.has(role.id as OrionInternalRoleId))) {
    errors.push('ROLE_REGISTRY_CONTRACT_MISMATCH');
  }
  if (ORION_DATA_ENTITY_CATALOG.length !== 35 || entityIds.size !== 35) errors.push('DATA_ENTITY_COUNT_OR_ID_COLLISION');
  if (ORION_FAMILY_SUBDOMAIN_INDEX.length !== 32) errors.push('FAMILY_SUBDOMAIN_COUNT_MISMATCH');
  if (ORION_FAMILY_SUBDOMAIN_INDEX.some((entry) => !OFFICIAL_FUNCTIONAL_FAMILIES.some((family) => family.id === entry.familyId))) {
    errors.push('SUBDOMAIN_UNKNOWN_FAMILY');
  }
  if (ORION_ROLE_CONTRACTS.some((role) => role.id !== 'core' && role.authority.includes('Autorité centrale unique'))) {
    errors.push('CORE_AUTHORITY_DUPLICATION');
  }
  if (ORION_ROLE_CONTRACTS.some((role) => !role.forbiddenActions.length || !role.permissions.length)) {
    errors.push('ROLE_BOUNDARY_INCOMPLETE');
  }
  if (ORION_DATA_ENTITY_CATALOG.some((entity) =>
    !entity.requiredFields.length ||
    !entity.allowedSensitivities.includes(entity.defaultSensitivity) ||
    !roleIds.has(entity.ownerRole)
  )) errors.push('DATA_ENTITY_CONTRACT_INVALID');
  if (ORION_ARCHITECTURE_GOVERNANCE_CONTRACTS.length !== 12) errors.push('GOVERNANCE_CONTRACT_COUNT_MISMATCH');
  return {
    valid: errors.length === 0,
    errors,
    counts: {
      roles: ORION_ROLE_CONTRACTS.length,
      dataEntities: ORION_DATA_ENTITY_CATALOG.length,
      familySubdomains: ORION_FAMILY_SUBDOMAIN_INDEX.length,
      governanceContracts: ORION_ARCHITECTURE_GOVERNANCE_CONTRACTS.length,
    },
  };
}

export function getOrionRoleContract(roleId: OrionInternalRoleId): OrionRoleContract | null {
  return ORION_ROLE_CONTRACTS.find((role) => role.id === roleId) ?? null;
}

export function getOrionDataEntityContract(entityId: string): OrionDataEntityContract | null {
  return ORION_DATA_ENTITY_CATALOG.find((entity) => entity.id === entityId) ?? null;
}

export function getOrionFamilySubdomains(familyId: number): readonly OrionFamilySubdomainIndexEntry[] {
  return ORION_FAMILY_SUBDOMAIN_INDEX.filter((entry) => entry.familyId === familyId);
}

export function evaluateOrionDataAccess(
  entityId: string,
  sensitivity: OrionDataSensitivity,
  context: {
    callerRole: OrionInternalRoleId;
    purpose: 'read' | 'write' | 'llm' | 'external_search';
    explicitConsent?: boolean;
    approvedExcerpt?: boolean;
    externalSearchAuthorized?: boolean;
    personalMemoryEnabled?: boolean;
    unlockedPrivateVault?: boolean;
  }
): { allowed: boolean; reason?: string } {
  const entity = getOrionDataEntityContract(entityId);
  if (!entity) return { allowed: false, reason: 'UNKNOWN_DATA_ENTITY' };
  if (!entity.allowedSensitivities.includes(sensitivity)) return { allowed: false, reason: 'INVALID_SENSITIVITY' };
  if (entity.id === 'memory' && sensitivity === 'privee_protegee' && !context.unlockedPrivateVault) {
    return { allowed: false, reason: 'PRIVATE_VAULT_LOCKED' };
  }
  if (entity.id === 'memory' && sensitivity === 'personnelle' && context.personalMemoryEnabled !== true) {
    return { allowed: false, reason: 'PERSONAL_MEMORY_DISABLED_OR_UNCONFIRMED' };
  }
  if (sensitivity === 'privee_protegee' && context.callerRole !== 'core' && context.callerRole !== 'manager') {
    return { allowed: false, reason: 'PRIVATE_DATA_ROLE_FORBIDDEN' };
  }
  if (context.purpose === 'llm') {
    if (entity.llmAccess === 'NEVER') return { allowed: false, reason: 'LLM_ACCESS_FORBIDDEN' };
    if (entity.llmAccess === 'POLICY_GATED' && !context.explicitConsent) {
      return { allowed: false, reason: 'LLM_POLICY_CONSENT_REQUIRED' };
    }
    if (entity.llmAccess === 'APPROVED_EXCERPT_ONLY' && !context.approvedExcerpt) {
      return { allowed: false, reason: 'APPROVED_EXCERPT_REQUIRED' };
    }
    if (sensitivity === 'confidentielle' || sensitivity === 'sensible' || sensitivity === 'privee_protegee') {
      return { allowed: false, reason: 'SENSITIVE_DATA_NOT_INJECTED_TO_LLM' };
    }
  }
  if (context.purpose === 'external_search') {
    if (entity.externalSearch === 'NEVER') return { allowed: false, reason: 'EXTERNAL_SEARCH_FORBIDDEN' };
    if (entity.externalSearch === 'PUBLIC_ONLY' && sensitivity !== 'publique') {
      return { allowed: false, reason: 'PUBLIC_DATA_ONLY' };
    }
    if (entity.externalSearch === 'EXPLICITLY_AUTHORIZED' && !context.externalSearchAuthorized) {
      return { allowed: false, reason: 'EXTERNAL_SEARCH_AUTHORIZATION_REQUIRED' };
    }
  }
  if ((sensitivity === 'confidentielle' || sensitivity === 'sensible' || sensitivity === 'privee_protegee') &&
      context.callerRole !== 'core' && !context.explicitConsent) {
    return { allowed: false, reason: 'EXPLICIT_CONSENT_REQUIRED' };
  }
  if (context.purpose === 'write' && context.callerRole === 'supervisor') {
    return { allowed: false, reason: 'SUPERVISOR_READ_ONLY' };
  }
  if (context.purpose === 'write' && context.callerRole !== 'core' && context.callerRole !== entity.ownerRole) {
    return { allowed: false, reason: 'DATA_OWNER_ROLE_REQUIRED' };
  }
  return { allowed: true };
}
