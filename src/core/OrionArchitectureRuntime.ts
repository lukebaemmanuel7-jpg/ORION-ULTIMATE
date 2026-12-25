import { ORION_MAIN_DOMAIN_DEFINITIONS, type OrionMainDomainImplementationStatus } from './OrionMainDomainCatalog';
import {
  OFFICIAL_FUNCTIONAL_FAMILIES,
  OFFICIAL_FUNCTIONAL_GROUPINGS,
  OFFICIAL_LIFECYCLE_STATES,
  type OrionComponentLifecycleState,
} from './OrionArchitectureRegistry';
import { MEMORY_SPACE_POLICIES, type OrionMemorySpaceId } from './OrionMemorySpaces';
import { ORION_FUNCTIONAL_GROUPING_CONTRACTS } from './OrionArchitectureContracts';
import type { OrionSpecializedDomainDescriptor, OrionSpecializedDomainId } from './OrionSpecializedDomains';

export type OrionMainDomainExecutionStatus =
  | 'SPECIFICATION_ONLY'
  | 'ROUTE_PREPARED'
  | 'EXECUTOR_CONNECTED'
  | 'EXECUTED'
  | 'VERIFIED';

export interface OrionMainDomainRuntimeContract {
  readonly id: string;
  readonly ordinal: number;
  readonly familyId: number;
  readonly familyName: string;
  readonly name: string;
  readonly mission: string;
  readonly responsibilities: readonly string[];
  readonly capabilities: readonly string[];
  readonly owner: string;
  readonly catalogImplementationStatus: OrionMainDomainImplementationStatus;
  readonly sourceDefinitionStatus: 'CATALOG_V1_DESIGN';
  readonly activationPolicy: 'CORE_ALWAYS_AVAILABLE' | 'ON_DEMAND' | 'CONSENT_REQUIRED';
  readonly executionMode:
    | 'LINGUISTIC'
    | 'DETERMINISTIC'
    | 'HYBRID'
    | 'DOCUMENT_PIPELINE'
    | 'EXTERNAL_ADAPTER'
    | 'SENSOR_GATED';
  readonly inputContract: readonly string[];
  readonly outputContract: readonly string[];
  readonly dependencies: readonly string[];
  readonly permissions: readonly string[];
  readonly forbiddenActions: readonly string[];
  readonly memoryPolicy: string;
  readonly riskClass: string;
  readonly lifecycleInitialState: OrionComponentLifecycleState;
  readonly lifecycleOnCompletion: 'PRET' | 'SUSPENDU' | 'ARRETE';
  readonly failurePolicy: string;
  readonly acceptanceCriteria: readonly string[];
  readonly executorId: string;
  readonly executionStatus: OrionMainDomainExecutionStatus;
  readonly validationStatus: 'PENDING_USER_REVIEW';
}

const FAMILY_OWNERS: Readonly<Record<number, string>> = {
  1: 'OrionCore / OrionMasterAgent / OrionScienceEngine',
  2: 'ChatView / VoiceView / useOrionVoice',
  3: 'OrionTaskManager / TasksView / MasterAgentView',
  4: 'OrionUnifiedSearchEngine / OrionRagIndex / OrionDocumentParser',
  5: 'Termux Widget / equipment_hardware / software_dev',
  6: 'WorkbenchView / MeetingView / software_dev',
  7: 'sport_performance / agriculture_food / energy',
  8: 'business_entrepreneurship / economic_decision / risk_continuity / OrionDataBackup',
};

