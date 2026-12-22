import {
  DATA_SENSITIVITY_RULES,
  OFFICIAL_FUNCTIONAL_FAMILIES,
  OFFICIAL_FUNCTIONAL_GROUPINGS,
  OFFICIAL_INTERNAL_ROLES,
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
    writableData: ['task', 'mission', 'process', 'event', 'permission_state', 'consent_state', 'resource_state', 'connection', 'system_memory', 'result', 'error', 'diagnostic', 'configuration'],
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
    readableData: ['family', 'domain', 'capability', 'task', 'dependency', 'connection', 'result'],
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
    readableData: ['domain', 'capability', 'function', 'action', 'knowledge', 'dependency', 'resource', 'task'],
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
    readableData: ['group', 'service', 'resource', 'connection'],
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
    readableData: ['task', 'domain', 'dependency', 'resource', 'knowledge'],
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
    readableData: ['engine', 'source', 'knowledge', 'approved_context_excerpt', 'runtime_constraints'],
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
    readableData: ['tool', 'resource'],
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
    readableData: ['connection', 'connector', 'adapter', 'configuration'],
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
    readableData: ['memory', 'task', 'document', 'knowledge', 'resource', 'event', 'error', 'backup', 'configuration', 'service'],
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
    readableData: ['user', 'task', 'mission', 'result', 'permission', 'consent', 'diagnostic', 'domain', 'group'],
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
    readableData: ['diagnostic', 'resource', 'connection', 'error', 'event', 'proof', 'source', 'version', 'domain', 'group'],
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

const SENSITIVITY_ORDER = Object.keys(DATA_SENSITIVITY_RULES) as OrionDataSensitivity[];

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
  allowedSensitivities: SENSITIVITY_ORDER.slice(SENSITIVITY_ORDER.indexOf(defaultSensitivity)),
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

export interface OrionFamilyContract {
  readonly familyId: number;
  readonly code: string;
  readonly name: string;
  readonly mission: string;
  readonly domainIds: readonly string[];
  readonly responsibilities: readonly string[];
  readonly inputs: readonly string[];
  readonly outputs: readonly string[];
  readonly permissions: readonly string[];
  readonly origin: 'FAMILY_CATALOG_DERIVED';
  readonly validationStatus: 'PENDING_USER_REVIEW';
}

const FAMILY_MISSIONS: Record<number, {
  mission: string;
  responsibilities: readonly string[];
  inputs: readonly string[];
  outputs: readonly string[];
}> = {
  1: {
    mission: 'Assurer la compréhension, le raisonnement, l’analyse et l’adaptation des traitements.',
    responsibilities: ['Qualifier les demandes', 'Structurer les problèmes', 'Évaluer la cohérence', 'Préparer les analyses pour arbitrage CORE'],
    inputs: ['Messages', 'Contexte autorisé', 'Données de tâche'],
    outputs: ['Intentions', 'Analyses', 'Hypothèses', 'Résultats argumentés'],
  },
  2: {
    mission: 'Gérer les échanges avec l’utilisateur et les modalités de perception explicitement autorisées.',
    responsibilities: ['Présenter les réponses', 'Gérer les sessions vocales autorisées', 'Traiter les images fournies', 'Signaler les états des capteurs'],
    inputs: ['Messages', 'Audio explicitement activé', 'Images fournies'],
    outputs: ['Réponses', 'Transcriptions', 'Analyses visuelles', 'États de session'],
  },
  3: {
    mission: 'Organiser les tâches, missions, échéances et flux de travail demandés.',
    responsibilities: ['Décomposer les objectifs', 'Gérer les priorités', 'Suivre les dépendances', 'Préparer les rappels autorisés'],
    inputs: ['Objectifs', 'Échéances', 'Contraintes', 'Disponibilités autorisées'],
    outputs: ['Tâches', 'Plannings', 'États d’avancement', 'Alertes de conflit'],
  },
  4: {
    mission: 'Rechercher, évaluer, structurer et maintenir les connaissances avec provenance.',
    responsibilities: ['Rechercher des sources', 'Vérifier fiabilité et fraîcheur', 'Indexer les documents', 'Proposer les mises à jour soumises à approbation'],
    inputs: ['Questions', 'Documents', 'Sources', 'Bibliothèque autorisée'],
    outputs: ['Résultats sourcés', 'Documents indexés', 'Connaissances qualifiées', 'Rapports de lacunes'],
  },
  5: {
    mission: 'Concevoir et superviser les logiciels, systèmes, réseaux et équipements autorisés.',
    responsibilities: ['Analyser le code', 'Diagnostiquer les systèmes', 'Contrôler les connexions', 'Préserver l’intégrité des appareils et données'],
    inputs: ['Code', 'Configurations', 'Métriques système', 'Contrats techniques'],
    outputs: ['Modifications proposées', 'Diagnostics', 'États de connexion', 'Plans de maintenance'],
  },
  6: {
    mission: 'Produire des contenus et modèles créatifs ou techniques selon un brief explicite.',
    responsibilities: ['Préparer des contenus', 'Concevoir des médias', 'Définir des modèles', 'Distinguer simulation et observation'],
    inputs: ['Briefs', 'Références autorisées', 'Hypothèses', 'Paramètres'],
    outputs: ['Contenus', 'Visuels', 'Modèles', 'Résultats simulés'],
  },
  7: {
    mission: 'Fournir une assistance informative liée à la vie personnelle et à l’environnement autorisé.',
    responsibilities: ['Analyser les informations fournies', 'Préparer des déplacements', 'Aider à organiser les environnements', 'Respecter la confidentialité des données personnelles'],
    inputs: ['Demandes', 'Données volontairement fournies', 'Localisation autorisée', 'Mesures environnementales'],
    outputs: ['Synthèses', 'Plans indicatifs', 'Itinéraires', 'Alertes et recommandations prudentes'],
  },
  8: {
    mission: 'Analyser les ressources économiques et les données, et soutenir la continuité du système.',
    responsibilities: ['Calculer des indicateurs', 'Comparer des scénarios', 'Contrôler la qualité des données', 'Préparer sauvegardes et reprise'],
    inputs: ['Données économiques', 'Jeux de données autorisés', 'État système', 'Politiques de continuité'],
    outputs: ['Analyses', 'Indicateurs', 'Rapports de qualité', 'Plans de sauvegarde et reprise'],
  },
};

export const ORION_FAMILY_CONTRACTS: readonly OrionFamilyContract[] =
  OFFICIAL_FUNCTIONAL_FAMILIES.map((family) => {
    const detail = FAMILY_MISSIONS[family.id];
    return {
      familyId: family.id,
      code: family.code,
      name: family.name,
      mission: detail.mission,
      domainIds: ORION_FAMILY_SUBDOMAIN_INDEX
        .filter((entry) => entry.familyId === family.id)
        .map((entry) => entry.domainId),
      responsibilities: detail.responsibilities,
      inputs: detail.inputs,
      outputs: detail.outputs,
      permissions: ['CORE_ROUTED', 'LEAST_PRIVILEGE', 'DECLARED_DOMAIN_PERMISSIONS'],
      origin: 'FAMILY_CATALOG_DERIVED',
      validationStatus: 'PENDING_USER_REVIEW',
    };
  });

export interface OrionFunctionalGroupingContract {
  readonly id: number;
  readonly name: string;
  readonly primaryOwner: string;
  readonly purpose: string;
  readonly responsibilities: readonly string[];
  readonly inputs: readonly string[];
  readonly outputs: readonly string[];
  readonly constraints: readonly string[];
  readonly implementationStatus: 'CONTRACT_DEFINED';
}

const GROUPING_DETAILS: Record<number, Omit<OrionFunctionalGroupingContract, 'id' | 'name' | 'primaryOwner' | 'implementationStatus'>> = {
  1: { purpose: 'Organiser et transmettre les connaissances utiles à l’apprentissage.', responsibilities: ['Indexer les connaissances', 'Préparer des explications', 'Préserver les sources'], inputs: ['Documents', 'Questions', 'Sources'], outputs: ['Fiches de connaissance', 'Synthèses pédagogiques'], constraints: ['Provenance obligatoire', 'Aucune écriture durable sans approbation'] },
  2: { purpose: 'Conduire les recherches documentaires et scientifiques.', responsibilities: ['Rechercher', 'Comparer les sources', 'Vérifier les unités et méthodes'], inputs: ['Questions', 'Sources', 'Données'], outputs: ['Résultats sourcés', 'Analyses scientifiques'], constraints: ['Ne pas inventer de source', 'Distinguer hypothèse et observation'] },
  3: { purpose: 'Coordonner la sécurité, la cybersécurité et la gestion des risques.', responsibilities: ['Évaluer les risques', 'Contrôler les permissions', 'Préparer les mesures de continuité'], inputs: ['Événements', 'Politiques', 'État des composants'], outputs: ['Décisions de refus', 'Diagnostics', 'Plans de réduction des risques'], constraints: ['CORE conserve l’autorité', 'Refus par défaut des actions protégées'] },
  4: { purpose: 'Maintenir les systèmes, infrastructures et équipements autorisés.', responsibilities: ['Diagnostiquer', 'Préparer les opérations', 'Vérifier les résultats'], inputs: ['Métriques', 'Configurations', 'État matériel'], outputs: ['Diagnostics', 'Plans de maintenance'], constraints: ['Aucune opération destructive sans confirmation', 'Capteurs désactivés par défaut'] },
  5: { purpose: 'Analyser les ressources économiques, énergétiques et décisionnelles.', responsibilities: ['Calculer les indicateurs', 'Comparer les scénarios', 'Documenter les hypothèses'], inputs: ['Données économiques', 'Paramètres énergétiques', 'Critères'], outputs: ['Calculs', 'Comparaisons', 'Scénarios'], constraints: ['Pas de transaction', 'Hypothèses et incertitudes visibles'] },
  6: { purpose: 'Soutenir les communications, relations et collaborations.', responsibilities: ['Préparer les échanges', 'Structurer les réunions', 'Coordonner les contributions'], inputs: ['Objectifs', 'Participants fournis', 'Documents autorisés'], outputs: ['Ordres du jour', 'Synthèses', 'Propositions'], constraints: ['Aucune communication externe sans confirmation'] },
  7: { purpose: 'Organiser l’assistance et les tâches quotidiennes.', responsibilities: ['Structurer les tâches', 'Suivre les échéances', 'Signaler les conflits'], inputs: ['Demandes', 'Priorités', 'Dates'], outputs: ['Listes de tâches', 'Plannings', 'Alertes'], constraints: ['Une tâche active et une en attente au maximum'] },
  8: { purpose: 'Traiter les informations de santé, sport et alimentation dans un cadre informatif.', responsibilities: ['Résumer les données fournies', 'Présenter des informations générales', 'Signaler les limites'], inputs: ['Données volontairement fournies', 'Objectifs déclarés'], outputs: ['Synthèses', 'Suivis indicatifs'], constraints: ['Aucun diagnostic ni prescription', 'Respect des données personnelles'] },
  9: { purpose: 'Coordonner la création, la robotique et les simulations.', responsibilities: ['Préparer les modèles', 'Organiser la production', 'Vérifier les hypothèses'], inputs: ['Brief', 'Paramètres', 'Contraintes'], outputs: ['Contenus', 'Modèles', 'Résultats simulés'], constraints: ['Aucune commande physique autonome', 'Simulation distinguée du réel'] },
  10: { purpose: 'Coordonner environnement, domotique et mobilité.', responsibilities: ['Analyser les conditions', 'Préparer les itinéraires', 'Contrôler les autorisations des équipements'], inputs: ['Données environnementales', 'Destination', 'État des équipements'], outputs: ['Analyses', 'Itinéraires', 'Scénarios domotiques'], constraints: ['Localisation partagée volontairement', 'Aucune surveillance cachée'] },
  11: { purpose: 'Anticiper les besoins et préparer des propositions sous contrôle CORE.', responsibilities: ['Détecter les échéances', 'Identifier les lacunes', 'Proposer des actions pertinentes'], inputs: ['Contexte autorisé', 'Tâches', 'État des ressources'], outputs: ['Alertes', 'Propositions', 'Plans préparatoires'], constraints: ['Pas d’action externe autonome', 'Pas d’apprentissage durable sans approbation'] },
};

export const ORION_FUNCTIONAL_GROUPING_CONTRACTS: readonly OrionFunctionalGroupingContract[] =
  OFFICIAL_FUNCTIONAL_GROUPINGS.map((grouping) => ({
    id: grouping.id,
    name: grouping.name,
    primaryOwner: grouping.primaryOwner,
    ...GROUPING_DETAILS[grouping.id],
    implementationStatus: 'CONTRACT_DEFINED',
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

export interface OrionScenarioContract {
  readonly id: string;
  readonly title: string;
  readonly familyIds: readonly number[];
  readonly coreStages: readonly string[];
  readonly expectedOutcome: string;
  readonly safeFallback: string;
  readonly origin: 'MASTER_BLUEPRINT_SCENARIO';
  readonly implementationStatus: 'CONTRACT_DEFINED';
}

export const ORION_SCENARIO_CONTRACTS: readonly OrionScenarioContract[] = [
  { id: 'scenario-01', title: 'Question simple', familyIds: [1, 2], coreStages: ['qualifier la demande', 'répondre avec les capacités disponibles', 'vérifier la cohérence'], expectedOutcome: 'Réponse directe proportionnée à la demande.', safeFallback: 'Réponse CORE déterministe avec limites explicites.', origin: 'MASTER_BLUEPRINT_SCENARIO', implementationStatus: 'CONTRACT_DEFINED' },
  { id: 'scenario-02', title: 'Recherche scientifique', familyIds: [1, 4, 5], coreStages: ['définir la question', 'rechercher et qualifier les sources', 'analyser ou calculer', 'vérifier unités et provenance', 'valider la synthèse'], expectedOutcome: 'Analyse sourcée distinguant faits, hypothèses et incertitudes.', safeFallback: 'Calcul déterministe ou explication des sources indisponibles.', origin: 'MASTER_BLUEPRINT_SCENARIO', implementationStatus: 'CONTRACT_DEFINED' },
  { id: 'scenario-03', title: 'Organisation personnelle', familyIds: [3], coreStages: ['extraire objectif et échéance', 'préparer les tâches', 'vérifier les conflits', 'demander confirmation avant écriture durable'], expectedOutcome: 'Plan de tâches avec statuts et dépendances.', safeFallback: 'Proposer un plan sans modifier le calendrier ni envoyer de rappel externe.', origin: 'MASTER_BLUEPRINT_SCENARIO', implementationStatus: 'CONTRACT_DEFINED' },
  { id: 'scenario-04', title: 'Diagnostic Android', familyIds: [5, 8], coreStages: ['collecter les métriques autorisées', 'évaluer ressources et santé', 'identifier les risques', 'proposer une intervention réversible'], expectedOutcome: 'Diagnostic traçable sans opération destructive non autorisée.', safeFallback: 'Rapport en lecture seule si les métriques ne sont pas disponibles.', origin: 'MASTER_BLUEPRINT_SCENARIO', implementationStatus: 'CONTRACT_DEFINED' },
  { id: 'scenario-05', title: 'Conception énergétique', familyIds: [1, 4, 7, 8], coreStages: ['collecter les besoins', 'valider unités et hypothèses', 'dimensionner', 'calculer marges', 'présenter les limites'], expectedOutcome: 'Dimensionnement calculé et hypothèses visibles.', safeFallback: 'Calcul partiel avec paramètres manquants explicitement signalés.', origin: 'MASTER_BLUEPRINT_SCENARIO', implementationStatus: 'CONTRACT_DEFINED' },
  { id: 'scenario-06', title: 'Suivi des habitudes de santé et du sommeil, sans diagnostic', familyIds: [3, 7], coreStages: ['obtenir les données volontairement fournies', 'résumer les tendances', 'signaler les limites', 'préparer des questions de suivi'], expectedOutcome: 'Résumé informatif sans diagnostic ni prescription.', safeFallback: 'Conseils généraux prudents et orientation vers un professionnel si nécessaire.', origin: 'MASTER_BLUEPRINT_SCENARIO', implementationStatus: 'CONTRACT_DEFINED' },
  { id: 'scenario-07', title: 'Incident de sécurité', familyIds: [1, 5, 8], coreStages: ['contenir le périmètre concerné', 'préserver les preuves', 'évaluer les permissions', 'isoler le composant', 'préparer la récupération'], expectedOutcome: 'Incident tracé, contenu et traité sans effacer les éléments utiles.', safeFallback: 'Refus des opérations risquées et maintien des protections CORE.', origin: 'MASTER_BLUEPRINT_SCENARIO', implementationStatus: 'CONTRACT_DEFINED' },
  { id: 'scenario-08', title: 'Création immersive et simulation', familyIds: [1, 6], coreStages: ['qualifier le brief', 'définir les hypothèses', 'produire ou simuler', 'distinguer contenu simulé et observation', 'valider le livrable'], expectedOutcome: 'Livrable créatif ou résultat de simulation clairement qualifié.', safeFallback: 'Spécification textuelle si le moteur média ou simulation manque.', origin: 'MASTER_BLUEPRINT_SCENARIO', implementationStatus: 'CONTRACT_DEFINED' },
  { id: 'scenario-09', title: 'Évolution des connaissances', familyIds: [1, 4], coreStages: ['identifier une lacune', 'rechercher des sources', 'évaluer fiabilité et fraîcheur', 'comparer les informations', 'soumettre une proposition'], expectedOutcome: 'Proposition sourcée de mise à jour soumise à approbation.', safeFallback: 'Rapport de lacunes sans écriture durable.', origin: 'MASTER_BLUEPRINT_SCENARIO', implementationStatus: 'CONTRACT_DEFINED' },
  { id: 'scenario-10', title: 'Projet entrepreneurial global', familyIds: [1, 3, 4, 8], coreStages: ['définir objectifs et contraintes', 'analyser marché et ressources', 'construire scénarios', 'évaluer risques', 'préparer le plan', 'faire valider les décisions engageantes'], expectedOutcome: 'Dossier structuré avec hypothèses, coûts, risques et étapes.', safeFallback: 'Étude préparatoire sans transaction ni engagement externe.', origin: 'MASTER_BLUEPRINT_SCENARIO', implementationStatus: 'CONTRACT_DEFINED' },
] as const;

export type OrionExceptionalCaseId =
  | 'internet-outage'
  | 'memory-unavailable'
  | 'low-ram'
  | 'domain-failure'
  | 'qwen-unavailable'
  | 'contradictory-information'
  | 'permission-denied'
  | 'low-storage'
  | 'low-battery-or-overheat'
  | 'impossible-mission'
  | 'abrupt-interruption'
  | 'simultaneous-incidents';

export interface OrionExceptionalCasePolicy {
  readonly id: OrionExceptionalCaseId;
  readonly title: string;
  readonly coreDecision: string;
  readonly immediateActions: readonly string[];
  readonly preserve: readonly string[];
  readonly fallback: string;
  readonly userNotice: string;
  readonly recoveryCondition: string;
  readonly requiresUserDecision: boolean;
}

export const ORION_EXCEPTIONAL_CASE_POLICIES: readonly OrionExceptionalCasePolicy[] = [
  { id: 'internet-outage', title: 'Coupure Internet', coreDecision: 'Passer en mode local et bloquer les opérations distantes.', immediateActions: ['marquer les connexions distantes indisponibles', 'conserver les fonctions locales', 'ne pas simuler de résultat web'], preserve: ['CORE', 'données locales', 'tâches en cours'], fallback: 'Recherche locale, connaissances déjà indexées et calcul déterministe.', userNotice: 'La connexion Internet est indisponible ; les résultats distants ne sont pas accessibles.', recoveryCondition: 'Une sonde réseau autorisée confirme le rétablissement.', requiresUserDecision: false },
  { id: 'memory-unavailable', title: 'Mémoire centrale indisponible', coreDecision: 'Continuer sans mémoire et interdire toute reconstruction supposée.', immediateActions: ['isoler le service mémoire', 'désactiver les lectures/écritures concernées', 'continuer les fonctions sans mémoire'], preserve: ['données mémoire intactes', 'coffre privé verrouillé'], fallback: 'Conversation sans mémoire personnelle ni contexte persistant.', userNotice: 'La mémoire est indisponible ; aucune information manquante ne sera supposée.', recoveryCondition: 'Le gestionnaire mémoire est restauré et son intégrité vérifiée.', requiresUserDecision: false },
  { id: 'low-ram', title: 'RAM insuffisante', coreDecision: 'Réduire la charge et préserver CORE.', immediateActions: ['refuser les nouvelles tâches lourdes', 'suspendre les groupes non vitaux', 'sélectionner un moteur plus léger si disponible'], preserve: ['CORE', 'groupe 4 sécurité', 'état des tâches'], fallback: 'Mode léger déterministe et traitement séquentiel.', userNotice: 'La mémoire vive disponible est insuffisante ; les opérations lourdes sont différées.', recoveryCondition: 'Les métriques RAM repassent au-dessus du seuil de reprise.', requiresUserDecision: false },
  { id: 'domain-failure', title: 'Domaine défaillant', coreDecision: 'Isoler le domaine et empêcher la propagation de l’erreur.', immediateActions: ['marquer le domaine en erreur', 'arrêter ses étapes dépendantes', 'journaliser le code d’erreur'], preserve: ['CORE', 'résultats déjà validés', 'autres domaines sains'], fallback: 'Repli vers un domaine autorisé ou réponse CORE limitée.', userNotice: 'Un domaine a échoué ; les étapes dépendantes sont suspendues.', recoveryCondition: 'Contrôle de santé réussi puis transition autorisée vers PRET.', requiresUserDecision: false },
  { id: 'qwen-unavailable', title: 'Qwen indisponible', coreDecision: 'Ne pas confondre moteur linguistique et identité ORION.', immediateActions: ['marquer la passerelle indisponible', 'appliquer le cooldown', 'éviter les appels répétés inutiles'], preserve: ['identité ORION', 'CORE', 'calculs déterministes'], fallback: 'Thoth et capacités CORE déterministes ; signaler les limites linguistiques.', userNotice: 'Le moteur linguistique local est indisponible ; CORE reste actif en mode dégradé.', recoveryCondition: 'La passerelle et le moteur répondent à une sonde valide.', requiresUserDecision: false },
  { id: 'contradictory-information', title: 'Informations contradictoires', coreDecision: 'Conserver les deux versions et arbitrer selon provenance et fraîcheur.', immediateActions: ['ne pas écraser les données', 'comparer les sources', 'marquer l’incertitude', 'demander précision si nécessaire'], preserve: ['sources originales', 'horodatages', 'historique de décision'], fallback: 'Présenter les contradictions sans conclure au-delà des preuves.', userNotice: 'Des informations contradictoires ont été détectées ; leur origine est indiquée.', recoveryCondition: 'Une source fiable ou une clarification résout le conflit.', requiresUserDecision: true },
  { id: 'permission-denied', title: 'Permission refusée', coreDecision: 'Refuser l’action protégée sans contournement.', immediateActions: ['arrêter l’opération concernée', 'ne pas essayer une voie alternative non autorisée', 'journaliser le refus sans contenu privé'], preserve: ['état précédent', 'données non modifiées'], fallback: 'Lecture seule ou explication de la permission manquante.', userNotice: 'L’opération est bloquée car la permission requise n’a pas été accordée.', recoveryCondition: 'L’utilisateur accorde explicitement la permission appropriée.', requiresUserDecision: true },
  { id: 'low-storage', title: 'Stockage presque plein', coreDecision: 'Protéger les données existantes et suspendre les écritures non essentielles.', immediateActions: ['bloquer les téléchargements', 'arrêter les écritures volumineuses', 'préserver les sauvegardes et modèles'], preserve: ['données utilisateur', 'sauvegardes', 'modèles installés'], fallback: 'Mode lecture seule et nettoyage proposé sans suppression automatique.', userNotice: 'Le stockage est presque plein ; les opérations volumineuses sont suspendues.', recoveryCondition: 'L’espace libre dépasse le seuil de reprise après vérification.', requiresUserDecision: true },
  { id: 'low-battery-or-overheat', title: 'Batterie faible ou surchauffe', coreDecision: 'Réduire immédiatement la charge et arrêter les tâches lourdes non essentielles.', immediateActions: ['différer les calculs lourds', 'réduire l’activité des moteurs', 'suspendre les groupes non vitaux'], preserve: ['CORE', 'état de reprise', 'données déjà validées'], fallback: 'Mode minimal jusqu’au retour à des conditions matérielles sûres.', userNotice: 'Les conditions matérielles imposent une réduction de charge.', recoveryCondition: 'Batterie et état thermique repassent dans les seuils autorisés.', requiresUserDecision: false },
  { id: 'impossible-mission', title: 'Mission impossible', coreDecision: 'Ne pas déclarer un succès ; expliquer le blocage et proposer un périmètre réalisable.', immediateActions: ['identifier la contrainte bloquante', 'arrêter les étapes impossibles', 'conserver les résultats valides'], preserve: ['résultats partiels vérifiés', 'motifs d’échec'], fallback: 'Proposition de sous-tâche réalisable ou demande de clarification.', userNotice: 'La mission ne peut pas être terminée dans les contraintes actuelles.', recoveryCondition: 'Les données, permissions ou ressources manquantes deviennent disponibles.', requiresUserDecision: true },
  { id: 'abrupt-interruption', title: 'Interruption brutale', coreDecision: 'Reprendre uniquement depuis un état cohérent et vérifié.', immediateActions: ['détecter les tâches interrompues', 'vérifier le dernier point de reprise', 'réconcilier les écritures incomplètes'], preserve: ['sauvegardes', 'journal de reprise', 'résultats validés'], fallback: 'Recommencer l’étape non confirmée sans dupliquer une action externe.', userNotice: 'Une interruption a été détectée ; l’état de reprise est en cours de vérification.', recoveryCondition: 'Intégrité vérifiée et reprise explicitement autorisée par CORE.', requiresUserDecision: false },
  { id: 'simultaneous-incidents', title: 'Incidents simultanés', coreDecision: 'Appliquer une priorité séquentielle : sécurité/CORE, continuité, ressources, puis tâches ordinaires.', immediateActions: ['regrouper les incidents', 'bloquer les opérations risquées', 'traiter un incident prioritaire à la fois'], preserve: ['CORE', 'protections permanentes', 'journaux minimisés'], fallback: 'Mode sûr dégradé avec incidents restants mis en attente.', userNotice: 'Plusieurs incidents sont actifs ; ils sont traités séquentiellement par priorité.', recoveryCondition: 'Chaque incident prioritaire est clos ou placé dans un état sûr.', requiresUserDecision: false },
] as const;

export function resolveOrionExceptionalCase(
  id: OrionExceptionalCaseId
): OrionExceptionalCasePolicy | null {
  return ORION_EXCEPTIONAL_CASE_POLICIES.find((policy) => policy.id === id) ?? null;
}

export interface OrionArchitectureContractValidation {
  readonly valid: boolean;
  readonly errors: readonly string[];
  readonly counts: {
    readonly roles: number;
    readonly families: number;
    readonly functionalGroupings: number;
    readonly dataEntities: number;
    readonly familySubdomains: number;
    readonly governanceContracts: number;
  readonly scenarios: number;
  readonly exceptionalCases: number;
  };
}

export function validateOrionArchitectureContracts(): OrionArchitectureContractValidation {
  const errors: string[] = [];
  const roleIds = new Set(ORION_ROLE_CONTRACTS.map((role) => role.id));
  const entityIds = new Set(ORION_DATA_ENTITY_CATALOG.map((entity) => entity.id));
  if (ORION_ROLE_CONTRACTS.length !== 11 || roleIds.size !== 11) errors.push('ROLE_CONTRACT_COUNT_OR_ID_COLLISION');
  if (ORION_FAMILY_CONTRACTS.length !== 8 || ORION_FAMILY_CONTRACTS.some((family) => family.domainIds.length !== 4)) {
    errors.push('FAMILY_CONTRACT_COUNT_OR_DOMAIN_DISTRIBUTION_ERROR');
  }
  if (ORION_FUNCTIONAL_GROUPING_CONTRACTS.length !== 11 ||
      new Set(ORION_FUNCTIONAL_GROUPING_CONTRACTS.map((grouping) => grouping.id)).size !== 11) {
    errors.push('FUNCTIONAL_GROUPING_CONTRACT_COUNT_OR_ID_COLLISION');
  }
  if (OFFICIAL_INTERNAL_ROLES.length !== 11 || OFFICIAL_INTERNAL_ROLES.some((role) => !roleIds.has(role.id as OrionInternalRoleId))) {
    errors.push('ROLE_REGISTRY_CONTRACT_MISMATCH');
  }
  if (ORION_DATA_ENTITY_CATALOG.length !== 35 || entityIds.size !== 35) errors.push('DATA_ENTITY_COUNT_OR_ID_COLLISION');
  if (ORION_FAMILY_SUBDOMAIN_INDEX.length !== 32) errors.push('FAMILY_SUBDOMAIN_COUNT_MISMATCH');
  for (const family of OFFICIAL_FUNCTIONAL_FAMILIES) {
    if (ORION_FAMILY_SUBDOMAIN_INDEX.filter((entry) => entry.familyId === family.id).length !== 4) {
      errors.push(`FAMILY_SUBDOMAIN_DISTRIBUTION_ERROR:${family.id}`);
    }
  }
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
  if (ORION_SCENARIO_CONTRACTS.length !== 10) errors.push('SCENARIO_CONTRACT_COUNT_MISMATCH');
  if (ORION_EXCEPTIONAL_CASE_POLICIES.length !== 12) errors.push('EXCEPTION_POLICY_COUNT_MISMATCH');
  if (new Set(ORION_SCENARIO_CONTRACTS.map((scenario) => scenario.id)).size !== 10) errors.push('SCENARIO_ID_COLLISION');
  if (new Set(ORION_EXCEPTIONAL_CASE_POLICIES.map((policy) => policy.id)).size !== 12) errors.push('EXCEPTION_POLICY_ID_COLLISION');
  return {
    valid: errors.length === 0,
    errors,
    counts: {
      roles: ORION_ROLE_CONTRACTS.length,
      families: ORION_FAMILY_CONTRACTS.length,
      functionalGroupings: ORION_FUNCTIONAL_GROUPING_CONTRACTS.length,
      dataEntities: ORION_DATA_ENTITY_CATALOG.length,
      familySubdomains: ORION_FAMILY_SUBDOMAIN_INDEX.length,
      governanceContracts: ORION_ARCHITECTURE_GOVERNANCE_CONTRACTS.length,
      scenarios: ORION_SCENARIO_CONTRACTS.length,
      exceptionalCases: ORION_EXCEPTIONAL_CASE_POLICIES.length,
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
  if (context.purpose === 'llm' && context.callerRole !== 'core' && context.callerRole !== 'engine') {
    return { allowed: false, reason: 'LLM_CALLER_ROLE_FORBIDDEN' };
  }
  if (context.purpose === 'external_search' && context.callerRole !== 'core' && context.callerRole !== 'adapter') {
    return { allowed: false, reason: 'EXTERNAL_SEARCH_CALLER_ROLE_FORBIDDEN' };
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
      !context.explicitConsent) {
    return { allowed: false, reason: 'EXPLICIT_CONSENT_REQUIRED' };
  }
  const roleContract = getOrionRoleContract(context.callerRole);
  if (context.purpose === 'read' && context.callerRole !== 'core' &&
      context.callerRole !== entity.ownerRole &&
      !roleContract?.readableData.includes(entity.id)) {
    return { allowed: false, reason: 'ROLE_READ_SCOPE_FORBIDDEN' };
  }
  if (context.purpose === 'write' && context.callerRole === 'supervisor') {
    return { allowed: false, reason: 'SUPERVISOR_READ_ONLY' };
  }
  if (context.purpose === 'write' && context.callerRole !== 'core' && context.callerRole !== entity.ownerRole) {
    return { allowed: false, reason: 'DATA_OWNER_ROLE_REQUIRED' };
  }
  return { allowed: true };
}
