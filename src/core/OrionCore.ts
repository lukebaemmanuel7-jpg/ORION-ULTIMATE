import { OrionMasterAgent, buildAgentPlan } from './OrionMasterAgent';
import { trySolveDeterministically } from './OrionScienceEngine';
import {
  OrionDomainContext,
  OrionDomainResult,
  OrionSpecializedDomainDescriptor,
  OrionSpecializedDomainEngine,
  OrionSpecializedDomainId,
} from './OrionSpecializedDomains';
import {
  OrionSensorState,
  OrionTransversalGroup,
  OrionTransversalGroupsManager,
} from './OrionTransversalGroups';
import {
  OrionMemoryAccessResult,
  OrionMemorySpacePolicy,
  OrionMemorySpaceRecord,
  type OrionMemorySpaceId,
  OrionMemorySpacesManager,
} from './OrionMemorySpaces';
import {
  EXTERNAL_RESOURCE_SLOTS,
  FIFTY_CAPABILITIES_SECTIONS,
  OFFICIAL_14_SUB_CAPABILITIES,
  OFFICIAL_FUNCTIONAL_FAMILIES,
  OFFICIAL_FUNCTIONAL_GROUPINGS,
  OFFICIAL_HISTORICAL_GAP_SHEETS,
  OFFICIAL_INTERNAL_ROLES,
  OFFICIAL_LIFECYCLE_STATES,
  OrionConnectionProbe,
  OrionConnectionRecord,
  type OrionDataSensitivity,
  OrionLifecycleRecord,
  OrionLifecycleManager,
  verifyConnectionRegistry,
} from './OrionArchitectureRegistry';
import {
  OrionResourceGuard,
  ResourceEvaluation,
  ResourceSnapshot,
} from './OrionResourceGuard';
import {
  buildOrionArchitectureManifest,
  ORION_OFFICIAL_50_CAPABILITIES,
  ORION_CAPABILITY_CONTRACTS,
  ORION_COMPARATIVE_14_SUB_CAPABILITIES,
  ORION_PHASE2_COMPARISON_CONTRACTS,
  ORION_EXCEPTIONAL_CASES,
  ORION_FUNCTIONAL_SCENARIOS,
  ORION_PROTECTION_PILLARS,
  ORION_INTERACTION_RULES,
} from './OrionMasterArchitecture';
import { OrionKiwixLibrary } from './OrionKiwixLibrary';
import { ORION_MAIN_DOMAIN_DEFINITIONS, ORION_MAIN_DOMAIN_CATALOG_SUMMARY } from './OrionMainDomainCatalog';
import {
  ORION_MAIN_DOMAIN_RUNTIME_CONTRACTS,
  ORION_GROUPING_RUNTIME_CONTRACTS,
  ORION_MEMORY_RUNTIME_CONTRACTS,
  ORION_CONNECTION_INTEGRATION_EXPECTATIONS,
  ORION_QWEN_LLAMA_RUNTIME_CONTRACT,
  ORION_OFFICIAL_INTERFACE_CONTRACT,
  buildOrionSpecializedDomainRuntimeContracts,
  getOrionMainDomainRuntimeContract,
  getOrionGroupingRuntimeContract,
  validateOrionRuntimeArchitecture,
} from './OrionArchitectureRuntime';
import {
  ORION_ROLE_CONTRACTS,
  ORION_FAMILY_CONTRACTS,
  ORION_FUNCTIONAL_GROUPING_CONTRACTS,
  ORION_DATA_ENTITY_CATALOG,
  ORION_FAMILY_SUBDOMAIN_INDEX,
  ORION_ARCHITECTURE_GOVERNANCE_CONTRACTS,
  ORION_SCENARIO_CONTRACTS,
  ORION_EXCEPTIONAL_CASE_POLICIES,
  validateOrionArchitectureContracts,
  getOrionRoleContract,
  getOrionDataEntityContract,
  getOrionFamilySubdomains,
  evaluateOrionDataAccess,
  resolveOrionExceptionalCase,
  type OrionInternalRoleId,
  type OrionExceptionalCaseId,
  type OrionExceptionalCasePolicy,
  type OrionDataEntityContract,
} from './OrionArchitectureContracts';
import { OrionMainDomainRegistry } from './OrionMainDomainRegistry';
import {
  getOrionMainDomainExecutor,
  getOrionMainDomainExecutorCoverage,
  type OrionMainDomainAuthorizer,
  type OrionMainDomainCapabilityHandlers,
  type OrionMainDomainExecutionContext,
  type OrionMainDomainExecutionResult,
} from './OrionMainDomainExecutors';
import { ORION_CAPABILITY_TRACEABILITY, getOrionCapabilityTraceabilitySummary } from './OrionCapabilityTraceability';
import { createOrionMainDomain01Handlers, createOrionMainDomain02Handlers, createOrionMainDomain03Handlers, createOrionMainDomain04Handlers, createOrionMainDomain05Handlers } from './OrionMainDomainIntelligenceHandlers';
import { createOrionMainDomain06Handlers } from './OrionMainDomainVoiceHandlers';
import { createOrionMainDomain07Handlers, type OrionVisualRuntimeAdapter } from './OrionMainDomainVisualHandlers';
import { createOrionMainDomain08Handlers } from './OrionMainDomainMultimodalHandlers';
import { createOrionMainDomain09Handlers } from './OrionMainDomainTaskHandlers';
import { createOrionMainDomain10Handlers } from './OrionMainDomainPlanningHandlers';
import { createOrionMainDomain11Handlers } from './OrionMainDomainProjectHandlers';
import { createOrionMainDomain12Handlers } from './OrionMainDomainAssistanceHandlers';
import { createOrionMainDomain13Handlers } from './OrionMainDomainResearchHandlers';
import { createOrionMainDomain14Handlers } from './OrionMainDomainScientificHandlers';
import { createOrionMainDomain15Handlers, type OrionDocumentRuntimeAdapter } from './OrionMainDomainDocumentHandlers';
import { createOrionMainDomain16Handlers } from './OrionMainDomainKnowledgeHandlers';
import { createOrionMainDomain17Handlers } from './OrionMainDomainSoftwareHandlers';
import { createOrionMainDomain18Handlers, type OrionSystemRuntimeAdapter } from './OrionMainDomainSystemHandlers';
import { createOrionMainDomain19Handlers, type OrionNetworkRuntimeAdapter } from './OrionMainDomainNetworkHandlers';
import { createOrionMainDomain20Handlers, type OrionHardwareRuntimeAdapter } from './OrionMainDomainHardwareHandlers';
import {
  createOrionMainDomain21Handlers, createOrionMainDomain22Handlers,
  createOrionMainDomain23Handlers, createOrionMainDomain24Handlers,
  createOrionMainDomain25Handlers, createOrionMainDomain26Handlers,
  createOrionMainDomain27Handlers, createOrionMainDomain28Handlers,
  createOrionMainDomain29Handlers, createOrionMainDomain30Handlers,
  createOrionMainDomain31Handlers, createOrionMainDomain32Handlers,
  type OrionMobilityRuntimeAdapter, type OrionHomeRuntimeAdapter,
  type OrionResilienceRuntimeAdapter,
} from './OrionMainDomainRemainingHandlers';
import {
  OrionAgentTaskState,
  OrionAssistantReply,
  OrionConversationTurn,
  OrionKnowledgeItem,
  OrionMasterAgentResult,
  OrionModelCandidateFit,
  OrionModelCandidateHealth,
  OrionModelGateway,
  OrionModelRequirements,
  OrionModelResult,
  OrionReplyState,
  OrionRuntimeProfile,
  OrionSearchProvider,
  OrionPersonalTask,
  OrionTaskPriority,
  OrionTaskStatus,
  OrionMemoryFact,
  OrionMemoryHit,
  OrionMemoryScope,
  OrionMemoryWriteResult,
} from './types';

function safeSerializeInput(value: unknown, maxLength: number): string {
  try {
    const ancestors: object[] = [];
    const serialized = JSON.stringify(value, function (_key, current: unknown) {
      if (typeof current === 'bigint') return current.toString();
      if (current && typeof current === 'object') {
        while (ancestors.length > 0 && ancestors[ancestors.length - 1] !== this) ancestors.pop();
        if (ancestors.includes(current)) return '[Circular]';
        ancestors.push(current);
      }
      return current;
    });
    return (serialized ?? String(value)).slice(0, maxLength);
  } catch {
    return '[Unserializable input]';
  }
}

export const ORION_IDENTITY = 'Omniscient Responsive Information & Operations Network';
export const ORION_MOTTO = 'Comprendre. Anticiper. Analyser. Agir.';

export interface OrionCoreAuditEntry {
  timestampMillis: number;
  route:
    | 'deterministic-thoth'
    | 'specialized-domain'
    | 'main-domain'
    | 'conversation-pipeline'
    | 'orchestrated-mission'
    | 'personal-task'
    | 'memory'
    | 'rejected';
  outcome: 'SUCCESS' | 'BUSY' | 'ERROR' | 'UNAVAILABLE' | 'EMPTY' | 'REJECTED';
  provider: string | null;
}

export interface OrionIntelligentMemoryPort {
  remember(params: {
    subject: string;
    predicate: string;
    value: string;
    content: string;
    source: string;
    confidence?: number;
    tags?: string[];
    scope?: OrionMemoryScope;
  }): OrionMemoryWriteResult;
  search(query: string, limit?: number, options?: { scopes?: OrionMemoryScope[] }): OrionMemoryHit[];
  conflicts(options?: { scopes?: OrionMemoryScope[] }): Array<[OrionMemoryFact, OrionMemoryFact]>;
  remove(id: string): boolean;
  clear(): void;
  snapshot(): OrionMemoryFact[];
  restore(items: OrionMemoryFact[]): void;
}

export interface OrionPersonalTaskStats {
  total: number;
  pending: number;
  inProgress: number;
  completed: number;
  cancelled: number;
  overdue: number;
}

export interface OrionPersonalTaskManagerPort {
  add(params: {
    title: string;
    notes?: string;
    priority?: OrionTaskPriority;
    dueAtMillis?: number | null;
    reminderLabel?: string | null;
  }): OrionPersonalTask;
  setStatus(id: string, status: OrionTaskStatus): OrionPersonalTask | null;
  remove(id: string): boolean;
  clear(): void;
  restore(items: OrionPersonalTask[]): void;
  snapshot(): OrionPersonalTask[];
  stats(): OrionPersonalTaskStats;
}

export interface OrionDomainPipelineStep {
  stepId: string;
  domainId: OrionSpecializedDomainId;
  dependsOn?: string[];
  input?: Record<string, unknown>;
  mapInput?: (completed: Readonly<Record<string, OrionDomainResult>>) => Record<string, unknown>;
}

export interface OrionDomainPipelineResult {
  success: boolean;
  results: Record<string, OrionDomainResult>;
  executionOrder: string[];
  failedStepId?: string;
  errorCode?: string;
}

export interface OrionSupervisionSnapshot {
  generatedAtMillis: number;
  overall: 'HEALTHY' | 'DEGRADED' | 'CRITICAL';
  connections: OrionConnectionRecord[];
  pillars: OrionPillarStatus[];
  lifecycle: OrionLifecycleRecord[];
  domains: { total: number; idle: number; active: number; error: number };
  groups: { total: number; available: number; idle: number; active: number; suspended: number };
  sensors: OrionSensorState;
  queue: { active: number; waiting: number; maxActive: 1; maxWaiting: 1 };
  audit: { entries: number; lastEventAtMillis: number | null };
  personalTasks: OrionPersonalTaskStats;
  memory: { total: number; personal: number; mission: number; conflicts: number };
  resources: ResourceEvaluation;
  modelGatewayHealth: Record<string, OrionModelCandidateHealth>;
  alerts: string[];
}

export interface OrionPillarStatus {
  id: 'security' | 'continuity' | 'privacy' | 'resilience' | 'resources' | 'governance';
  label: string;
  healthy: boolean;
  detail: string;
}

export interface OrionModelCandidate {
  id: string;
  label: string;
  gateway: OrionModelGateway;
  requirements: OrionModelRequirements;
}