const DOMAIN_EXECUTION_MODES: Readonly<Record<number, OrionMainDomainRuntimeContract['executionMode']>> = {
  1: 'LINGUISTIC', 2: 'HYBRID', 3: 'DETERMINISTIC', 4: 'HYBRID',
  5: 'LINGUISTIC', 6: 'SENSOR_GATED', 7: 'SENSOR_GATED', 8: 'HYBRID',
  9: 'DETERMINISTIC', 10: 'DETERMINISTIC', 11: 'HYBRID', 12: 'HYBRID',
  13: 'DOCUMENT_PIPELINE', 14: 'HYBRID', 15: 'DOCUMENT_PIPELINE', 16: 'DOCUMENT_PIPELINE',
  17: 'HYBRID', 18: 'EXTERNAL_ADAPTER', 19: 'EXTERNAL_ADAPTER', 20: 'SENSOR_GATED',
  21: 'LINGUISTIC', 22: 'HYBRID', 23: 'DETERMINISTIC', 24: 'EXTERNAL_ADAPTER',
  25: 'HYBRID', 26: 'EXTERNAL_ADAPTER', 27: 'EXTERNAL_ADAPTER', 28: 'HYBRID',
  29: 'DETERMINISTIC', 30: 'HYBRID', 31: 'DETERMINISTIC', 32: 'DETERMINISTIC',
};

const DOMAIN_RISK_CLASSES: Readonly<Record<number, string>> = {
  1: 'analyse', 2: 'analyse', 3: 'analyse', 4: 'analyse',
  5: 'production', 6: 'operation_appareil', 7: 'operation_appareil', 8: 'analyse',
  9: 'modification_interne', 10: 'modification_interne', 11: 'modification_interne', 12: 'modification_interne',
  13: 'consultation', 14: 'analyse', 15: 'modification_interne', 16: 'modification_interne',
  17: 'modification_interne', 18: 'operation_appareil', 19: 'communication_externe', 20: 'operation_appareil',
  21: 'production', 22: 'production', 23: 'analyse', 24: 'operation_appareil',
  25: 'analyse', 26: 'consultation', 27: 'operation_appareil', 28: 'analyse',
  29: 'analyse', 30: 'production', 31: 'modification_interne', 32: 'modification_interne',
};

const DOMAIN_FAILURE_POLICY =
  'Isoler l’échec, conserver les entrées et preuves, ne pas annoncer de résultat non produit, retourner le contrôle à CORE et libérer les ressources temporaires.';

const DOMAIN_ACCEPTANCE_CRITERIA = [
  'Entrées validées selon le contrat du domaine.',
  'Permissions et consentements vérifiés avant toute action protégée.',
  'Sorties conformes au schéma et accompagnées de leur provenance.',
  'Aucune écriture durable sans autorisation applicable.',
  'Échec isolé et état du composant restitué à CORE.',
  'Aucun statut EXECUTED ou VERIFIED sans preuve d’exécution correspondante.',
] as const;

export const ORION_MAIN_DOMAIN_RUNTIME_CONTRACTS: readonly OrionMainDomainRuntimeContract[] =
  ORION_MAIN_DOMAIN_DEFINITIONS.map((domain) => ({
    id: domain.id,
    ordinal: domain.ordinal,
    familyId: domain.familyId,
    familyName: domain.familyName,
    name: domain.name,
    mission: domain.mission,
    responsibilities: [...domain.responsibilities],
    capabilities: [...domain.capabilities],
    owner: FAMILY_OWNERS[domain.familyId] ?? 'CORE',
    catalogImplementationStatus: domain.implementationStatus,
    sourceDefinitionStatus: 'CATALOG_V1_DESIGN',
    activationPolicy: domain.activation,
    executionMode: DOMAIN_EXECUTION_MODES[domain.ordinal] ?? 'HYBRID',
    inputContract: [...domain.inputs],
    outputContract: [...domain.outputs],
    dependencies: [...domain.dependencies],
    permissions: [...domain.permissions],
    forbiddenActions: [...domain.forbiddenActions],
    memoryPolicy: domain.memoryPolicy,
    riskClass: DOMAIN_RISK_CLASSES[domain.ordinal] ?? 'analyse',
    lifecycleInitialState: 'DISPONIBLE',
    lifecycleOnCompletion: domain.activation === 'CORE_ALWAYS_AVAILABLE' ? 'PRET' :
      domain.activation === 'CONSENT_REQUIRED' ? 'SUSPENDU' : 'ARRETE',
    failurePolicy: DOMAIN_FAILURE_POLICY,
    acceptanceCriteria: [
      ...DOMAIN_ACCEPTANCE_CRITERIA,
      'Capacités spécifiques à couvrir : ' + domain.capabilities.join(' ; '),
    ],
    executorId: 'orion-main-domain:' + domain.id,
    executionStatus: 'ROUTE_PREPARED',
    validationStatus: 'PENDING_USER_REVIEW',
  }));

export const ORION_GROUPING_DOMAIN_MAP: Readonly<Record<number, readonly string[]>> = {
  1: ['main-domain-13', 'main-domain-14', 'main-domain-15', 'main-domain-16'],
  2: ['main-domain-13', 'main-domain-14', 'main-domain-15'],
  3: ['main-domain-18', 'main-domain-19', 'main-domain-20', 'main-domain-32'],
  4: ['main-domain-17', 'main-domain-18', 'main-domain-19', 'main-domain-20'],
  5: ['main-domain-03', 'main-domain-28', 'main-domain-29', 'main-domain-30', 'main-domain-31'],
  6: ['main-domain-05', 'main-domain-06', 'main-domain-07', 'main-domain-08', 'main-domain-11', 'main-domain-12'],
  7: ['main-domain-09', 'main-domain-10', 'main-domain-11', 'main-domain-12'],
  8: ['main-domain-25', 'main-domain-28'],
  9: ['main-domain-21', 'main-domain-22', 'main-domain-23', 'main-domain-24'],
  10: ['main-domain-26', 'main-domain-27', 'main-domain-28'],
  11: ['main-domain-01', 'main-domain-02', 'main-domain-04', 'main-domain-10', 'main-domain-11', 'main-domain-12', 'main-domain-16', 'main-domain-32'],
};

export interface OrionGroupingRuntimeContract {
  readonly id: number;
  readonly name: string;
  readonly primaryOwner: string;
  readonly purpose: string;
  readonly responsibilities: readonly string[];
  readonly inputs: readonly string[];
  readonly outputs: readonly string[];
  readonly constraints: readonly string[];
  readonly implementationStatus: 'CONTRACT_DEFINED';
  readonly domainIds: readonly string[];
  readonly coordinationRule: string;
  readonly lifecyclePolicy: 'AVAILABLE_ON_DEMAND';
  readonly validationStatus: 'PENDING_USER_REVIEW';
}

export const ORION_GROUPING_RUNTIME_CONTRACTS: readonly OrionGroupingRuntimeContract[] =
  ORION_FUNCTIONAL_GROUPING_CONTRACTS.map((grouping) => ({
    id: grouping.id,
    name: grouping.name,
    primaryOwner: grouping.primaryOwner,
    purpose: grouping.purpose,
    responsibilities: [...grouping.responsibilities],
    inputs: [...grouping.inputs],
    outputs: [...grouping.outputs],
    constraints: [...grouping.constraints],
    implementationStatus: grouping.implementationStatus,
    domainIds: [...(ORION_GROUPING_DOMAIN_MAP[grouping.id] ?? [])],
    coordinationRule: 'Le regroupement prépare et coordonne les contributions; CORE conserve le routage, les permissions, l’arbitrage et la validation finale.',
    lifecyclePolicy: 'AVAILABLE_ON_DEMAND',
    validationStatus: 'PENDING_USER_REVIEW',
  }));

export interface OrionSpecializedDomainRuntimeContract {
  readonly id: OrionSpecializedDomainId;
  readonly name: string;
  readonly activationPolicy: 'ON_DEMAND';
  readonly initialLifecycleState: 'PRET';
  readonly initialExecutionState: 'IDLE';
  readonly postExecutionState: 'IDLE';
  readonly deterministicHandlerPresent: true;
  readonly deepAnalysisMayUseQwen: boolean;
  readonly permissions: readonly string[];
  readonly residentInApplicationBundle: true;
  readonly physicalUnloadVerified: false;
  readonly executionEvidence: 'IMPLEMENTATION_PRESENT_NOT_REVALIDATED_IN_THIS_CHANGE';
}