export function evaluateModelCandidate(
  candidate: OrionModelCandidate,
  profile: OrionRuntimeProfile
): OrionModelCandidateFit {
  const r = candidate.requirements;
  const reasons: string[] = [];

  if (
    r.minimumAvailableRamBytes > 0 &&
    profile.availableRamBytes !== null &&
    profile.availableRamBytes < r.minimumAvailableRamBytes
  ) {
    reasons.push('RAM disponible insuffisante');
  }
  if (
    r.minimumAvailableStorageBytes > 0 &&
    profile.availableStorageBytes !== null &&
    profile.availableStorageBytes < r.minimumAvailableStorageBytes
  ) {
    reasons.push('Stockage disponible insuffisant');
  }
  if (profile.cpuCores < r.minimumCpuCores) {
    reasons.push('Nombre de cœurs CPU insuffisant');
  }
  if (r.requiredAbi && !profile.supportedAbis.includes(r.requiredAbi)) {
    reasons.push(`Architecture requise : ${r.requiredAbi}`);
  }
  if (r.requiresNetwork && !profile.networkAvailable) {
    reasons.push('Réseau requis');
  }

  const ramBonus =
    profile.availableRamBytes !== null
      ? Math.min(20, Math.floor(profile.availableRamBytes / (256 * 1024 * 1024)))
      : 0;
  const score =
    (r.localOnly ? 100 : 0) +
    (r.preferred ? 20 : 0) +
    ramBonus +
    Math.min(16, profile.cpuCores);

  return {
    candidateId: candidate.id,
    eligible: reasons.length === 0,
    score,
    reasons,
  };
}

export class OrionModelGatewayRouter implements OrionModelGateway {
  private readonly candidates: OrionModelCandidate[];
  private readonly health: Map<
    string,
    { consecutiveFailures: number; unavailableUntilMillis: number }
  > = new Map();
  private readonly failuresBeforeCooldown: number;
  private readonly cooldownMillis: number;
  private readonly runtimeProfileProvider: () => OrionRuntimeProfile | null;

  constructor(
    candidates: OrionModelCandidate[],
    options?: {
      failuresBeforeCooldown?: number;
      cooldownMillis?: number;
      runtimeProfileProvider?: () => OrionRuntimeProfile | null;
    }
  ) {
    this.candidates = [...candidates];
    this.failuresBeforeCooldown = options?.failuresBeforeCooldown ?? 2;
    this.cooldownMillis = options?.cooldownMillis ?? 30_000;
    this.runtimeProfileProvider = options?.runtimeProfileProvider ?? (() => null);

    for (const c of candidates) {
      this.health.set(c.id, { consecutiveFailures: 0, unavailableUntilMillis: 0 });
    }
  }

  async generate(request: Parameters<OrionModelGateway['generate']>[0]): Promise<OrionModelResult | null> {
    const now = Date.now();
    const profile = this.runtimeProfileProvider();

    const ordered = profile
      ? this.candidates
          .map((candidate, index) => ({
            candidate,
            fit: evaluateModelCandidate(candidate, profile),
            index,
          }))
          .filter((entry) => entry.fit.eligible)
          .sort((a, b) => b.fit.score - a.fit.score || a.index - b.index)
          .map((entry) => entry.candidate)
      : [...this.candidates];

    for (const candidate of ordered) {
      const state = this.health.get(candidate.id);
      if (!state || state.unavailableUntilMillis > now) continue;

      let result: OrionModelResult | null = null;
      try {
        result = await candidate.gateway.generate(request);
      } catch {
        result = null;
      }

      if (!result || !result.answer.trim()) {
        state.consecutiveFailures += 1;
        if (state.consecutiveFailures >= this.failuresBeforeCooldown) {
          state.unavailableUntilMillis = now + this.cooldownMillis;
          state.consecutiveFailures = 0;
        }
        continue;
      }

      state.consecutiveFailures = 0;
      state.unavailableUntilMillis = 0;
      return {
        ...result,
        provider: result.provider.trim() || candidate.id,
      };
    }

    return null;
  }

  healthSnapshot(): Record<string, OrionModelCandidateHealth> {
    const now = Date.now();
    const snapshot: Record<string, OrionModelCandidateHealth> = {};
    for (const [id, state] of this.health.entries()) {
      snapshot[id] = {
        consecutiveFailures: state.consecutiveFailures,
        coolingDown: state.unavailableUntilMillis > now,
        retryAtMillis: state.unavailableUntilMillis > now ? state.unavailableUntilMillis : null,
      };
    }
    return snapshot;
  }

  getCandidates(): OrionModelCandidate[] {
    return [...this.candidates];
  }
}

export const EXPLICIT_MEMORY_PREFIXES = [
  'mémorise que ',
  'mémorise :',
  'souviens-toi que ',
  'souviens-toi de ',
  'rappelle-toi que ',
  'retiens que ',
  'garde en mémoire que ',
  'garde en memoire que ',
  'mets en mémoire que ',
  'mets en memoire que ',
  'enregistre que ',
  'note que ',
];

export function extractExplicitMemoryText(message: string): string | null {
  const trimmed = message.trim();
  const lower = trimmed.toLowerCase();
  for (const prefix of EXPLICIT_MEMORY_PREFIXES) {
    if (lower.startsWith(prefix)) {
      const extracted = trimmed
        .slice(prefix.length)
        .trim()
        .replace(/^[:\- ]+/, '')
        .trim();
      if (extracted.length > 0) return extracted;
    }
  }
  return null;
}

function normalizeKnowledgeIdentity(item: OrionKnowledgeItem): string {
  const source = item.source?.trim() ?? '';
  if (source) {
    try {
      const url = new URL(source);
      if (url.protocol === 'http:' || url.protocol === 'https:') {
        url.hash = '';
        if (
          (url.protocol === 'http:' && url.port === '80') ||
          (url.protocol === 'https:' && url.port === '443')
        ) {
          url.port = '';
        }
        const path = url.pathname.replace(/\/+$/, '');
        return `source:${url.protocol}//${url.hostname.toLowerCase()}${url.port ? `:${url.port}` : ''}${path}${url.search}`;
      }
    } catch {
      // fall back to normalized string
    }
    return `source:${source.toLowerCase().replace(/\s+/g, ' ')}`;
  }
  const title = item.title.trim().toLowerCase().replace(/\s+/g, ' ');
  const content = item.content.trim().toLowerCase().replace(/\s+/g, ' ');
  return `content:${title}|${content}`;
}