export function buildOrionSpecializedDomainRuntimeContracts(
  domains: readonly OrionSpecializedDomainDescriptor[]
): OrionSpecializedDomainRuntimeContract[] {
  return domains.map((domain) => ({
    id: domain.id,
    name: domain.name,
    activationPolicy: 'ON_DEMAND',
    initialLifecycleState: 'PRET',
    initialExecutionState: 'IDLE',
    postExecutionState: 'IDLE',
    deterministicHandlerPresent: true,
    deepAnalysisMayUseQwen: domain.requiresQwenForDeepAnalysis,
    permissions: [...domain.permissions],
    residentInApplicationBundle: true,
    physicalUnloadVerified: false,
    executionEvidence: 'IMPLEMENTATION_PRESENT_NOT_REVALIDATED_IN_THIS_CHANGE',
  }));
}

export interface OrionMemorySpaceRuntimeContract {
  readonly id: OrionMemorySpaceId;
  readonly label: string;
  readonly backingStore: string;
  readonly currentIntegration: 'SEPARATE_BACKEND' | 'CORE_LOCAL_BUFFER' | 'DEDICATED_MANAGER';
  readonly llmAccess: 'AUTHORIZED_CONTEXT_ONLY' | 'NEVER_AUTO_INJECT';
  readonly externalSearchAccess: 'DENIED' | 'POLICY_CONTROLLED';
  readonly consentRequired: boolean;
  readonly explicitUnlockRequired: boolean;
  readonly persistenceEvidence: 'EXISTS' | 'BOUNDED_VOLATILE' | 'NOT_PROVEN_HERE';
  readonly harmonizationStatus: 'PARTIAL';
  readonly notes: string;
}

const MEMORY_RUNTIME_DETAILS: Readonly<Record<OrionMemorySpaceId, Omit<OrionMemorySpaceRuntimeContract, 'id' | 'label' | 'backingStore' | 'consentRequired' | 'explicitUnlockRequired'>>> = {
  personal: {
    currentIntegration: 'SEPARATE_BACKEND',
    llmAccess: 'AUTHORIZED_CONTEXT_ONLY',
    externalSearchAccess: 'DENIED',
    persistenceEvidence: 'EXISTS',
    harmonizationStatus: 'PARTIAL',
    notes: 'Stockée par OrionIntelligentMemory; l’injection dépend du réglage de mémoire personnelle et du contexte autorisé.',
  },
  operational: {
    currentIntegration: 'SEPARATE_BACKEND',
    llmAccess: 'AUTHORIZED_CONTEXT_ONLY',
    externalSearchAccess: 'DENIED',
    persistenceEvidence: 'EXISTS',
    harmonizationStatus: 'PARTIAL',
    notes: 'Portée mission dans OrionIntelligentMemory; doit rester séparée de la mémoire personnelle.',
  },
  experiential: {
    currentIntegration: 'DEDICATED_MANAGER',
    llmAccess: 'NEVER_AUTO_INJECT',
    externalSearchAccess: 'DENIED',
    persistenceEvidence: 'EXISTS',
    harmonizationStatus: 'PARTIAL',
    notes: 'Gérée par OrionMemorySpacesManager et hydratée/persistée par les fonctions de stockage de l’application.',
  },
  knowledge: {
    currentIntegration: 'SEPARATE_BACKEND',
    llmAccess: 'AUTHORIZED_CONTEXT_ONLY',
    externalSearchAccess: 'DENIED',
    persistenceEvidence: 'EXISTS',
    harmonizationStatus: 'PARTIAL',
    notes: 'Documents et passages via OrionRagIndex / stockage local; les résultats externes ne deviennent pas durablement des connaissances sans autorisation.',
  },
  system: {
    currentIntegration: 'CORE_LOCAL_BUFFER',
    llmAccess: 'NEVER_AUTO_INJECT',
    externalSearchAccess: 'DENIED',
    persistenceEvidence: 'BOUNDED_VOLATILE',
    harmonizationStatus: 'PARTIAL',
    notes: 'Journal CORE borné; conserver les métadonnées techniques sans texte personnel.',
  },
  private_vault: {
    currentIntegration: 'DEDICATED_MANAGER',
    llmAccess: 'NEVER_AUTO_INJECT',
    externalSearchAccess: 'DENIED',
    persistenceEvidence: 'NOT_PROVEN_HERE',
    harmonizationStatus: 'PARTIAL',
    notes: 'Stockage volatil en mémoire vive, non chiffré au repos et non persistant ici ; export/restauration désactivés jusqu’à validation d’un adaptateur de chiffrement authentifié.',
  },
};

export const ORION_MEMORY_RUNTIME_CONTRACTS: readonly OrionMemorySpaceRuntimeContract[] =
  Object.values(MEMORY_SPACE_POLICIES).map((policy) => ({
    id: policy.id,
    label: policy.label,
    backingStore: policy.backingStore,
    consentRequired: policy.requiresUserConsent,
    explicitUnlockRequired: policy.requiresExplicitUnlock,
    ...MEMORY_RUNTIME_DETAILS[policy.id],
  }));

export interface OrionConnectionIntegrationExpectation {
  readonly id: string;
  readonly source: string;
  readonly destination: string;
  readonly currentStatus: 'CONNECTED' | 'DEGRADED' | 'PREPARED' | 'PARTIAL';
  readonly verifiedScope: string;
  readonly missingWork: string;
}

export const ORION_CONNECTION_INTEGRATION_EXPECTATIONS: readonly OrionConnectionIntegrationExpectation[] = [
  { id: 'core-to-families', source: 'CORE', destination: '8 familles', currentStatus: 'CONNECTED', verifiedScope: 'Registre des familles et overview CORE.', missingWork: 'Raccordement des missions de famille à tous les domaines et services.' },
  { id: 'core-to-domains', source: 'CORE', destination: '32 domaines principaux + 10 spécialisés', currentStatus: 'DEGRADED', verifiedScope: 'Dix handlers spécialisés et catalogue de conception des 32 domaines.', missingWork: 'Enregistrement runtime des 32 contrats, routeur métier et 32 exécuteurs vérifiables.' },
  { id: 'core-to-groups', source: 'CORE', destination: '12 groupes transversaux', currentStatus: 'CONNECTED', verifiedScope: 'Gestionnaire des 12 groupes et classes A/B/C.', missingWork: 'Raccordement explicite des dépendances de chaque groupe aux domaines et capacités.' },
  { id: 'domains-to-groups', source: 'Domaines', destination: 'Groupes transversaux', currentStatus: 'PARTIAL', verifiedScope: 'Invocation spécialisée active temporairement le groupe 9.', missingWork: 'Définir les groupes requis par domaine au lieu d’un groupe 9 fixe pour tous.' },
  { id: 'domains-to-domains', source: 'Domaines', destination: 'Domaines', currentStatus: 'PARTIAL', verifiedScope: 'Pipeline DAG séquentiel des domaines spécialisés.', missingWork: 'Étendre les contrats de pipeline aux domaines principaux après création de leurs exécuteurs.' },
  { id: 'domains-to-tools', source: 'Domaines', destination: 'Outils et recherche', currentStatus: 'PARTIAL', verifiedScope: 'Outils déterministes, RAG local et recherche externe soumise à préférence.', missingWork: 'Contrats de capacités/outils par domaine et preuves de disponibilité réelles.' },
  { id: 'domains-to-engines', source: 'Domaines', destination: 'Thoth et Qwen', currentStatus: 'PARTIAL', verifiedScope: 'Thoth déterministe et passerelle modèle facultative.', missingWork: 'Politique moteur par domaine, capacité de repli et preuves par invocation.' },
  { id: 'engines-to-adapters', source: 'Moteurs', destination: 'Adaptateurs llama.cpp / Termux', currentStatus: 'PARTIAL', verifiedScope: 'Adaptateur HTTP loopback OpenAI-compatible vers le bridge local.', missingWork: 'Supervision du processus llama-server, sélection réelle du modèle et statut de disponibilité détaillé.' },
  { id: 'memory-to-core', source: 'Six mémoires', destination: 'CORE', currentStatus: 'PARTIAL', verifiedScope: 'Six politiques et six espaces reliés à la façade; lectures/écritures personnelles et opérationnelles et spécialiste mémoire routés par CORE avec consentement explicite.', missingWork: 'Prouver la migration/intégrité mémoire V3, intégrer le chiffrement authentifié et la gestion des clés par plateforme, puis valider sauvegarde/restauration du coffre.' },
  { id: 'ui-to-core', source: 'Interface officielle', destination: 'CORE', currentStatus: 'CONNECTED', verifiedScope: 'App React construit le CORE; le tableau d’architecture expose les familles, domaines, groupes, mémoires, états de cycle de vie et observations de connexion.', missingWork: 'Approfondir la finition visuelle officielle, les interactions détaillées et les commandes d’administration autorisées.' },
  { id: 'security-to-operations', source: 'Sécurité', destination: 'Opérations protégées', currentStatus: 'PARTIAL', verifiedScope: 'Contrats de données, permissions, sauvegarde et règles de capteurs.', missingWork: 'Appliquer les décisions d’accès à tous les points d’entrée et actions externes.' },
  { id: 'resource-guard-to-components', source: 'Garde-fou ressources', destination: 'Composants', currentStatus: 'PARTIAL', verifiedScope: 'Évaluation ressources et suspension/réactivation de groupes non vitaux.', missingWork: 'Brancher le cycle de vie global sur tous les domaines, mémoires, adaptateurs et vues.' },
];