function shouldSearchOnline(message: string): boolean {
  if (message.length < 6) return false;
  return !/^(bonjour|bonsoir|salut|merci|ok|d'accord|ça va)[.!? ]*$/i.test(message);
}

/**
 * Port of OrionCore.kt:
 * Central two-stage Master Agent conversation pipeline with bounded context and deduplicated retrieval.
 */
export class OrionCore {
  private readonly modelGateway: OrionModelGateway;
  private readonly searchMemory: (query: string, limit: number) => OrionKnowledgeItem[];
  private readonly searchLocalKnowledge: (query: string, limit: number) => OrionKnowledgeItem[];
  private readonly saveKnowledge: (item: OrionKnowledgeItem) => boolean;
  private readonly searchProvider: OrionSearchProvider;
  private readonly masterAgent: OrionMasterAgent;
  private readonly personalTaskManager: OrionPersonalTaskManagerPort | null;
  private readonly intelligentMemory: OrionIntelligentMemoryPort | null;
  private readonly externalSearchEnabled: () => boolean;
  private readonly allowRetrievedKnowledgePersistence: () => boolean;
  private readonly maxHistoryMessages = 24;
  private readonly maxCharactersPerMessage = 1600;
  private readonly maxContextCharacters = 8000;
  private readonly retrievalLimit = 5;
  private readonly maxAuditEntries = 60;
  private readonly auditLog: OrionCoreAuditEntry[] = [];
  private latestConnectionRecords: OrionConnectionRecord[] = [];
  private readonly domainsEngine = new OrionSpecializedDomainEngine();
  private readonly groupsManager = new OrionTransversalGroupsManager();
  private readonly memorySpaces = new OrionMemorySpacesManager();
  private readonly lifecycleManager = new OrionLifecycleManager();
  private readonly resourceGuard = new OrionResourceGuard();
  private readonly kiwixLibrary = new OrionKiwixLibrary();
  private readonly mainDomainRegistry: OrionMainDomainRegistry;
  private readonly mainDomainCapabilityHandlers: OrionMainDomainCapabilityHandlers;
  private readonly mainDomainAdapterReadiness: Readonly<Record<string, boolean>>;
  private readonly mainDomainAuthorizer?: OrionMainDomainAuthorizer;
  private readonly domainContextProvider: () => OrionDomainContext;
  private readonly verifyPersonalMemoryIntegrity: () => boolean;
  private activeCalls = 0;
  private waitingCalls = 0;
  private sequentialTail: Promise<void> = Promise.resolve();
  private readonly resourceSuspendedGroups = new Map<number, boolean>();

  constructor(params: {
    modelGateway: OrionModelGateway;
    searchMemory: (query: string, limit: number) => OrionKnowledgeItem[];
    searchLocalKnowledge: (query: string, limit: number) => OrionKnowledgeItem[];
    saveKnowledge: (item: OrionKnowledgeItem) => boolean;
    searchProvider: OrionSearchProvider;
    masterAgent: OrionMasterAgent;
    personalTaskManager?: OrionPersonalTaskManagerPort;
    intelligentMemory?: OrionIntelligentMemoryPort;
    externalSearchEnabled?: () => boolean;
    allowRetrievedKnowledgePersistence?: () => boolean;
    domainContextProvider?: () => OrionDomainContext;
    verifyPersonalMemoryIntegrity?: () => boolean;
    mainDomainRegistry?: OrionMainDomainRegistry;
    mainDomainCapabilityHandlers?: OrionMainDomainCapabilityHandlers;
    mainDomainAuthorizer?: OrionMainDomainAuthorizer;
    visualRuntimeAdapter?: OrionVisualRuntimeAdapter;
    systemRuntimeAdapter?: OrionSystemRuntimeAdapter;
    networkRuntimeAdapter?: OrionNetworkRuntimeAdapter;
    hardwareRuntimeAdapter?: OrionHardwareRuntimeAdapter;
    mobilityRuntimeAdapter?: OrionMobilityRuntimeAdapter;
    homeRuntimeAdapter?: OrionHomeRuntimeAdapter;
    resilienceRuntimeAdapter?: OrionResilienceRuntimeAdapter;
    documentRuntimeAdapter?: OrionDocumentRuntimeAdapter;
  }) {
    this.modelGateway = params.modelGateway;
    this.searchMemory = (query, limit) => {
      // Unscoped legacy adapters cannot prove consent or memory-space provenance.
      if (!this.intelligentMemory) return [];
      const personalMemoryEnabled = this.isPersonalMemoryAccessAllowed();
      const personal = this.memorySpaces.searchSpace('personal', query, 'core', {
        personalMemoryEnabled,
        limit,
      });
      const operational = this.memorySpaces.searchSpace('operational', query, 'core', { limit });
      return [...personal, ...operational].slice(0, limit);
    };
    this.searchLocalKnowledge = (query, limit) =>
      this.memorySpaces.searchSpace('knowledge', query, 'core', { limit });
    this.saveKnowledge = params.saveKnowledge;
    this.searchProvider = params.searchProvider;
    this.masterAgent = params.masterAgent;
    this.mainDomainRegistry = params.mainDomainRegistry ?? new OrionMainDomainRegistry();
    this.mainDomainAdapterReadiness = {
      'main-domain-07': Boolean(params.visualRuntimeAdapter),
      'main-domain-15': Boolean(params.documentRuntimeAdapter),
      'main-domain-18': Boolean(params.systemRuntimeAdapter),
      'main-domain-19': Boolean(params.networkRuntimeAdapter),
      'main-domain-20': Boolean(params.hardwareRuntimeAdapter),
      'main-domain-26': Boolean(params.mobilityRuntimeAdapter),
      'main-domain-27': Boolean(params.homeRuntimeAdapter),
      'main-domain-32': Boolean(params.resilienceRuntimeAdapter),
    };
    this.mainDomainCapabilityHandlers = {
      ...createOrionMainDomain01Handlers(this.modelGateway),
      ...createOrionMainDomain02Handlers(this.modelGateway),
      ...createOrionMainDomain03Handlers(this.modelGateway),
      ...createOrionMainDomain04Handlers(this.modelGateway),
      ...createOrionMainDomain05Handlers(this.modelGateway),
      ...createOrionMainDomain06Handlers({
        microphoneAuthorized: () => this.groupsManager.getSensors().microphone,
        perceptionGroupActive: () => this.groupsManager.listGroups().find((group) => group.id === 7)?.state === 'ACTIVE',
        onMicrophoneState: (active) => {
          if (!active) this.groupsManager.setSensor('microphone', false, false);
        },
      }),
      ...createOrionMainDomain07Handlers(params.visualRuntimeAdapter),
      ...createOrionMainDomain08Handlers(this.modelGateway),
      ...createOrionMainDomain10Handlers(),
      ...createOrionMainDomain11Handlers(this.modelGateway),
      ...createOrionMainDomain12Handlers(this.modelGateway),
      ...createOrionMainDomain14Handlers(this.modelGateway, {
        searchProvider: this.searchProvider,
        externalSearchEnabled: () => this.externalSearchEnabled(),
      }),
      ...createOrionMainDomain15Handlers(params.documentRuntimeAdapter),
      ...createOrionMainDomain17Handlers(this.modelGateway),
      ...createOrionMainDomain18Handlers(params.systemRuntimeAdapter),
      ...createOrionMainDomain19Handlers(params.networkRuntimeAdapter),
      ...createOrionMainDomain20Handlers(params.hardwareRuntimeAdapter, () => this.groupsManager.getSensors()),
      ...createOrionMainDomain21Handlers(this.modelGateway),
      ...createOrionMainDomain22Handlers(this.modelGateway),
      ...createOrionMainDomain23Handlers(this.modelGateway),
      ...createOrionMainDomain24Handlers(this.modelGateway),
      ...createOrionMainDomain25Handlers(this.modelGateway),
      ...createOrionMainDomain26Handlers(params.mobilityRuntimeAdapter),
      ...createOrionMainDomain27Handlers(params.homeRuntimeAdapter, this.modelGateway),
      ...createOrionMainDomain28Handlers(this.modelGateway),
      ...createOrionMainDomain29Handlers(this.modelGateway),
      ...createOrionMainDomain30Handlers(this.modelGateway),
      ...createOrionMainDomain31Handlers(),
      ...createOrionMainDomain32Handlers(params.resilienceRuntimeAdapter),
      ...createOrionMainDomain16Handlers({
        searchLocal: (query, limit) => this.searchLocalKnowledge(query, limit),
        searchProvider: this.searchProvider,
        externalSearchEnabled: () => this.externalSearchEnabled(),
      }),
      ...createOrionMainDomain13Handlers({
        searchProvider: this.searchProvider,
        searchLocal: (query, limit) => this.searchLocalKnowledge(query, limit),
        externalSearchEnabled: () => this.externalSearchEnabled(),
      }),
      ...createOrionMainDomain09Handlers({
        list: () => this.getPersonalTasks(),
        stats: () => this.getPersonalTaskStats(),
        add: (input) => this.addPersonalTask(input),
        setStatus: (id, status) => this.setPersonalTaskStatus(id, status),
      }),
      ...(params.mainDomainCapabilityHandlers ?? {}),
    };
    // CORE authorizes only capabilities explicitly enumerated below; sensitive adapters fail closed when absent.
    const corePolicyAuthorizer: OrionMainDomainAuthorizer = ((domain, capability, input, context) => {
      if (context.requestedBy !== 'core' || !domain.capabilities.includes(capability)) return false;
      switch (domain.id) {
        case 'main-domain-01':
        case 'main-domain-02':
        case 'main-domain-03':
        case 'main-domain-04':
        case 'main-domain-05':
          return typeof input.message === 'string' || typeof input.text === 'string';
        case 'main-domain-06':
          if (capability === 'Synthèse vocale') return typeof input.text === 'string';
          if (capability === 'Contrôle de session') return input.command === 'stop' || input.command === 'abort' || input.command === 'status';
          return capability === 'Reconnaissance vocale' &&
            input.explicitUserConsent === true &&
            this.groupsManager.getSensors().microphone &&
            this.groupsManager.listGroups().find((group) => group.id === 7)?.state === 'ACTIVE';
        case 'main-domain-07':
          if (input.source === 'camera') {
            return input.explicitUserConsent === true &&
              this.groupsManager.getSensors().camera &&
              this.groupsManager.listGroups().find((group) => group.id === 7)?.state === 'ACTIVE';
          }
          return typeof input.imageDataUrl === 'string';
        case 'main-domain-08':
          return Array.isArray(input.modalities);
        case 'main-domain-09':
          if (capability === 'Liste de tâches') return input.action !== 'create' || input.explicitUserConsent === true;
          if (capability === 'Priorisation') return true;
          return input.status === undefined || input.explicitUserConsent === true;
        case 'main-domain-10':
          return true;
        case 'main-domain-11':
          return typeof input.project === 'string' || typeof input.message === 'string';
        case 'main-domain-12':
          return typeof input.request === 'string' || typeof input.message === 'string';
        case 'main-domain-13':
          return typeof input.query === 'string' &&
            (capability === 'Recherche documentaire' || this.externalSearchEnabled());
        case 'main-domain-14':
          return capability === 'Vérification dimensionnelle' ||
            typeof input.problem === 'string' || typeof input.message === 'string';
        case 'main-domain-15':
          return typeof input.content === 'string' || input.data !== undefined || Array.isArray(input.rows) ||
            Boolean(input.file && typeof input.file === 'object' && typeof (input.file as { arrayBuffer?: unknown }).arrayBuffer === 'function');
        case 'main-domain-16':
          return (typeof input.query === 'string' || Array.isArray(input.items)) &&
            (capability !== 'Veille' || this.externalSearchEnabled());
        case 'main-domain-17':
          return typeof input.source === 'string' || typeof input.request === 'string';
        case 'main-domain-18':
          return typeof input.scope === 'string' || Array.isArray(input.keys) || typeof input.operation === 'string';
        case 'main-domain-19':
          return Array.isArray(input.targets) || typeof input.target === 'string' || capability === 'Gestion des connexions';
        case 'main-domain-20':
          return true;
        case 'main-domain-21':
        case 'main-domain-22':
          if (domain.id === 'main-domain-22' && capability === 'Production média' &&
              (input.mediaType === 'audio-tone' || input.mediaType === 'video-title')) return true;
          return ['request', 'data', 'brief', 'question', 'project', 'specification', 'context', 'hypotheses', 'objective', 'source'].some((key) => typeof input[key] === 'string');
        case 'main-domain-23':
        case 'main-domain-24':
        case 'main-domain-25':
        case 'main-domain-28':
        case 'main-domain-30':
          return ['request', 'data', 'brief', 'question', 'project', 'specification', 'context', 'hypotheses', 'objective', 'source'].some((key) => typeof input[key] === 'string');
        case 'main-domain-26':
          return input.explicitUserConsent === true &&
            (typeof input.origin === 'string' || typeof input.destination === 'string');
        case 'main-domain-27':
          return typeof input.scenario === 'string' || typeof input.deviceId === 'string' || capability === 'Supervision domotique';
        case 'main-domain-29':
          return Array.isArray(input.items) || input.principal !== undefined || typeof input.data === 'string';
        case 'main-domain-31':
          return Array.isArray(input.rows) || Array.isArray(input.values);
        case 'main-domain-32':
          return true;
        default:
          return false;
      }
    });
    // A host-supplied authorizer may add restrictions, never bypass CORE's baseline policy.
    this.mainDomainAuthorizer = async (domain, capability, input, context) => {
      try {
        if (!(await corePolicyAuthorizer(domain, capability, input, context))) return false;
        return params.mainDomainAuthorizer
          ? await params.mainDomainAuthorizer(domain, capability, input, context)
          : true;
      } catch {
        return false;
      }
    };
    this.personalTaskManager = params.personalTaskManager ?? null;
    this.intelligentMemory = params.intelligentMemory ?? null;
    this.externalSearchEnabled = params.externalSearchEnabled ?? (() => true);
    // Durable knowledge caching is opt-in; retrieval alone never authorizes storage.
    this.allowRetrievedKnowledgePersistence = params.allowRetrievedKnowledgePersistence ?? (() => false);
    this.domainContextProvider = params.domainContextProvider ?? (() => ({}));
    this.verifyPersonalMemoryIntegrity = params.verifyPersonalMemoryIntegrity ?? (() => false);

    // Bind the six memory spaces to their existing stores through one permission-aware facade.
    if (this.intelligentMemory) {
      this.memorySpaces.bindBackend('personal', 'OrionIntelligentMemory:personal', {
        search: (query, limit) => this.intelligentMemory?.search(query, limit, { scopes: ['personal'] }).map((hit) => ({
          id: hit.fact.id,
          title: hit.fact.subject + ' — ' + hit.fact.predicate,
          content: hit.fact.content,
          source: hit.fact.source,
        })) ?? [],
      });
      this.memorySpaces.bindBackend('operational', 'OrionIntelligentMemory:mission', {
        search: (query, limit) => this.intelligentMemory?.search(query, limit, { scopes: ['mission'] }).map((hit) => ({
          id: hit.fact.id,
          title: hit.fact.subject + ' — ' + hit.fact.predicate,
          content: hit.fact.content,
          source: hit.fact.source,
        })) ?? [],
      });
    }
    this.memorySpaces.bindBackend('knowledge', 'OrionRagIndex/local knowledge store', {
      search: (query, limit) => params.searchLocalKnowledge(query, limit),
    });
    this.memorySpaces.bindBackend('system', 'OrionCore.auditLog', {
      search: (query, limit) => {
        const needle = query.trim().toLowerCase();
        return this.auditLog
          .filter((entry) => !needle || [entry.route, entry.outcome, entry.provider ?? ''].join(' ').toLowerCase().includes(needle))
          .slice(-limit)
          .map((entry, index) => ({
            id: 'core-audit-' + entry.timestampMillis + '-' + index,
            title: entry.route + ' — ' + entry.outcome,
            content: 'Événement technique CORE; fournisseur=' + (entry.provider ?? 'aucun'),
            source: 'OrionCore.auditLog',
            createdAtMillis: entry.timestampMillis,
          }));
      },
    });

    this.lifecycleManager.register('orion-core', 'ORION-CORE', 'core', 'ACTIF');
    this.lifecycleManager.register('core-supervisor', 'Supervision CORE', 'supervisor', 'ACTIF');
    this.lifecycleManager.register('resource-guard', 'Garde-fou global de ressources', 'supervisor', 'ACTIF');
    this.lifecycleManager.register('engine-thoth', 'Moteur scientifique Thoth', 'engine', 'PRET');
    this.lifecycleManager.register('engine-qwen', 'Passerelle Qwen / llama-server', 'adapter', 'INDISPONIBLE');
    this.lifecycleManager.register('api-adapter', 'Adaptateur API local', 'adapter', 'PRET');
    this.lifecycleManager.register('search-engine', 'Recherche unifiée', 'engine', 'PRET');
    this.lifecycleManager.register('document-pipeline', 'Analyse et indexation documentaire', 'engine', 'PRET');
    this.lifecycleManager.register('task-manager', 'Gestionnaire de tâches personnelles', 'engine', this.personalTaskManager ? 'PRET' : 'ABSENT');
    this.lifecycleManager.register('master-agent', 'Orchestrateur Master Agent', 'engine', 'PRET');
    this.lifecycleManager.register('memory-spaces', '6 espaces mémoire CORE', 'memory', 'ACTIF');
    this.lifecycleManager.register('intelligent-memory', 'Mémoire intelligente personnelle / mission', 'memory', this.intelligentMemory ? 'PRET' : 'ABSENT');
    this.lifecycleManager.register('specialized-domains', '10 domaines spécialisés', 'domain', 'PRET');
    this.lifecycleManager.register('transversal-groups', '12 groupes transversaux', 'group', 'ACTIF');
    this.lifecycleManager.register('main-domains-32', '32 exécutants principaux — capacités à raccorder', 'domain', 'DISPONIBLE');
    for (const domain of ORION_MAIN_DOMAIN_DEFINITIONS) {
      this.lifecycleManager.register(
        'main-domain-executor:' + domain.id,
        'Exécutant — ' + domain.name,
        'domain',
        'DISPONIBLE'
      );
    }
    this.lifecycleManager.register('kiwix-zim', 'Bibliothèque Kiwix / ZIM', 'adapter', 'NON_INSTALLE');
    this.lifecycleManager.register('backup-engine', 'Sauvegarde chiffrée ORIONBK1', 'adapter', 'PRET');
    for (const domain of this.domainsEngine.listDomains()) {
      this.lifecycleManager.register(`domain:${domain.id}`, domain.name, 'domain', 'PRET');
    }
    for (const group of this.groupsManager.listGroups()) {
      this.lifecycleManager.register(
        `group:${group.id}`,
        group.name,
        'group',
        group.classification === 'A' ? 'ACTIF' : group.classification === 'B' ? 'PRET' : 'SUSPENDU'
      );
    }

    // Global lifecycle coverage: catalogued components are visible without being falsely marked executable.
    for (const family of OFFICIAL_FUNCTIONAL_FAMILIES) {
      this.lifecycleManager.register(`family:${family.code}`, family.name, 'family', 'DISPONIBLE');
    }
    for (const domain of ORION_MAIN_DOMAIN_RUNTIME_CONTRACTS) {
      this.lifecycleManager.register(`main-domain:${domain.id}`, domain.name, 'domain', domain.lifecycleInitialState);
    }
    for (const grouping of ORION_GROUPING_RUNTIME_CONTRACTS) {
      this.lifecycleManager.register(`grouping:${grouping.id}`, grouping.name, 'group', 'DISPONIBLE');
    }
    for (const memory of ORION_MEMORY_RUNTIME_CONTRACTS) {
      this.lifecycleManager.register(
        `memory:${memory.id}`,
        memory.label,
        'memory',
        memory.id === 'private_vault' ? 'SUSPENDU' : memory.id === 'system' ? 'ACTIF' : 'DISPONIBLE'
      );
    }
    for (const connection of ORION_CONNECTION_INTEGRATION_EXPECTATIONS) {
      this.lifecycleManager.register(`connection:${connection.id}`, connection.id, 'adapter', 'DISPONIBLE');
    }
    this.lifecycleManager.register('ui-shell', 'Interface officielle ORION', 'ui', 'ACTIF');
  }

  private isMemoryMigrationIntegrityVerified(): boolean {
    try {
      return this.verifyPersonalMemoryIntegrity() === true;
    } catch {
      return false;
    }
  }

  private isPersonalMemoryAccessAllowed(): boolean {
    return this.domainContextProvider().personalMemoryEnabled === true &&
      this.isMemoryMigrationIntegrityVerified();
  }

  getMemoryFacts(): OrionMemoryFact[] {
    if (!this.intelligentMemory) return [];
    const personalMemoryEnabled = this.isPersonalMemoryAccessAllowed();
    return this.intelligentMemory.snapshot().filter(
      (fact) => personalMemoryEnabled || fact.scope === 'mission'
    );
  }

  getMemoryConflicts(options?: { scopes?: OrionMemoryScope[] }): Array<[OrionMemoryFact, OrionMemoryFact]> {
    if (!this.intelligentMemory) return [];
    if (this.isPersonalMemoryAccessAllowed()) return this.intelligentMemory.conflicts(options);
    const scopes = options?.scopes
      ? options.scopes.filter((scope) => scope === 'mission')
      : ['mission' as OrionMemoryScope];
    if (scopes.length === 0) return [];
    return this.intelligentMemory.conflicts({ scopes });
  }

  rememberMemory(params: {
    subject: string;
    predicate: string;
    value: string;
    content: string;
    source: string;
    confidence?: number;
    tags?: string[];
    scope?: OrionMemoryScope;
  }): OrionMemoryWriteResult | null {
    if (!this.intelligentMemory) {
      this.recordAudit('memory', 'UNAVAILABLE', 'intelligent-memory');
      return null;
    }
    const scope = params.scope === 'mission' ? 'mission' : 'personal';
    const access = this.memorySpaces.canAccess(scope === 'mission' ? 'operational' : 'personal', {
      operation: 'write',
      caller: 'core',
      personalMemoryEnabled: this.isPersonalMemoryAccessAllowed(),
    });
    if (!access.allowed) {
      this.recordAudit('memory', 'REJECTED', 'personal-memory-consent');
      return null;
    }
    try {
      const result = this.intelligentMemory.remember({ ...params, scope });
      this.recordAudit('memory', 'SUCCESS', 'intelligent-memory');
      return result;
    } catch {
      this.recordAudit('memory', 'ERROR', 'intelligent-memory');
      return null;
    }
  }

  removeMemoryFact(id: string): boolean {
    if (!this.intelligentMemory) return false;
    const removed = this.intelligentMemory.remove(id);
    this.recordAudit('memory', removed ? 'SUCCESS' : 'ERROR', 'intelligent-memory');
    return removed;
  }

  clearMemoryFacts(): void {
    if (!this.intelligentMemory) return;
    this.intelligentMemory.clear();
    this.recordAudit('memory', 'SUCCESS', 'intelligent-memory');
  }

  restoreMemoryFacts(items: OrionMemoryFact[]): OrionMemoryFact[] {
    if (!this.intelligentMemory) return [];
    const personalMemoryEnabled = this.isPersonalMemoryAccessAllowed();
    const existing = this.intelligentMemory.snapshot();
    const allowed = personalMemoryEnabled
      ? items
      : [
          ...existing.filter((fact) => fact.scope !== 'mission'),
          ...items.filter((fact) => fact.scope === 'mission'),
        ];
    this.intelligentMemory.restore(allowed);
    this.recordAudit('memory', 'SUCCESS', 'intelligent-memory');
    return this.intelligentMemory.snapshot();
  }

  getPersonalTasks(): OrionPersonalTask[] {
    return this.personalTaskManager?.snapshot() ?? [];
  }

  getPersonalTaskStats(): OrionPersonalTaskStats {
    return this.personalTaskManager?.stats() ?? {
      total: 0,
      pending: 0,
      inProgress: 0,
      completed: 0,
      cancelled: 0,
      overdue: 0,
    };
  }

  addPersonalTask(params: {
    title: string;
    notes?: string;
    priority?: OrionTaskPriority;
    dueAtMillis?: number | null;
    reminderLabel?: string | null;
  }): OrionPersonalTask | null {
    if (!this.personalTaskManager) {
      this.recordAudit('personal-task', 'UNAVAILABLE', 'task-manager');
      return null;
    }
    try {
      const task = this.personalTaskManager.add(params);
      this.recordAudit('personal-task', 'SUCCESS', 'task-manager');
      return task;
    } catch {
      this.recordAudit('personal-task', 'ERROR', 'task-manager');
      return null;
    }
  }

  setPersonalTaskStatus(id: string, status: OrionTaskStatus): OrionPersonalTask | null {
    if (!this.personalTaskManager) return null;
    const task = this.personalTaskManager.setStatus(id, status);
    this.recordAudit('personal-task', task ? 'SUCCESS' : 'ERROR', 'task-manager');
    return task;
  }

  removePersonalTask(id: string): boolean {
    if (!this.personalTaskManager) return false;
    const removed = this.personalTaskManager.remove(id);
    this.recordAudit('personal-task', removed ? 'SUCCESS' : 'ERROR', 'task-manager');
    return removed;
  }

  clearPersonalTasks(): void {
    if (!this.personalTaskManager) return;
    this.personalTaskManager.clear();
    this.recordAudit('personal-task', 'SUCCESS', 'task-manager');
  }

  restorePersonalTasks(items: OrionPersonalTask[]): OrionPersonalTask[] {
    if (!this.personalTaskManager) return [];
    this.personalTaskManager.restore(items);
    this.recordAudit('personal-task', 'SUCCESS', 'task-manager');
    return this.personalTaskManager.snapshot();
  }

  private syncGlobalLifecycle(): void {
    const moveTo = (componentId: string, target: OrionLifecycleRecord['state']): void => {
      let current = this.lifecycleManager.get(componentId);
      if (!current || current.state === target) return;
      if (current.state === 'EN_ERREUR' && target !== 'EN_RECUPERATION') {
        const recovery = this.lifecycleManager.transition(componentId, 'EN_RECUPERATION');
        if (!recovery.ok) return;
        const ready = this.lifecycleManager.transition(componentId, 'PRET');
        if (!ready.ok) return;
        current = ready.record ?? this.lifecycleManager.get(componentId);
      }
      if (target === 'EN_ATTENTE' && current &&
          (current.state === 'DISPONIBLE' || current.state === 'SUSPENDU' || current.state === 'INDISPONIBLE')) {
        const ready = this.lifecycleManager.transition(componentId, 'PRET');
        if (!ready.ok) return;
      }
      this.lifecycleManager.transition(componentId, target);
    };

    for (const group of this.groupsManager.listGroups()) {
      const target: OrionLifecycleRecord['state'] =
        group.state === 'ACTIVE' ? 'ACTIF' :
        group.classification === 'A' ? 'ACTIF' :
        group.classification === 'B' ? 'PRET' : 'SUSPENDU';
      moveTo(`group:${group.id}`, target);
    }

    for (const domain of this.domainsEngine.listDomains()) {
      const target: OrionLifecycleRecord['state'] =
        domain.state === 'ACTIVE' ? 'ACTIF' : domain.state === 'ERROR' ? 'EN_ERREUR' : 'PRET';
      moveTo(`domain:${domain.id}`, target);
    }

    const memoryCoverage = this.memorySpaces.getBackendCoverage();
    for (const memory of ORION_MEMORY_RUNTIME_CONTRACTS) {
      const backendConnected = memoryCoverage.find((entry) => entry.space === memory.id)?.connected === true;
      const target: OrionLifecycleRecord['state'] =
        memory.id === 'private_vault'
          ? this.memorySpaces.isVaultUnlocked() ? 'PRET' : 'SUSPENDU'
          : memory.id === 'system' ? 'ACTIF' : backendConnected ? 'PRET' : 'INDISPONIBLE';
      moveTo(`memory:${memory.id}`, target);
    }

    for (const domain of ORION_MAIN_DOMAIN_RUNTIME_CONTRACTS) {
      moveTo(`main-domain:${domain.id}`, 'DISPONIBLE');
    }
    for (const family of OFFICIAL_FUNCTIONAL_FAMILIES) {
      moveTo(`family:${family.code}`, 'DISPONIBLE');
    }
    for (const grouping of ORION_GROUPING_RUNTIME_CONTRACTS) {
      moveTo(`grouping:${grouping.id}`, 'DISPONIBLE');
    }

    for (const connection of this.latestConnectionRecords) {
      const target: OrionLifecycleRecord['state'] =
        connection.status === 'OK' ? 'PRET' :
        connection.status === 'DEGRADE' ? 'EN_ATTENTE' :
        connection.status === 'BLOQUE' ? 'SUSPENDU' :
        connection.status === 'ABSENT' ? 'INDISPONIBLE' : 'DISPONIBLE';
      const current = this.lifecycleManager.get(`connection:${connection.id}`);
      if (current && current.state !== target) {
        if (target === 'EN_ATTENTE' && (current.state === 'DISPONIBLE' || current.state === 'SUSPENDU')) {
          this.lifecycleManager.transition(`connection:${connection.id}`, 'PRET');
        }
        if (target === 'PRET' && current.state === 'EN_ERREUR') {
          this.lifecycleManager.transition(`connection:${connection.id}`, 'EN_RECUPERATION');
        }
        moveTo(`connection:${connection.id}`, target);
      }
    }
    moveTo('ui-shell', 'ACTIF');
  }

  getArchitectureOverview() {
    this.syncGlobalLifecycle();
    const specializedDomains = this.domainsEngine.listDomains();
    const transversalGroups = this.groupsManager.listGroups();
    const mainDomainDefinitionStatus = this.mainDomainRegistry.getSnapshot();
    return {
      families: OFFICIAL_FUNCTIONAL_FAMILIES,
      groupings: OFFICIAL_FUNCTIONAL_GROUPINGS,
      roles: OFFICIAL_INTERNAL_ROLES,
      roleContracts: ORION_ROLE_CONTRACTS,
      familyContracts: ORION_FAMILY_CONTRACTS,
      functionalGroupingContracts: ORION_FUNCTIONAL_GROUPING_CONTRACTS,
      dataEntityCatalog: ORION_DATA_ENTITY_CATALOG,
      familySubdomains: ORION_FAMILY_SUBDOMAIN_INDEX,
      governanceContracts: ORION_ARCHITECTURE_GOVERNANCE_CONTRACTS,
      scenarioContracts: ORION_SCENARIO_CONTRACTS,
      exceptionalCasePolicies: ORION_EXCEPTIONAL_CASE_POLICIES,
      architectureContractValidation: validateOrionArchitectureContracts(),
      lifecycleStates: OFFICIAL_LIFECYCLE_STATES,
      subCapabilities14: OFFICIAL_14_SUB_CAPABILITIES,
      fiftyCapabilitiesSections: FIFTY_CAPABILITIES_SECTIONS,
      capabilities50: ORION_OFFICIAL_50_CAPABILITIES,
      capabilityContracts50: ORION_CAPABILITY_CONTRACTS,
      capabilityTraceability64: ORION_CAPABILITY_TRACEABILITY,
      capabilityTraceabilitySummary: getOrionCapabilityTraceabilitySummary(),
      comparativeSubCapabilities14: ORION_COMPARATIVE_14_SUB_CAPABILITIES,
      phase2ComparisonContracts14: ORION_PHASE2_COMPARISON_CONTRACTS,
      mainDomains32: ORION_MAIN_DOMAIN_DEFINITIONS,
      mainDomainCatalogSummary: ORION_MAIN_DOMAIN_CATALOG_SUMMARY,
      mainDomainHistoricalSourceRecords: this.mainDomainRegistry.list(),
      mainDomainHistoricalSourceStatus: mainDomainDefinitionStatus,
      specializedDomains,
      specializedDomainRuntimeContracts: buildOrionSpecializedDomainRuntimeContracts(specializedDomains),
      transversalGroups,
      runtimeArchitecture: {
        validation: validateOrionRuntimeArchitecture(specializedDomains.length),
        mainDomains: ORION_MAIN_DOMAIN_RUNTIME_CONTRACTS,
        mainDomainExecutionCoverage: this.getMainDomainExecutorCoverage(),
        specializedDomains: buildOrionSpecializedDomainRuntimeContracts(specializedDomains),
        groupings: ORION_GROUPING_RUNTIME_CONTRACTS,
        memories: ORION_MEMORY_RUNTIME_CONTRACTS,
        memoryBackendCoverage: this.memorySpaces.getBackendCoverage(),
        memoryFacadeComplete: this.memorySpaces.hasCompleteBackendCoverage(),
        memoryAccessRoutedByCore: true,
        connections: ORION_CONNECTION_INTEGRATION_EXPECTATIONS,
        connectionObservations: [...this.latestConnectionRecords],
        qwenLlama: ORION_QWEN_LLAMA_RUNTIME_CONTRACT,
        officialInterface: ORION_OFFICIAL_INTERFACE_CONTRACT,
      },
      manifest: buildOrionArchitectureManifest(specializedDomains, transversalGroups),
      interactionRules: this.getInteractionRules(),
      scenarios: ORION_FUNCTIONAL_SCENARIOS,
      exceptionalCases: ORION_EXCEPTIONAL_CASES,
      protectionPillars: ORION_PROTECTION_PILLARS,
      externalResourceSlots: EXTERNAL_RESOURCE_SLOTS,

      historicalGapSheets: OFFICIAL_HISTORICAL_GAP_SHEETS,
      lifecycle: this.lifecycleManager.list(),
    };
  }

  private syncQwenLifecycleFromProbe(probe: Partial<OrionConnectionProbe>): void {
    let state = this.lifecycleManager.get('engine-qwen')?.state;
    if (!state) return;
    const move = (next: OrionLifecycleRecord['state']): boolean => {
      if (state === next) return true;
      const result = this.lifecycleManager.transition('engine-qwen', next);
      if (result.ok) state = next;
      return result.ok;
    };
    const recoverToReady = (): boolean => {
      if (state === 'EN_ERREUR' && !move('EN_RECUPERATION')) return false;
      if (state === 'ACTIF' || state === 'OCCUPE') return false;
      return state === 'PRET' || move('PRET');
    };

    if (probe.modelReachable) {
      if (state === 'ACTIF' || state === 'OCCUPE') return;
      recoverToReady();
      return;
    }
    if (probe.bridgeReachable) {
      if (state === 'ACTIF' || state === 'OCCUPE') {
        move('EN_ATTENTE');
        return;
      }
      if (state === 'EN_ATTENTE') return;
      if (recoverToReady()) move('EN_ATTENTE');
      return;
    }
    if (state === 'INDISPONIBLE' || state === 'ABSENT' || state === 'NON_INSTALLE') return;
    if (state === 'EN_ERREUR') {
      move('INDISPONIBLE');
      return;
    }
    if (state === 'ACTIF' || state === 'OCCUPE' || state === 'EN_ATTENTE' ||
        state === 'SUSPENDU' || state === 'EN_RECUPERATION' || state === 'ARRETE' ||
        state === 'DISPONIBLE' || state === 'CONFIGURE') {
      if (!recoverToReady()) return;
    }
    move('INDISPONIBLE');
  }

  verifyConnections(
    probe: Partial<OrionConnectionProbe>,
    options?: { syncLifecycle?: boolean }
  ): OrionConnectionRecord[] {
    if (options?.syncLifecycle !== false) this.syncQwenLifecycleFromProbe(probe);
    const records = verifyConnectionRegistry({
      bridgeReachable: probe.bridgeReachable ?? false,
      modelReachable: probe.modelReachable ?? false,
      externalSearchEnabled: probe.externalSearchEnabled ?? this.externalSearchEnabled(),
      personalMemoryEnabled:
        probe.personalMemoryEnabled === false ? false : this.isPersonalMemoryAccessAllowed(),
      hasDomains: probe.hasDomains ?? this.domainsEngine.listDomains().length === 10,
      hasGroups: probe.hasGroups ?? this.groupsManager.listGroups().length === 12,
      hasMemorySpaces: probe.hasMemorySpaces ?? this.memorySpaces.listPolicies().length === 6,
      hasBackupSupport: probe.hasBackupSupport ?? true,
      hasMainDomainCatalog: ORION_MAIN_DOMAIN_RUNTIME_CONTRACTS.length === 32,
      executableMainDomains: this.getMainDomainExecutorCoverage().domainsWithHandlersAndRequiredAdapters,
      hasUnifiedMemoryFacade: this.memorySpaces.hasCompleteBackendCoverage(),
      hasMemoryAccessRouted: true,
      hasPrivateVaultEncryption: false,
      hasMemoryMigrationIntegrity: this.isMemoryMigrationIntegrityVerified(),
      hasVaultBackupRecovery: false,
      hasArchitectureDashboard: true,
      hasGlobalAccessEnforcement: false,
      hasGlobalLifecycle: false,
    });
    this.latestConnectionRecords = records;
    this.syncGlobalLifecycle();
    return records;
  }

  getSupervisionSnapshot(options?: {
    probe?: Partial<OrionConnectionProbe>;
    resourceOverrides?: Partial<Omit<ResourceSnapshot, 'activeHeavyTasks' | 'waitingHeavyTasks'>>;
    modelGatewayHealth?: Record<string, OrionModelCandidateHealth>;
    hasBackup?: boolean;
    availableDiskMb?: number | null;
    syncLifecycle?: boolean;
  }): OrionSupervisionSnapshot {
    const probe: OrionConnectionProbe = {
      bridgeReachable: options?.probe?.bridgeReachable ?? false,
      modelReachable: options?.probe?.modelReachable ?? false,
      externalSearchEnabled: options?.probe?.externalSearchEnabled ?? this.externalSearchEnabled(),
      personalMemoryEnabled: options?.probe?.personalMemoryEnabled ?? this.domainContextProvider().personalMemoryEnabled ?? true,
      hasDomains: this.domainsEngine.listDomains().length === 10,
      hasGroups: this.groupsManager.listGroups().length === 12,
      hasMemorySpaces: this.memorySpaces.listPolicies().length === 6,
      hasBackupSupport: options?.probe?.hasBackupSupport ?? true,
    };
    const connections = this.verifyConnections(probe, { syncLifecycle: options?.syncLifecycle });
    const domains = this.domainsEngine.listDomains();
    const groups = this.groupsManager.listGroups();
    const queue = this.getQueueStatus();
    const resources = this.evaluateCurrentResources(options?.resourceOverrides);
    const lifecycle = this.lifecycleManager.list();
    const sensors = this.groupsManager.getSensors();
    const pillars = this.getSixPillarsStatus({
      hasBackup: options?.hasBackup,
      personalMemoryEnabled: probe.personalMemoryEnabled,
      externalSearchEnabled: probe.externalSearchEnabled,
      bridgeReachable: probe.bridgeReachable,
      modelReachable: probe.modelReachable,
      availableRamMb: options?.resourceOverrides?.availableRamMb ?? null,
      availableDiskMb: options?.availableDiskMb ?? options?.resourceOverrides?.availableStorageMb ?? null,
    });

    const memoryFacts = this.getMemoryFacts();
    const memoryConflicts = this.getMemoryConflicts();
    const memorySummary = {
      total: memoryFacts.length,
      personal: memoryFacts.filter((fact) => fact.scope !== 'mission').length,
      mission: memoryFacts.filter((fact) => fact.scope === 'mission').length,
      conflicts: memoryConflicts.length,
    };
    const pendingConnectionTests = connections.filter((connection) => connection.validationStatus !== 'PASSED').length;
    const alerts = [
      ...resources.alerts,
      ...pillars.filter((pillar) => !pillar.healthy).map((pillar) => `${pillar.label} : ${pillar.detail}`),
      ...(memorySummary.conflicts > 0 ? [`Mémoire : ${memorySummary.conflicts} conflit(s) à arbitrer.`] : []),
      ...domains
        .filter((domain) => domain.lastError !== null)
        .map((domain) => `Domaine ${domain.name} : ${domain.lastError}`),
      ...lifecycle
        .filter((component) => component.state === 'EN_ERREUR')
        .map((component) => `Composant ${component.label} en erreur : ${component.lastError ?? 'erreur non précisée'}`),
      ...Object.entries(options?.modelGatewayHealth ?? {})
        .filter(([, health]) => health.coolingDown)
        .map(([id, health]) => `Passerelle ${id} en refroidissement jusqu’à ${new Date(health.retryAtMillis ?? Date.now()).toLocaleTimeString()}.`),
      ...connections
        .filter((connection) => connection.status !== 'OK')
        .map((connection) => `${connection.destination} : ${connection.detail}`),
      ...(pendingConnectionTests > 0
        ? [`${pendingConnectionTests} tests de connexion restent à exécuter ou valider.`]
        : []),
    ];

    const domainCounts = {
      total: domains.length,
      idle: domains.filter((domain) => domain.state === 'IDLE' && domain.lastError === null).length,
      active: domains.filter((domain) => domain.state === 'ACTIVE').length,
      error: domains.filter((domain) => domain.lastError !== null).length,
    };
    const groupCounts = {
      total: groups.length,
      available: groups.filter((group) => group.state === 'AVAILABLE').length,
      idle: groups.filter((group) => group.state === 'IDLE').length,
      active: groups.filter((group) => group.state === 'ACTIVE').length,
      suspended: groups.filter((group) => group.state === 'SUSPENDED').length,
    };
    const critical =
      pillars.some((pillar) => !pillar.healthy && (pillar.id === 'security' || pillar.id === 'resources')) ||
      resources.mode === 'DEGRADED_SAFE' ||
      domainCounts.error > 0 ||
      queue.active > 1 ||
      queue.waiting > 1;
    const degraded =
      alerts.length > 0 ||
      resources.mode !== 'NORMAL' ||
      connections.some((connection) => connection.status !== 'OK') ||
      Object.values(options?.modelGatewayHealth ?? {}).some((health) => health.coolingDown);

    return {
      generatedAtMillis: Date.now(),
      overall: critical ? 'CRITICAL' : degraded ? 'DEGRADED' : 'HEALTHY',
      connections,
      pillars,
      lifecycle,
      domains: domainCounts,
      groups: groupCounts,
      sensors,
      queue,
      audit: {
        entries: this.auditLog.length,
        lastEventAtMillis: this.auditLog[this.auditLog.length - 1]?.timestampMillis ?? null,
      },
      personalTasks: this.getPersonalTaskStats(),
      memory: memorySummary,
      resources,
      modelGatewayHealth: { ...(options?.modelGatewayHealth ?? {}) },
      alerts,
    };
  }

  getLifecycleManager(): OrionLifecycleManager {
    return this.lifecycleManager;
  }

  getKiwixLibrary(): OrionKiwixLibrary {
    return this.kiwixLibrary;
  }

  evaluateResources(snapshot: ResourceSnapshot): ResourceEvaluation {
    return this.resourceGuard.evaluate(snapshot);
  }

  evaluateCurrentResources(overrides?: Partial<ResourceSnapshot>): ResourceEvaluation {
    const context = this.domainContextProvider();
    return this.resourceGuard.evaluateCurrentEnvironment({
      ...(context.availableRamMb != null ? { availableRamMb: context.availableRamMb } : {}),
      ...(context.availableStorageMb != null ? { availableStorageMb: context.availableStorageMb } : {}),
      ...(context.cpuCores != null ? { cpuCores: context.cpuCores } : {}),
      ...(context.batteryPercent !== undefined ? { batteryPercent: context.batteryPercent } : {}),
      ...(context.thermalStatus ? { thermalStatus: context.thermalStatus } : {}),
      networkAvailable: typeof navigator !== 'undefined' ? navigator.onLine : true,
      ...overrides,
      activeHeavyTasks: this.activeCalls,
      waitingHeavyTasks: this.waitingCalls,
    });
  }

  /**
   * Apply reversible resource policy before admitting a heavy task.
   * Only groups that were active are recorded; class A is never touched.
   * Sensor-related group 7 is never auto-reactivated after suspension.
   */
  applyResourcePolicy(): ResourceEvaluation {
    const evaluation = this.evaluateCurrentResources();
    if (evaluation.mode === 'NORMAL') {
      for (const [id, wasActive] of this.resourceSuspendedGroups.entries()) {
        this.resourceSuspendedGroups.delete(id);
        if (!wasActive || id === 7) continue;
        const restored = this.groupsManager.activateGroup(id);
        if (restored.ok) this.lifecycleManager.transition(`group:${id}`, 'ACTIF');
      }
      return evaluation;
    }

    for (const id of evaluation.suspendGroupIds) {
      const group = this.groupsManager.listGroups().find((item) => item.id === id);
      if (!group || group.state !== 'ACTIVE') continue;
      this.resourceSuspendedGroups.set(id, true);
      const suspended = this.groupsManager.suspendGroup(id);
      if (suspended.ok) {
        this.stopPerceptionSensorsForGroup(id);
        this.lifecycleManager.transition(`group:${id}`, group.classification === 'B' ? 'PRET' : 'SUSPENDU');
      }
    }
    return evaluation;
  }

  listSpecializedDomains(): OrionSpecializedDomainDescriptor[] {
    return this.domainsEngine.listDomains();
  }

  invokeDomain(
    id: OrionSpecializedDomainId,
    input: Record<string, unknown>,
    ctxOverride?: OrionDomainContext
  ): OrionDomainResult {
    const resourceState = this.applyResourcePolicy();
    if (resourceState.mode === 'DEGRADED_SAFE') {
      const descriptor = this.domainsEngine.getDomain(id);
      this.recordAudit('specialized-domain', 'UNAVAILABLE', `resource-guard:${id}`);
      return {
        domainId: id,
        domainName: descriptor?.name ?? id,
        ok: false,
        summary: 'Le garde-fou CORE a différé ce domaine en raison des ressources critiques.',
        warnings: [...resourceState.alerts],
        errorCode: 'RESOURCE_DEGRADED_SAFE',
        requiresQwen: descriptor?.requiresQwenForDeepAnalysis ?? false,
        deterministic: true,
        returnedToIdle: true,
      };
    }

    // Activate transversal group 9 (Connaissances spécialisées et sciences) during domain execution
    const groupActivation = this.activateTransversalGroup(9);
    if (!groupActivation.ok) {
      this.recordAudit('specialized-domain', 'UNAVAILABLE', `orion-domain:${id}`);
      return {
        domainId: id,
        domainName: this.domainsEngine.getDomain(id)?.name ?? id,
        ok: false,
        summary: groupActivation.reason ?? 'Le groupe transversal des connaissances spécialisées est indisponible.',
        warnings: [],
        errorCode: 'SPECIALIST_GROUP_UNAVAILABLE',
        requiresQwen: this.domainsEngine.getDomain(id)?.requiresQwenForDeepAnalysis ?? false,
        deterministic: true,
        returnedToIdle: true,
      };
    }
    this.lifecycleManager.transition(`domain:${id}`, 'ACTIF');
    try {
      const mergedCtx: OrionDomainContext = {
        ...this.domainContextProvider(),
        ...ctxOverride,
      };
      const result = this.domainsEngine.invoke(id, input, mergedCtx);
      this.recordAudit('specialized-domain', result.ok ? 'SUCCESS' : 'ERROR', `orion-domain:${id}`);
      return result;
    } finally {
      this.lifecycleManager.transition(`domain:${id}`, 'PRET');
      this.suspendTransversalGroup(9);
    }
  }

  async executeDomainPipeline(
    steps: readonly OrionDomainPipelineStep[],
    ctxOverride?: OrionDomainContext
  ): Promise<OrionDomainPipelineResult> {
    if (steps.length === 0 || steps.length > 10) {
      return { success: false, results: {}, executionOrder: [], errorCode: 'INVALID_PIPELINE_SIZE' };
    }

    const stepIds = new Set<string>();
    for (const step of steps) {
      if (!step.stepId.trim() || stepIds.has(step.stepId)) {
        return { success: false, results: {}, executionOrder: [], failedStepId: step.stepId, errorCode: 'DUPLICATE_OR_EMPTY_STEP_ID' };
      }
      stepIds.add(step.stepId);
    }
    for (let index = 0; index < steps.length; index++) {
      const dependencies = steps[index].dependsOn ?? [];
      if (dependencies.some((dependency) => !stepIds.has(dependency) || steps.findIndex((step) => step.stepId === dependency) >= index)) {
        return {
          success: false,
          results: {},
          executionOrder: [],
          failedStepId: steps[index].stepId,
          errorCode: 'DEPENDENCY_NOT_COMPLETED',
        };
      }
    }

    const resourcePolicy = this.applyResourcePolicy();
    if (resourcePolicy.mode === 'DEGRADED_SAFE') {
      this.recordAudit('rejected', 'UNAVAILABLE', 'resource-guard');
      return { success: false, results: {}, executionOrder: [], errorCode: 'RESOURCE_DEGRADED_SAFE' };
    }

    let waitForTurn: Promise<void> | null = null;
    if (this.activeCalls === 0) {
      this.activeCalls = 1;
    } else if (this.waitingCalls === 0) {
      this.waitingCalls = 1;
      waitForTurn = this.sequentialTail;
    } else {
      this.recordAudit('rejected', 'BUSY', 'orion-domain-pipeline');
      return { success: false, results: {}, executionOrder: [], errorCode: 'QUEUE_FULL' };
    }

    let release!: () => void;
    this.sequentialTail = new Promise<void>((resolve) => {
      release = resolve;
    });
    if (waitForTurn) {
      await waitForTurn;
      this.waitingCalls = 0;
      this.activeCalls = 1;
    }

    const results: Record<string, OrionDomainResult> = {};
    const executionOrder: string[] = [];
    try {
      for (const step of steps) {
        const dependencies = step.dependsOn ?? [];
        if (dependencies.some((dependency) => !executionOrder.includes(dependency))) {
          this.recordAudit('orchestrated-mission', 'ERROR', 'orion-domain-pipeline');
          return {
            success: false,
            results,
            executionOrder,
            failedStepId: step.stepId,
            errorCode: 'DEPENDENCY_NOT_COMPLETED',
          };
        }

        let input: Record<string, unknown>;
        try {
          input = step.mapInput
            ? step.mapInput(Object.freeze({ ...results }))
            : { ...(step.input ?? {}) };
        } catch {
          this.recordAudit('orchestrated-mission', 'ERROR', 'orion-domain-pipeline');
          return {
            success: false,
            results,
            executionOrder,
            failedStepId: step.stepId,
            errorCode: 'INPUT_MAPPING_FAILED',
          };
        }

        const result = this.invokeDomain(step.domainId, input, ctxOverride);
        results[step.stepId] = result;
        executionOrder.push(step.stepId);
        if (!result.ok) {
          this.recordAudit('orchestrated-mission', 'ERROR', 'orion-domain-pipeline');
          return {
            success: false,
            results,
            executionOrder,
            failedStepId: step.stepId,
            errorCode: result.errorCode ?? 'DOMAIN_STEP_FAILED',
          };
        }
      }

      this.recordAudit('orchestrated-mission', 'SUCCESS', 'orion-domain-pipeline');
      return { success: true, results, executionOrder };
    } finally {
      if (this.waitingCalls === 0) this.activeCalls = 0;
      release();
    }
  }

  async invokeDomainWithLocalModel(
    id: OrionSpecializedDomainId,
    input: Record<string, unknown>,
    explicitLocalModelConsent = false
  ): Promise<OrionDomainResult> {
    const descriptor = this.domainsEngine.getDomain(id);
    const baseResult = this.invokeDomain(id, input);
    if (!baseResult.ok || !descriptor?.requiresQwenForDeepAnalysis) return baseResult;

    if (!explicitLocalModelConsent) {
      return {
        ...baseResult,
        warnings: [...baseResult.warnings, 'Analyse approfondie non lancée : un accord explicite pour le traitement par le modèle local est requis.'],
        requiresQwen: true,
      };
    }

    const localOnlyRouter =
      this.modelGateway instanceof OrionModelGatewayRouter &&
      this.modelGateway.getCandidates().length > 0 &&
      this.modelGateway.getCandidates().every((candidate) => candidate.requirements.localOnly);
    if (!localOnlyRouter) {
      return {
        ...baseResult,
        warnings: [...baseResult.warnings, 'Analyse approfondie refusée : aucune passerelle exclusivement locale n’est vérifiée.'],
        requiresQwen: true,
      };
    }

    const resourcePolicy = this.applyResourcePolicy();
    if (resourcePolicy.mode === 'DEGRADED_SAFE') {
      return {
        ...baseResult,
        warnings: [...baseResult.warnings, 'Analyse Qwen différée par le garde-fou de ressources ; le résultat déterministe reste disponible.'],
        requiresQwen: true,
      };
    }

    let waitForTurn: Promise<void> | null = null;
    if (this.activeCalls === 0) {
      this.activeCalls = 1;
    } else if (this.waitingCalls === 0) {
      this.waitingCalls = 1;
      waitForTurn = this.sequentialTail;
    } else {
      return {
        ...baseResult,
        warnings: [...baseResult.warnings, 'File CORE saturée ; analyse Qwen non lancée. Le résultat déterministe est conservé.'],
        requiresQwen: true,
      };
    }

    let release!: () => void;
    this.sequentialTail = new Promise<void>((resolve) => {
      release = resolve;
    });
    if (waitForTurn) {
      await waitForTurn;
      this.waitingCalls = 0;
      this.activeCalls = 1;
    }

    const specialistGroup = this.activateTransversalGroup(9);
    if (!specialistGroup.ok) {
      if (this.waitingCalls === 0) this.activeCalls = 0;
      release();
      return {
        ...baseResult,
        warnings: [...baseResult.warnings, specialistGroup.reason ?? 'Groupe spécialisé indisponible ; analyse locale non exécutée.'],
        requiresQwen: true,
      };
    }

    let modelResult: OrionModelResult | null = null;
    this.markModelGatewayBusy();
    try {
      modelResult = await this.modelGateway.generate({
        userMessage: [
          `Domaine ORION : ${descriptor.name}.`,
          'Analyse complémentaire locale à partir des seuls éléments ci-dessous.',
          'Ne crée aucun fait, aucune source ni donnée manquante. Signale explicitement les incertitudes.',
          'Ne remplace pas le résultat déterministe et ne prétends pas effectuer une action externe.',
          `Entrée fournie : ${safeSerializeInput(input, 6000)}`,
          `Résultat déterministe CORE : ${baseResult.summary.slice(0, 6000)}`,
        ].join('\n'),
        conversation: [],
        memories: [],
        knowledge: [],
        languageHint: 'fr',
        maxOutputCharacters: 4000,
      });
    } catch {
      modelResult = null;
    } finally {
      this.markModelGatewayReady(Boolean(modelResult?.answer.trim()));
      this.suspendTransversalGroup(9);
      if (this.waitingCalls === 0) this.activeCalls = 0;
      release();
    }

    if (!modelResult?.answer.trim()) {
      return {
        ...baseResult,
        warnings: [...baseResult.warnings, 'Qwen local est indisponible ; le résultat déterministe est conservé sans analyse approfondie.'],
        requiresQwen: true,
      };
    }

    this.recordAudit('specialized-domain', 'SUCCESS', `orion-local-analysis:${id}`);
    return {
      ...baseResult,
      summary: `${baseResult.summary}\n\nAnalyse complémentaire par modèle local (${modelResult.provider}) :\n${modelResult.answer.trim().slice(0, 4000)}`,
      data: {
        ...(baseResult.data ?? {}),
        localModelAnalysis: modelResult.answer.trim().slice(0, 4000),
        localModelProvider: modelResult.provider,
      },
      warnings: [...baseResult.warnings, 'Analyse complémentaire générée localement ; les points incertains doivent être vérifiés.'],
      requiresQwen: false,
      deterministic: false,
      returnedToIdle: true,
    };
  }

  listTransversalGroups(): OrionTransversalGroup[] {
    return this.groupsManager.listGroups();
  }

  getSensors(): OrionSensorState {
    return this.groupsManager.getSensors();
  }

  setSensor(sensor: 'camera' | 'microphone', enabled: boolean, explicitUserConsent: boolean) {
    if (enabled) {
      const perceptionGroup = this.groupsManager.listGroups().find((group) => group.id === 7);
      if (perceptionGroup?.state !== 'ACTIVE') {
        return {
          ok: false,
          reason: 'Le groupe de perception 7 doit être activé explicitement avant tout capteur.',
        };
      }
    } else if (sensor === 'microphone') {
      this.stopVoiceSessionImmediately();
    }
    return this.groupsManager.setSensor(sensor, enabled, explicitUserConsent);
  }

  activateTransversalGroup(id: number, explicitUserConsent = false) {
    const result = this.groupsManager.activateGroup(id, { explicitUserConsent });
    if (result.ok && result.group && result.group.classification !== 'A') {
      this.resourceSuspendedGroups.delete(id);
      this.lifecycleManager.transition(`group:${id}`, 'ACTIF');
    }
    return result;
  }

  suspendTransversalGroup(id: number) {
    this.resourceSuspendedGroups.delete(id);
    const result = this.groupsManager.suspendGroup(id);
    if (result.ok && result.group) {
      this.stopPerceptionSensorsForGroup(id);
      this.lifecycleManager.transition(
        `group:${id}`,
        result.group.classification === 'B' ? 'PRET' : 'SUSPENDU'
      );
    }
    return result;
  }

  listMemorySpacePolicies(): OrionMemorySpacePolicy[] {
    return this.memorySpaces.listPolicies();
  }

  getMemorySpacesManager(): Pick<OrionMemorySpacesManager, 'listPolicies' | 'getBackendCoverage' | 'hasCompleteBackendCoverage' | 'isVaultUnlocked'> {
    // Observation only: retrieval and mutation stay behind CORE methods.
    return {
      listPolicies: () => this.memorySpaces.listPolicies(),
      getBackendCoverage: () => this.memorySpaces.getBackendCoverage(),
      hasCompleteBackendCoverage: () => this.memorySpaces.hasCompleteBackendCoverage(),
      isVaultUnlocked: () => this.memorySpaces.isVaultUnlocked(),
    };
  }

  setPrivateVaultUnlocked(unlocked: boolean, explicitUserAction: boolean): OrionMemoryAccessResult {
    const result = this.memorySpaces.setVaultUnlocked(unlocked, explicitUserAction);
    this.recordAudit('memory', result.allowed ? 'SUCCESS' : 'REJECTED', 'private-vault-lock');
    return result;
  }

  recordMemorySpaceEntry(space: 'experiential' | 'private_vault', entry: Parameters<OrionMemorySpacesManager['record']>[1]) {
    const result = this.memorySpaces.record(space, entry);
    this.recordAudit('memory', result.ok ? 'SUCCESS' : 'REJECTED', 'memory-space:' + space);
    return result;
  }

  listMemorySpaceEntries(space: 'experiential' | 'private_vault'): OrionMemorySpaceRecord[] {
    return this.memorySpaces.listRecords(space, 'core');
  }

  removeMemorySpaceEntry(space: 'experiential' | 'private_vault', id: string): boolean {
    const removed = this.memorySpaces.removeRecord(space, id, 'core');
    this.recordAudit('memory', removed ? 'SUCCESS' : 'REJECTED', 'memory-space:' + space);
    return removed;
  }

  snapshotExperientialMemory(explicitUserApproval = false): OrionMemorySpaceRecord[] {
    const snapshot = this.memorySpaces.snapshotExperiential(explicitUserApproval);
    this.recordAudit('memory', explicitUserApproval === true ? 'SUCCESS' : 'REJECTED', 'memory-space:experiential-export');
    return snapshot;
  }

  restoreExperientialMemory(items: OrionMemorySpaceRecord[], explicitUserApproval = false): boolean {
    const restored = this.memorySpaces.restoreExperiential(items, explicitUserApproval);
    this.recordAudit('memory', restored ? 'SUCCESS' : 'REJECTED', 'memory-space:experiential-restore');
    return restored;
  }

  snapshotPrivateVaultForEncryptedBackup(): OrionMemorySpaceRecord[] {
    return this.memorySpaces.snapshotVaultForEncryptedBackup();
  }

  restorePrivateVaultFromEncryptedBackup(items: OrionMemorySpaceRecord[]): boolean {
    const restored = this.memorySpaces.restoreVaultFromEncryptedBackup(items);
    this.recordAudit('memory', restored ? 'SUCCESS' : 'REJECTED', 'memory-space:private-vault-restore');
    return restored;
  }

  private stopVoiceSessionImmediately(): void {
    const handler = this.mainDomainCapabilityHandlers['main-domain-06:Contrôle de session'];
    const domain = ORION_MAIN_DOMAIN_DEFINITIONS.find((item) => item.id === 'main-domain-06');
    if (!handler || !domain) return;
    void Promise.resolve(handler(
      { command: 'stop' },
      { taskId: 'core-emergency-voice-stop-' + Date.now(), requestedBy: 'core' },
      domain,
    )).catch(() => {
      this.recordAudit('main-domain', 'ERROR', 'orion-main-domain-06:forced-stop');
    });
  }

  private stopPerceptionSensorsForGroup(id: number): void {
    if (id !== 7) return;
    this.stopVoiceSessionImmediately();
    this.groupsManager.setSensor('camera', false, false);
    this.groupsManager.setSensor('microphone', false, false);
  }

  private markModelGatewayBusy(): void {
    let state = this.lifecycleManager.get('engine-qwen')?.state;
    if (state === 'EN_ERREUR') {
      this.lifecycleManager.transition('engine-qwen', 'EN_RECUPERATION');
      state = 'EN_RECUPERATION';
    }
    if (state === 'EN_RECUPERATION' || state === 'INDISPONIBLE' || state === 'EN_ATTENTE') {
      this.lifecycleManager.transition('engine-qwen', 'PRET');
      state = 'PRET';
    }
    if (state === 'PRET') {
      this.lifecycleManager.transition('engine-qwen', 'ACTIF');
      state = 'ACTIF';
    }
    if (state === 'ACTIF') {
      this.lifecycleManager.transition('engine-qwen', 'OCCUPE');
    }
  }

  private markModelGatewayReady(success: boolean): void {
    const state = this.lifecycleManager.get('engine-qwen')?.state;
    if (state !== 'OCCUPE' && state !== 'ACTIF') return;
    if (success) {
      this.lifecycleManager.transition('engine-qwen', 'PRET');
      return;
    }
    this.lifecycleManager.transition('engine-qwen', 'EN_ERREUR', 'Aucune réponse exploitable du moteur local.');
    this.lifecycleManager.transition('engine-qwen', 'INDISPONIBLE');
  }

  private recordAudit(
    route: OrionCoreAuditEntry['route'],
    outcome: OrionCoreAuditEntry['outcome'],
    provider: string | null = null
  ): void {
    this.auditLog.push({ timestampMillis: Date.now(), route, outcome, provider });
    if (this.auditLog.length > this.maxAuditEntries) {
      this.auditLog.splice(0, this.auditLog.length - this.maxAuditEntries);
    }
  }

  getAuditLog(): OrionCoreAuditEntry[] {
    return [...this.auditLog];
  }

  getQueueStatus(): { active: number; waiting: number; maxActive: 1; maxWaiting: 1 } {
    return {
      active: this.activeCalls,
      waiting: this.waitingCalls,
      maxActive: 1,
      maxWaiting: 1,
    };
  }

  getRoleContract(roleId: OrionInternalRoleId) {
    return getOrionRoleContract(roleId);
  }

  getMainDomainRuntimeContract(domainId: string) {
    return getOrionMainDomainRuntimeContract(domainId);
  }

  getMainDomainExecutorCoverage() {
    const coverage = getOrionMainDomainExecutorCoverage();
    const connectedDomains = ORION_MAIN_DOMAIN_DEFINITIONS.filter((domain) =>
      domain.capabilities.some((capability) => Boolean(
        this.mainDomainCapabilityHandlers[domain.id + ':' + capability]
      ))
    ).length;
    const capabilityHandlers = Object.keys(this.mainDomainCapabilityHandlers).length;
    const missingCapabilityHandlers = ORION_MAIN_DOMAIN_DEFINITIONS.flatMap((domain) =>
      domain.capabilities
        .filter((capability) => !this.mainDomainCapabilityHandlers[domain.id + ':' + capability])
        .map((capability) => domain.id + ':' + capability)
    );
    const domainsWithAllCapabilityHandlers = ORION_MAIN_DOMAIN_DEFINITIONS.filter((domain) =>
      domain.capabilities.every((capability) => Boolean(
        this.mainDomainCapabilityHandlers[domain.id + ':' + capability]
      ))
    ).length;
    const missingRuntimeAdapters = Object.entries(this.mainDomainAdapterReadiness)
      .filter(([, ready]) => !ready)
      .map(([domainId]) => domainId);
    const domainsWithHandlersAndRequiredAdapters = ORION_MAIN_DOMAIN_DEFINITIONS.filter((domain) =>
      domain.capabilities.every((capability) => Boolean(
        this.mainDomainCapabilityHandlers[domain.id + ':' + capability]
      )) &&
      this.mainDomainAdapterReadiness[domain.id] !== false
    ).length;
    return {
      ...coverage,
      connectedDomains,
      capabilityHandlers,
      missingCapabilityHandlers,
      domainsWithAllCapabilityHandlers,
      domainsWithHandlersAndRequiredAdapters,
      missingRuntimeAdapters,
    };
  }

  async executeMainDomainCapability(
    domainId: string,
    capability: string,
    input: Readonly<Record<string, unknown>>,
    context: OrionMainDomainExecutionContext
  ): Promise<OrionMainDomainExecutionResult> {
    const executor = getOrionMainDomainExecutor(domainId);
    if (!executor) {
      const now = Date.now();
      return {
        domainId, domainName: 'Domaine inconnu', capability, ok: false,
        status: 'CAPABILITY_UNAVAILABLE',
        summary: 'Aucun exécutant n’est enregistré pour ce domaine.',
        warnings: [], startedAtMillis: now, completedAtMillis: now,
      };
    }
    const result = await executor.execute(
      capability, input, context, this.mainDomainCapabilityHandlers, this.mainDomainAuthorizer
    );
    this.recordAudit(
      'main-domain',
      result.ok ? 'SUCCESS' : result.status === 'PERMISSION_DENIED' ? 'REJECTED' : 'ERROR',
      'orion-main-domain:' + domainId + ':' + capability
    );
    return result;
  }

  getFunctionalGroupingRuntimeContract(groupingId: number) {
    return getOrionGroupingRuntimeContract(groupingId);
  }

  getMemoryBackendCoverage() {
    return this.memorySpaces.getBackendCoverage();
  }

  searchMemorySpace(
    space: OrionMemorySpaceId,
    query: string,
    caller: 'user' | 'core' | 'llm' | 'external_search' = 'core',
    options?: { personalMemoryEnabled?: boolean; limit?: number }
  ): OrionKnowledgeItem[] {
    const personalMemoryEnabled =
      this.isPersonalMemoryAccessAllowed() && options?.personalMemoryEnabled !== false;
    return this.memorySpaces.searchSpace(space, query, caller, {
      ...options,
      personalMemoryEnabled,
    });
  }

  getDataEntityContract(entityId: string): OrionDataEntityContract | null {
    return getOrionDataEntityContract(entityId);
  }

  getFamilySubdomains(familyId: number) {
    return getOrionFamilySubdomains(familyId);
  }

  evaluateDataAccess(
    entityId: string,
    sensitivity: OrionDataSensitivity,
    context: Parameters<typeof evaluateOrionDataAccess>[2]
  ) {
    return evaluateOrionDataAccess(entityId, sensitivity, context);
  }

  getExceptionalCasePolicy(id: OrionExceptionalCaseId): OrionExceptionalCasePolicy | null {
    return resolveOrionExceptionalCase(id);
  }

  getInteractionRules(): Array<{ id: number; title: string; enforcedBy: string }> {
    return ORION_INTERACTION_RULES.map((rule) => ({ ...rule }));
  }

  getSixPillarsStatus(ctx?: {
    hasBackup?: boolean;
    personalMemoryEnabled?: boolean;
    externalSearchEnabled?: boolean;
    bridgeReachable?: boolean;
    modelReachable?: boolean;
    availableRamMb?: number | null;
    availableDiskMb?: number | null;
  }): OrionPillarStatus[] {
    const ramOk = ctx?.availableRamMb == null || ctx.availableRamMb >= 1200;
    const diskOk = ctx?.availableDiskMb == null || ctx.availableDiskMb >= 200;
    return [
      {
        id: 'security',
        label: 'Sécurité',
        healthy: true,
        detail: 'Transport loopback/HTTPS, anti-prompt-injection et validation stricte des entrées actifs.',
      },
      {
        id: 'continuity',
        label: 'Continuité',
        healthy: Boolean(ctx?.hasBackup ?? true),
        detail: ctx?.hasBackup
          ? 'Sauvegardes chiffrées ORIONBK1 disponibles.'
          : 'Aucune sauvegarde chiffrée exportée dans cette session.',
      },
      {
        id: 'privacy',
        label: 'Confidentialité',
        healthy: true,
        detail: `Mémoire personnelle ${ctx?.personalMemoryEnabled === false ? 'désactivée' : 'contrôlée par consentement'}, recherche externe ${ctx?.externalSearchEnabled === false ? 'coupée' : 'sur consentement'}.`,
      },
      {
        id: 'resilience',
        label: 'Résilience',
        healthy: true,
        detail: ctx?.modelReachable
          ? 'Passerelle Qwen active avec repli autonome CORE.'
          : 'Mode CORE autonome actif (Thoth, mémoire et documents locaux disponibles).',
      },
      {
        id: 'resources',
        label: 'Ressources',
        healthy: ramOk && diskOk && this.activeCalls <= 1 && this.waitingCalls <= 1,
        detail: `Exécution séquentielle (actives : ${this.activeCalls}, en attente : ${this.waitingCalls}/1)${ctx?.availableRamMb != null ? `, RAM libre : ${ctx.availableRamMb} Mio` : ''}.`,
      },
      {
        id: 'governance',
        label: 'Gouvernance',
        healthy: true,
        detail: `Autorité centrale CORE active (${this.auditLog.length} décision(s) tracée(s) sans données personnelles).`,
      },
    ];
  }

  async orchestrateRequest(
    originalRequest: string,
    options?: { signal?: AbortSignal }
  ): Promise<OrionMasterAgentResult> {
    const resourcePolicy = this.applyResourcePolicy();
    if (resourcePolicy.mode === 'DEGRADED_SAFE') {
      this.recordAudit('rejected', 'UNAVAILABLE', 'resource-guard');
      return {
        success: false,
        taskResults: {},
        executionOrder: [],
        errorCode: 'RESOURCE_DEGRADED_SAFE',
      };
    }

    let waitForTurn: Promise<void> | null = null;
    if (this.activeCalls === 0) {
      this.activeCalls = 1;
    } else if (this.waitingCalls === 0) {
      this.waitingCalls = 1;
      waitForTurn = this.sequentialTail;
    } else {
      this.recordAudit('rejected', 'BUSY', 'orion-master-agent');
      return {
        success: false,
        taskResults: {},
        executionOrder: [],
        errorCode: 'QUEUE_FULL',
      };
    }

    let release!: () => void;
    this.sequentialTail = new Promise<void>((resolve) => {
      release = resolve;
    });
    if (waitForTurn) {
      await waitForTurn;
      this.waitingCalls = 0;
      this.activeCalls = 1;
    }

    try {
      const plan = buildAgentPlan(originalRequest);
      const personalMemoryEnabled = this.isPersonalMemoryAccessAllowed();
      const sharedContext = {
        // Mission orchestration currently has no conversation-history argument.
        // Never fabricate or reuse UI history that CORE was not given.
        conversation: [] as OrionConversationTurn[],
        personalMemories: this.memorySpaces.searchSpace(
          'personal',
          originalRequest,
          'core',
          { personalMemoryEnabled, limit: this.retrievalLimit }
        ).slice(0, this.retrievalLimit),
        operationalMemories: this.memorySpaces.searchSpace(
          'operational',
          originalRequest,
          'core',
          { limit: this.retrievalLimit }
        ).slice(0, this.retrievalLimit),
        knowledge: this.searchLocalKnowledge(originalRequest, this.retrievalLimit)
          .filter((item) => item.title.trim() && item.content.trim() && Boolean(item.source?.trim()))
          .slice(0, this.retrievalLimit),
      };
      const result = await this.masterAgent.execute(originalRequest.trim(), plan, {
        ...options,
        memorySearch: this.searchMemory,
        sharedContext,
      });
      this.recordAudit('orchestrated-mission', result.success ? 'SUCCESS' : 'ERROR', 'orion-master-agent');
      return result;
    } finally {
      if (this.waitingCalls === 0) this.activeCalls = 0;
      release();
    }
  }

  async respond(
    message: string,
    previousConversation: OrionConversationTurn[]
  ): Promise<OrionAssistantReply> {
    const normalized = message.trim().replace(/\s+/g, ' ');
    if (!normalized) {
      this.recordAudit('rejected', 'EMPTY');
      return {
        text: 'Votre message est vide.',
        state: OrionReplyState.EMPTY_INPUT,
        references: [],
      };
    }

    // Deterministic zero-LLM scientific/math/electronics fast path under CORE authority (Thoth).
    const deterministic = trySolveDeterministically(normalized);
    if (deterministic) {
      this.recordAudit('deterministic-thoth', 'SUCCESS', 'orion-thoth-deterministic');
      return {
        text: deterministic.answer,
        state: OrionReplyState.MODEL_ANSWER,
        provider: 'orion-thoth-deterministic',
        model: deterministic.kind,
        references: [],
      };
    }

    // Natural-language specialist routing delegates each actual invocation back through CORE.
    const specialistResources = this.applyResourcePolicy();
    let domainResult: OrionDomainResult | null = null;
    if (specialistResources.mode !== 'DEGRADED_SAFE') {
      domainResult = this.domainsEngine.tryHandleNaturalPrompt(
        normalized,
        this.domainContextProvider(),
        (domainId, domainInput, domainContext) => this.invokeDomain(domainId, domainInput, domainContext)
      );
    } else {
      this.recordAudit('specialized-domain', 'UNAVAILABLE', 'resource-guard-specialist-routing');
    }
    if (domainResult) {
      this.recordAudit(
        'specialized-domain',
        domainResult.ok ? 'SUCCESS' : 'ERROR',
        `orion-domain:${domainResult.domainId}`
      );
      return {
        text: domainResult.summary,
        state: domainResult.ok ? OrionReplyState.MODEL_ANSWER : OrionReplyState.PROVIDER_ERROR,
        provider: `orion-domain:${domainResult.domainId}`,
        model: domainResult.domainName,
        references: [],
      };
    }

    // Resource policy is applied before admission; CORE remains available in degraded-safe mode.
    const resourcePolicy = this.applyResourcePolicy();
    if (resourcePolicy.mode === 'DEGRADED_SAFE') {
      this.recordAudit('rejected', 'UNAVAILABLE', 'resource-guard');
      return {
        text: `Le CORE est en mode de sécurité dégradé : ${resourcePolicy.alerts.join(' ')} La demande lourde est différée ; les fonctions locales légères restent disponibles.`,
        state: OrionReplyState.PROVIDER_ERROR,
        references: [],
      };
    }

    // Canonical sequential rule: at most 1 active heavy turn and 1 waiting turn.
    // Claim slots synchronously BEFORE any await to eliminate same-tick race conditions.
    let waitForTurn: Promise<void> | null = null;
    if (this.activeCalls === 0) {
      this.activeCalls = 1;
    } else if (this.waitingCalls === 0) {
      this.waitingCalls = 1;
      waitForTurn = this.sequentialTail;
    } else {
      this.recordAudit('rejected', 'BUSY');
      return {
        text: 'Le CORE traite déjà une demande et une seconde est en attente. Veuillez réessayer dans un instant.',
        state: OrionReplyState.PROVIDER_ERROR,
        references: [],
      };
    }

    let release!: () => void;
    this.sequentialTail = new Promise<void>((resolve) => {
      release = resolve;
    });

    if (waitForTurn) {
      await waitForTurn;
      this.waitingCalls = 0;
      this.activeCalls = 1;
    }

    try {
      const reply = await this.runConversationPipeline(normalized, previousConversation);
      this.recordAudit(
        'conversation-pipeline',
        reply.state === OrionReplyState.MODEL_ANSWER
          ? 'SUCCESS'
          : reply.state === OrionReplyState.MODEL_UNAVAILABLE
            ? 'UNAVAILABLE'
            : 'ERROR',
        reply.provider ?? null
      );
      return reply;
    } finally {
      if (this.waitingCalls === 0) {
        this.activeCalls = 0;
      }
      release();
    }
  }

  private async runConversationPipeline(
    normalized: string,
    previousConversation: OrionConversationTurn[]
  ): Promise<OrionAssistantReply> {

    let conversationContext: OrionConversationTurn[] = [];
    let memories: OrionKnowledgeItem[] = [];
    let knowledge: OrionKnowledgeItem[] = [];
    const modelState: { result: OrionModelResult | null } = { result: null };
    let providerFailed = false;

    const conversationMaster = new OrionMasterAgent(
      {
        'context-retrieval': async () => {
          conversationContext = this.boundConversation(previousConversation);
          try {
            memories = this.searchMemory(normalized, this.retrievalLimit).slice(
              0,
              this.retrievalLimit
            );
          } catch {
            memories = [];
          }

          const seenSources = new Set<string>();
          let localKnowledge: OrionKnowledgeItem[] = [];
          try {
            localKnowledge = this.searchLocalKnowledge(normalized, this.retrievalLimit).filter(
              (item) =>
                item.title.trim() &&
                item.content.trim() &&
                (() => {
                  const id = normalizeKnowledgeIdentity(item);
                  if (seenSources.has(id)) return false;
                  seenSources.add(id);
                  return true;
                })()
            );
          } catch {
            localKnowledge = [];
          }

          let onlineKnowledge: OrionKnowledgeItem[] = [];
          if (
            this.externalSearchEnabled() &&
            localKnowledge.length < this.retrievalLimit &&
            shouldSearchOnline(normalized)
          ) {
            try {
              onlineKnowledge = await this.searchProvider.search(
                normalized,
                this.retrievalLimit - localKnowledge.length
              );
            } catch {
              onlineKnowledge = [];
            }
          }

          const mergedSources = new Set<string>();
          knowledge = [...localKnowledge, ...onlineKnowledge]
            .filter((item) => {
              if (!item.title.trim() || !item.content.trim()) return false;
              const id = normalizeKnowledgeIdentity(item);
              if (mergedSources.has(id)) return false;
              mergedSources.add(id);
              return true;
            })
            .slice(0, this.retrievalLimit);

          if (this.allowRetrievedKnowledgePersistence()) {
            const persistedKeys = new Set(localKnowledge.map(normalizeKnowledgeIdentity));
            const onlineSet = new Set(onlineKnowledge);
            for (const item of knowledge) {
              if (onlineSet.has(item)) {
                const id = normalizeKnowledgeIdentity(item);
                if (!persistedKeys.has(id)) {
                  persistedKeys.add(id);
                  try {
                    this.saveKnowledge(item);
                  } catch {
                    // Retrieval remains available even if explicitly approved caching fails.
                  }
                }
              }
            }
          }

          return {
            success: true,
            content: `context_ready;memories=${memories.length};knowledge=${knowledge.length}`,
          };
        },
        'response-generation': async (taskContext) => {
          const retrieval = taskContext.dependencyResults['retrieve-context'];
          if (retrieval?.state !== OrionAgentTaskState.SUCCESS) {
            return { success: false, content: '', retryable: false };
          }
          this.markModelGatewayBusy();
          try {
            modelState.result = await this.modelGateway.generate({
              userMessage: normalized,
              conversation: conversationContext,
              memories,
              knowledge,
              languageHint: 'fr',
              maxOutputCharacters: 12_000,
            });
            return {
              success: true,
              content: modelState.result?.answer.trim() ? 'model_response_ready' : 'model_unavailable',
            };
          } catch {
            providerFailed = true;
            return { success: false, content: '', retryable: false };
          } finally {
            this.markModelGatewayReady(Boolean(modelState.result?.answer.trim()));
          }
        },
      },
      { maxAttempts: 1 }
    );

    const orchestration = await conversationMaster.execute(normalized, {
      tasks: [
        {
          id: 'retrieve-context',
          agentId: 'context-retrieval',
          instruction: 'Récupérer le contexte conversationnel, la mémoire et les connaissances utiles.',
        },
        {
          id: 'generate-response',
          agentId: 'response-generation',
          instruction: 'Produire la réponse à partir du contexte validé.',
          dependsOn: ['retrieve-context'],
        },
      ],
    });

    if (!orchestration.success) {
      return {
        text: providerFailed
          ? "Le moteur d'intelligence ORION a rencontré une erreur. Votre demande n'a pas été traitée par un modèle."
          : "L'orchestration conversationnelle ORION n'a pas pu terminer les étapes requises.",
        state: OrionReplyState.PROVIDER_ERROR,
        references: knowledge,
      };
    }

    const result = modelState.result;
    if (!result || !result.answer.trim()) {
      return {
        text: this.fallbackResponse(normalized, memories, knowledge),
        state: OrionReplyState.MODEL_UNAVAILABLE,
        references: knowledge,
      };
    }

    return {
      text: result.answer.trim().slice(0, 12_000),
      state: OrionReplyState.MODEL_ANSWER,
      provider: result.provider,
      model: result.model,
      references: knowledge,
    };
  }

  private boundConversation(turns: OrionConversationTurn[]): OrionConversationTurn[] {
    const selected = turns.slice(-this.maxHistoryMessages);
    let remaining = this.maxContextCharacters;
    const bounded: OrionConversationTurn[] = [];

    for (let i = 0; i < selected.length; i++) {
      const turnsLeft = selected.length - i;
      if (remaining <= 0) break;
      const fairShare = Math.floor((remaining + turnsLeft - 1) / turnsLeft);
      const content = selected[i].content
        .trim()
        .slice(0, this.maxCharactersPerMessage)
        .slice(0, fairShare);
      if (content.length > 0) {
        bounded.push({ role: selected[i].role, content });
        remaining -= content.length;
      }
    }

    return bounded;
  }

  private fallbackResponse(
    message: string,
    memories: OrionKnowledgeItem[],
    knowledge: OrionKnowledgeItem[]
  ): string {
    if (/bonjour|bonsoir/i.test(message)) {
      return `Bonjour. Je suis ORION (${ORION_IDENTITY}). ${ORION_MOTTO} Mon orchestrateur central CORE est actif, mais aucun modèle linguistique local n'est actuellement connecté.`;
    }
    const base =
      "J'ai reçu votre demande. Le CORE ORION peut préparer le contexte et consulter ses dépôts, mais aucun modèle d'intelligence n'est actuellement connecté pour produire une réponse complète.";
    const summaryParts: string[] = [];
    if (memories.length > 0) {
      summaryParts.push(
        `Mémoires locales trouvées (${memories.length}) : ${memories
          .map((m) => m.content)
          .slice(0, 2)
          .join(' / ')}`
      );
    }
    if (knowledge.length > 0) {
      summaryParts.push(
        `Connaissances associées (${knowledge.length}) : ${knowledge
          .map((k) => `${k.title} — ${k.content.slice(0, 180)}`)
          .slice(0, 2)
          .join('\n')}`
      );
    }
    return summaryParts.length > 0 ? `${base}\n\n${summaryParts.join('\n\n')}` : base;
  }
}