export interface OrionQwenLlamaRuntimeContract {
  readonly identity: 'QWEN_IS_LANGUAGE_ENGINE_NOT_ORION_IDENTITY';
  readonly runtime: 'TERMUX_BRIDGE_PROXYING_TO_EXTERNAL_LLAMA_CPP_SERVER';
  readonly transport: 'HTTP_LOOPBACK_ONLY';
  readonly bridgeEndpoint: 'http://127.0.0.1:8080';
  readonly llamaServerEndpoint: 'http://127.0.0.1:8081';
  readonly bridgeHealthEndpoint: '/health';
  readonly bridgeStatusEndpoint: '/v1/status';
  readonly bridgeGenerationEndpoint: '/v1/chat/completions';
  readonly llamaServerHealthProbes: readonly ['/health', '/v1/models'];
  readonly llamaServerGenerationEndpoint: '/v1/chat/completions';
  readonly apiCompatibility: 'OPENAI_COMPATIBLE';
  readonly auth: 'BEARER_TOKEN_TO_TERMUX_BRIDGE';
  readonly webAdapterTimeoutMs: 65000;
  readonly bridgeUpstreamTimeoutSeconds: 60;
  readonly fallback: 'CORE_NATIVE_AND_DETERMINISTIC_SERVICES';
  readonly serverProcessManagedByWebBundle: false;
  readonly serverProcessManagedByBridge: false;
  readonly modelFilesBundledInRepository: false;
  readonly integrationStatus: 'BRIDGE_ADAPTER_PRESENT_LLAMA_RUNTIME_EXTERNAL';
  readonly requirements: readonly string[];
}

export const ORION_QWEN_LLAMA_RUNTIME_CONTRACT: OrionQwenLlamaRuntimeContract = {
  identity: 'QWEN_IS_LANGUAGE_ENGINE_NOT_ORION_IDENTITY',
  runtime: 'TERMUX_BRIDGE_PROXYING_TO_EXTERNAL_LLAMA_CPP_SERVER',
  transport: 'HTTP_LOOPBACK_ONLY',
  bridgeEndpoint: 'http://127.0.0.1:8080',
  llamaServerEndpoint: 'http://127.0.0.1:8081',
  bridgeHealthEndpoint: '/health',
  bridgeStatusEndpoint: '/v1/status',
  bridgeGenerationEndpoint: '/v1/chat/completions',
  llamaServerHealthProbes: ['/health', '/v1/models'],
  llamaServerGenerationEndpoint: '/v1/chat/completions',
  apiCompatibility: 'OPENAI_COMPATIBLE',
  auth: 'BEARER_TOKEN_TO_TERMUX_BRIDGE',
  webAdapterTimeoutMs: 65000,
  bridgeUpstreamTimeoutSeconds: 60,
  fallback: 'CORE_NATIVE_AND_DETERMINISTIC_SERVICES',
  serverProcessManagedByWebBundle: false,
  serverProcessManagedByBridge: false,
  modelFilesBundledInRepository: false,
  integrationStatus: 'BRIDGE_ADAPTER_PRESENT_LLAMA_RUNTIME_EXTERNAL',
  requirements: [
    'OrionApiAdapter communique avec le bridge Termux sur 127.0.0.1:8080.',
    'Le bridge relaie /v1/chat/completions vers llama-server, configuré par défaut sur 127.0.0.1:8081.',
    'Le bridge sonde llama-server via /health puis /v1/models avant de déclarer modelReady.',
    'Le bridge et llama-server doivent rester liés à loopback; le jeton Bearer est destiné au bridge.',
    'Le bridge sérialise les inférences avec son verrou dédié et applique son délai amont.',
    'Le modèle GGUF et le processus llama-server sont gérés par le runtime Termux externe, pas par le bundle Web.',
    'Qwen ne reçoit que le contexte autorisé; le coffre privé est exclu.',
    'Le repli CORE reste disponible si le bridge, llama-server ou le modèle est absent.',
    'Ne pas confondre bridge joignable, llama-server joignable, modèle chargé et génération réussie.',
  ],
};

export interface OrionOfficialInterfaceContract {
  readonly shell: 'React PWA';
  readonly visualDirection: 'JARVIS_DARK_BLUE_NEON';
  readonly existingViews: readonly string[];
  readonly requiredLivePanels: readonly string[];
  readonly interactionRules: readonly string[];
  readonly architectureDashboardStatus: 'DEDICATED_DASHBOARD_PARTIAL_HEALTH_AND_CONTROL_PANELS_PENDING';
}

export const ORION_OFFICIAL_INTERFACE_CONTRACT: OrionOfficialInterfaceContract = {
  shell: 'React PWA',
  visualDirection: 'JARVIS_DARK_BLUE_NEON',
  existingViews: [
    'ACCUEIL', 'MESSAGERIE', 'ATELIER', 'REUNION', 'VOIX', 'INTELLIGENCE',
    'MEMOIRE', 'TACHES', 'MODULES', 'MASTER_AGENT', 'AGENTS', 'PROFIL',
    'VAULT', 'SYNC', 'PARAMETRES',
  ],
  requiredLivePanels: [
    'État CORE et autorité centrale',
    'Familles et 32 domaines avec statut de spécification/exécution',
    '10 domaines spécialisés et activation à la demande',
    '12 groupes transversaux et classification A/B/C',
    'Cycle de vie global et transitions réelles',
    'Six mémoires, permissions et état de verrouillage du coffre',
    '12 connexions avec preuve, statut et dépendances',
    'Qwen / llama.cpp : passerelle, serveur, modèle et santé',
    'Ressources matérielles et garde-fou',
    'Alertes, erreurs et provenance des résultats',
  ],
  interactionRules: [
    'Ne jamais simuler un statut opérationnel.',
    'Afficher séparément disponible, prêt, actif, suspendu, absent et en erreur.',
    'Toute action protégée doit afficher son autorisation requise avant exécution.',
    'Caméra et microphone OFF par défaut avec état visible pendant une session autorisée.',
    'CORE demeure le seul point de validation et de restitution.',
  ],
  architectureDashboardStatus: 'DEDICATED_DASHBOARD_PRESENT_VISUAL_REFINEMENT_PENDING',
};

export function getOrionMainDomainRuntimeContract(id: string): OrionMainDomainRuntimeContract | null {
  return ORION_MAIN_DOMAIN_RUNTIME_CONTRACTS.find((domain) => domain.id === id) ?? null;
}

export function getOrionGroupingRuntimeContract(id: number): OrionGroupingRuntimeContract | null {
  return ORION_GROUPING_RUNTIME_CONTRACTS.find((grouping) => grouping.id === id) ?? null;
}

export function validateOrionRuntimeArchitecture(specializedDomainCount = 10): {
  valid: boolean;
  familyCount: number;
  mainDomainCount: number;
  specializedDomainCount: number;
  specializedDomainCountExpected: number;
  groupingCount: number;
  lifecycleStateCount: number;
  memorySpaceCount: number;
  connectionCount: number;
  uncoveredMainDomainIds: string[];
  errors: string[];
} {
  const errors: string[] = [];
  const domainIds = new Set(ORION_MAIN_DOMAIN_RUNTIME_CONTRACTS.map((domain) => domain.id));
  const groupedIds = new Set<string>();
  for (const grouping of ORION_GROUPING_RUNTIME_CONTRACTS) {
    if (grouping.domainIds.length === 0) errors.push('GROUPING_WITHOUT_DOMAINS:' + grouping.id);
    for (const id of grouping.domainIds) {
      if (!domainIds.has(id)) errors.push('UNKNOWN_DOMAIN_IN_GROUPING:' + grouping.id + ':' + id);
      groupedIds.add(id);
    }
  }
  const uncoveredMainDomainIds = ORION_MAIN_DOMAIN_RUNTIME_CONTRACTS
    .filter((domain) => !groupedIds.has(domain.id))
    .map((domain) => domain.id);
  if (OFFICIAL_FUNCTIONAL_FAMILIES.length !== 8) errors.push('FAMILY_COUNT_MISMATCH');
  if (ORION_MAIN_DOMAIN_RUNTIME_CONTRACTS.length !== 32) errors.push('MAIN_DOMAIN_COUNT_MISMATCH');
  if (specializedDomainCount !== 10) errors.push('SPECIALIZED_DOMAIN_COUNT_MISMATCH');
  for (const family of OFFICIAL_FUNCTIONAL_FAMILIES) {
    const count = ORION_MAIN_DOMAIN_RUNTIME_CONTRACTS.filter((domain) => domain.familyId === family.id).length;
    if (count !== 4) errors.push('FAMILY_DOMAIN_DISTRIBUTION_MISMATCH:' + family.id + ':' + count);
  }
  if (new Set(ORION_MAIN_DOMAIN_RUNTIME_CONTRACTS.map((domain) => domain.id)).size !== 32) {
    errors.push('DUPLICATE_MAIN_DOMAIN_IDS');
  }
  if (OFFICIAL_FUNCTIONAL_GROUPINGS.length !== 11 || ORION_GROUPING_RUNTIME_CONTRACTS.length !== 11) errors.push('GROUPING_COUNT_MISMATCH');
  if (OFFICIAL_LIFECYCLE_STATES.length !== 14) errors.push('LIFECYCLE_STATE_COUNT_MISMATCH');
  if (ORION_MEMORY_RUNTIME_CONTRACTS.length !== 6) errors.push('MEMORY_SPACE_COUNT_MISMATCH');
  if (ORION_CONNECTION_INTEGRATION_EXPECTATIONS.length !== 12) errors.push('CONNECTION_COUNT_MISMATCH');
  if (uncoveredMainDomainIds.length > 0) errors.push('UNMAPPED_MAIN_DOMAINS:' + uncoveredMainDomainIds.join(','));
  return {
    valid: errors.length === 0,
    familyCount: OFFICIAL_FUNCTIONAL_FAMILIES.length,
    mainDomainCount: ORION_MAIN_DOMAIN_RUNTIME_CONTRACTS.length,
    specializedDomainCount,
    specializedDomainCountExpected: 10,
    groupingCount: ORION_GROUPING_RUNTIME_CONTRACTS.length,
    lifecycleStateCount: OFFICIAL_LIFECYCLE_STATES.length,
    memorySpaceCount: ORION_MEMORY_RUNTIME_CONTRACTS.length,
    connectionCount: ORION_CONNECTION_INTEGRATION_EXPECTATIONS.length,
    uncoveredMainDomainIds,
    errors,
  };
}
