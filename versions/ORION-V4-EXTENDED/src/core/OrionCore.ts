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
  OrionMemorySpacePolicy,
  OrionMemorySpacesManager,
} from './OrionMemorySpaces';
import {
  EXTERNAL_RESOURCE_SLOTS,
  FIFTY_CAPABILITIES_SECTIONS,
  OFFICIAL_14_SUB_CAPABILITIES,
  OFFICIAL_FUNCTIONAL_FAMILIES,
  OFFICIAL_FUNCTIONAL_GROUPINGS,
  ORION_HISTORICAL_SOURCE_GAPS,
  OFFICIAL_INTERNAL_ROLES,
  OrionConnectionProbe,
  OrionConnectionRecord,
  OrionLifecycleManager,
  verifyConnectionRegistry,
} from './OrionArchitectureRegistry';
import {
  OrionResourceGuard,
  ResourceEvaluation,
  ResourceSnapshot,
} from './OrionResourceGuard';
import { OrionKiwixLibrary } from './OrionKiwixLibrary';
import { OrionMainDomainRegistry } from './OrionMainDomainRegistry';
import {
  OrionMainDomainRuntime,
  type OrionMainDomainHandler,
  type OrionMainDomainPermissionCheck,
  type OrionMainDomainPipelineStep,
  type OrionMainDomainPipelineResult,
  type OrionMainDomainExecutionResult,
} from './OrionMainDomainRuntime';
import { searchDocumentPassagesHybrid } from './OrionRagIndex';
import { ORION_PHASE1_CAPABILITIES, ORION_PHASE2_SUBCAPABILITIES, getOrionCapabilityTraceabilitySummary } from './OrionCapabilityTraceability';
import { ORION_SCENARIO_COVERAGE, ORION_EXCEPTION_COVERAGE, getOrionScenarioCoverageSummary } from './OrionScenarioCoverage';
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
} from './types';

export const ORION_IDENTITY = 'Omniscient Responsive Information & Operations Network';
export const ORION_MOTTO = 'Comprendre. Anticiper. Analyser. Agir.';

export interface OrionCoreAuditEntry {
  timestampMillis: number;
  route:
    | 'deterministic-thoth'
    | 'specialized-domain'
    | 'conversation-pipeline'
    | 'orchestrated-mission'
    | 'rejected';
  outcome: 'SUCCESS' | 'BUSY' | 'ERROR' | 'UNAVAILABLE' | 'EMPTY';
  provider: string | null;
}

export interface OrionPillarStatus {
  id: 'security' | 'continuity' | 'privacy' | 'resilience' | 'resources' | 'governance';
  label: string;
  healthy: boolean;
  detail: string;
}

export interface OrionCapabilityExecutionResult {
  ok: boolean;
  phase: 1 | 2;
  capabilityId: number;
  label: string;
  module: 'language' | 'context' | 'adaptation' | 'reasoning' | 'response';
  route: 'deterministic-thoth' | 'specialized-domain' | 'conversation-pipeline' | 'unavailable';
  output: string;
  provider: string | null;
  errorCode?: string;
}

function resolveCapabilityModule(phase: 1 | 2, id: number): OrionCapabilityExecutionResult['module'] {
  if (phase === 1) {
    if (id >= 1 && id <= 11) return 'language';
    if (id >= 12 && id <= 18) return 'context';
    if (id === 19 || (id >= 48 && id <= 50)) return 'adaptation';
    if ((id >= 20 && id <= 32) || (id >= 43 && id <= 47)) return 'reasoning';
    return 'response';
  }
  if (id <= 3) return 'language';
  if (id === 4) return 'context';
  if (id >= 5 && id <= 10) return 'reasoning';
  if (id === 11) return 'adaptation';
  if (id === 12) return 'language';
  if (id === 13) return 'response';
  return 'reasoning';
}

const CAPABILITY_MODULE_INSTRUCTIONS: Record<OrionCapabilityExecutionResult['module'], string> = {
  language: 'Module LANGAGE : identifie la demande, son intention et ses nuances avant de répondre.',
  context: 'Module CONTEXTE : exploite uniquement le contexte conversationnel fourni et signale toute référence non résolue.',
  adaptation: 'Module ADAPTATION : adapte la forme à la demande sans créer ni modifier de préférence durable.',
  reasoning: 'Module RAISONNEMENT : décompose le problème, vérifie les hypothèses et distingue faits, calculs et incertitudes.',
  response: 'Module RÉPONSE : produis une réponse structurée, proportionnée et explicite sur ses limites.',
};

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
  private readonly searchProvider: OrionSearchProvider;
  private readonly masterAgent: OrionMasterAgent;
  private readonly externalSearchEnabled: () => boolean;
  private readonly maxHistoryMessages = 24;
  private readonly maxCharactersPerMessage = 1600;
  private readonly maxContextCharacters = 8000;
  private readonly retrievalLimit = 5;
  private readonly maxAuditEntries = 60;
  private readonly auditLog: OrionCoreAuditEntry[] = [];
  private readonly domainsEngine = new OrionSpecializedDomainEngine();
  private readonly groupsManager = new OrionTransversalGroupsManager();
  private readonly memorySpaces = new OrionMemorySpacesManager();
  private readonly lifecycleManager = new OrionLifecycleManager();
  private readonly resourceGuard = new OrionResourceGuard();
  private readonly kiwixLibrary = new OrionKiwixLibrary();
  private readonly mainDomainRegistry: OrionMainDomainRegistry;
  private readonly mainDomainRuntime: OrionMainDomainRuntime;
  private readonly embedKnowledge?: (texts: string[]) => Promise<number[][] | null>;
  private readonly domainContextProvider: () => OrionDomainContext;
  private activeCalls = 0;
  private waitingCalls = 0;
  private sequentialTail: Promise<void> = Promise.resolve();

  constructor(params: {
    modelGateway: OrionModelGateway;
    searchMemory: (query: string, limit: number) => OrionKnowledgeItem[];
    searchLocalKnowledge: (query: string, limit: number) => OrionKnowledgeItem[];
    saveKnowledge: (item: OrionKnowledgeItem) => boolean;
    searchProvider: OrionSearchProvider;
    masterAgent: OrionMasterAgent;
    externalSearchEnabled?: () => boolean;
    domainContextProvider?: () => OrionDomainContext;
    embedKnowledge?: (texts: string[]) => Promise<number[][] | null>;
    mainDomainRegistry?: OrionMainDomainRegistry;
  }) {
    this.modelGateway = params.modelGateway;
    this.searchMemory = params.searchMemory;
    this.searchLocalKnowledge = params.searchLocalKnowledge;
    // Search results remain transient; durable knowledge writes require explicit user approval.
    void params.saveKnowledge;
    this.searchProvider = params.searchProvider;
    this.masterAgent = params.masterAgent;
    this.externalSearchEnabled = params.externalSearchEnabled ?? (() => true);
    this.domainContextProvider = params.domainContextProvider ?? (() => ({}));
    this.embedKnowledge = params.embedKnowledge;
    this.mainDomainRegistry = params.mainDomainRegistry ?? new OrionMainDomainRegistry();

    this.lifecycleManager.register('orion-core', 'ORION-CORE', 'core', 'ACTIF');
    this.lifecycleManager.register('engine-thoth', 'Moteur scientifique Thoth', 'engine', 'PRET');
    this.lifecycleManager.register('engine-qwen', 'Passerelle Qwen / llama-server', 'adapter', 'INDISPONIBLE');
    this.lifecycleManager.register('memory-spaces', '6 espaces mémoire', 'memory', 'ACTIF');
    this.lifecycleManager.register('specialized-domains', '10 domaines spécialisés', 'domain', 'PRET');
    this.lifecycleManager.register('transversal-groups', '12 groupes transversaux', 'group', 'ACTIF');
    this.lifecycleManager.register('main-domains-32', '32 domaines principaux', 'domain', 'EN_ATTENTE');
    this.lifecycleManager.register('kiwix-zim', 'Bibliothèque Kiwix / ZIM', 'adapter', 'NON_INSTALLE');
    this.mainDomainRuntime = new OrionMainDomainRuntime(this.mainDomainRegistry, this.lifecycleManager);
    for (const domain of this.domainsEngine.listDomains()) {
      this.lifecycleManager.register(`domain:${domain.id}`, domain.name, 'domain', 'PRET');
    }
    for (const group of this.groupsManager.listGroups()) {
      const initialState = group.classification === 'A'
        ? 'ACTIF'
        : group.classification === 'B'
          ? 'PRET'
          : 'SUSPENDU';
      this.lifecycleManager.register(`group:${group.id}`, group.name, 'group', initialState);
    }
  }

  getArchitectureOverview() {
    const mainDomainDefinitionStatus = this.mainDomainRegistry.getSnapshot();
    return {
      families: OFFICIAL_FUNCTIONAL_FAMILIES,
      groupings: OFFICIAL_FUNCTIONAL_GROUPINGS,
      roles: OFFICIAL_INTERNAL_ROLES,
      subCapabilities14: OFFICIAL_14_SUB_CAPABILITIES,
      fiftyCapabilitiesSections: FIFTY_CAPABILITIES_SECTIONS,
      capabilityTraceability: {
        phase1: ORION_PHASE1_CAPABILITIES,
        phase2: ORION_PHASE2_SUBCAPABILITIES,
        summary: getOrionCapabilityTraceabilitySummary(),
      },
      capabilityExecution: {
        phase1: ORION_PHASE1_CAPABILITIES.length,
        phase2: ORION_PHASE2_SUBCAPABILITIES.length,
        totalDispatchable: ORION_PHASE1_CAPABILITIES.length + ORION_PHASE2_SUBCAPABILITIES.length,
        entryPoint: 'OrionCore.executeCapability',
        modules: ['language', 'context', 'adaptation', 'reasoning', 'response'],
        validationStatus: 'NOT_VALIDATED',
      },
      scenarioCoverage: ORION_SCENARIO_COVERAGE,
      exceptionCoverage: ORION_EXCEPTION_COVERAGE,
      scenarioCoverageSummary: getOrionScenarioCoverageSummary(),
      externalResourceSlots: EXTERNAL_RESOURCE_SLOTS,
      mainDomainDefinitions: this.mainDomainRegistry.list(),
      mainDomainDefinitionStatus,
      mainDomainRuntime: this.mainDomainRuntime.getSnapshot(),
      historicalSourceGaps: ORION_HISTORICAL_SOURCE_GAPS,
      lifecycle: this.lifecycleManager.list(),
    };
  }

  private syncQwenLifecycleFromProbe(probe: OrionConnectionProbe): void {
    const target = probe.modelReachable ? 'ACTIF' : probe.bridgeReachable ? 'EN_ATTENTE' : 'INDISPONIBLE';
    this.lifecycleManager.transitionTo('engine-qwen', target);
  }

  verifyConnections(probe: Partial<OrionConnectionProbe>): OrionConnectionRecord[] {
    const normalizedProbe: OrionConnectionProbe = {
      bridgeReachable: probe.bridgeReachable ?? false,
      modelReachable: probe.modelReachable ?? false,
      externalSearchEnabled: probe.externalSearchEnabled ?? this.externalSearchEnabled(),
      personalMemoryEnabled: probe.personalMemoryEnabled ?? this.domainContextProvider().personalMemoryEnabled ?? false,
      hasDomains: probe.hasDomains ?? this.domainsEngine.listDomains().length === 10,
      hasMainDomains: this.mainDomainRuntime.getSnapshot().executableDomains === 32,
      hasGroups: probe.hasGroups ?? this.groupsManager.listGroups().length === 12,
      hasMemorySpaces: probe.hasMemorySpaces ?? this.memorySpaces.listPolicies().length === 6,
      hasBackupSupport: probe.hasBackupSupport ?? Boolean(this.domainContextProvider().hasBackup),
    };
    this.syncQwenLifecycleFromProbe(normalizedProbe);
    return verifyConnectionRegistry(normalizedProbe);
  }


  /** Register an executable adapter only for a source-verified official domain definition. */
  registerMainDomainHandler(
    id: string,
    handler: OrionMainDomainHandler,
    authorize: OrionMainDomainPermissionCheck
  ): { ok: boolean; reason?: string } {
    return this.mainDomainRuntime.registerHandler(id, handler, authorize);
  }

  getMainDomainRuntimeSnapshot() {
    return this.mainDomainRuntime.getSnapshot();
  }

  recoverMainDomain(
    id: string,
    healthCheck: (definition: import('./OrionMainDomainRegistry').OrionMainDomainDefinition) => boolean | Promise<boolean>
  ): Promise<{ ok: boolean; reason?: string }> {
    return this.mainDomainRuntime.recover(id, healthCheck);
  }

  async invokeMainDomain(
    id: string,
    input: Record<string, unknown>,
    signal?: AbortSignal
  ): Promise<OrionMainDomainExecutionResult> {
    const result = await this.executeMainDomainPipeline(
      [{ stepId: 'main-domain-call', domainId: id, input }],
      signal
    );
    return result.results['main-domain-call'] ?? {
      ok: false,
      domainId: id,
      errorCode: result.errorCode ?? 'MAIN_DOMAIN_PIPELINE_FAILED',
    };
  }

  /** Sequential CORE-owned pipeline for source-verified main domains. */
  async executeMainDomainPipeline(
    steps: readonly OrionMainDomainPipelineStep[],
    signal?: AbortSignal
  ): Promise<OrionMainDomainPipelineResult> {
    if (signal?.aborted) {
      return { success: false, results: {}, executionOrder: [], errorCode: 'CANCELLED' };
    }

    let waitForTurn: Promise<void> | null = null;
    if (this.activeCalls === 0) {
      this.activeCalls = 1;
    } else if (this.waitingCalls === 0) {
      this.waitingCalls = 1;
      waitForTurn = this.sequentialTail;
    } else {
      this.recordAudit('rejected', 'BUSY', 'main-domain-pipeline');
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

    try {
      const result = await this.mainDomainRuntime.executePipeline(steps, signal);
      this.recordAudit(
        'orchestrated-mission',
        result.success ? 'SUCCESS' : 'ERROR',
        'main-domain-pipeline'
      );
      return result;
    } finally {
      if (this.waitingCalls === 0) this.activeCalls = 0;
      release();
    }
  }

  /** Executes one of the 50 Phase-1 or 14 Phase-2 requirements through CORE. */
  async executeCapability(
    phase: 1 | 2,
    capabilityId: number,
    request: string,
    conversation: OrionConversationTurn[] = []
  ): Promise<OrionCapabilityExecutionResult> {
    const catalogue = phase === 1 ? ORION_PHASE1_CAPABILITIES : ORION_PHASE2_SUBCAPABILITIES;
    const capability = catalogue.find((item) => item.id === capabilityId);
    if (!capability) {
      return {
        ok: false, phase, capabilityId, label: 'Capacité inconnue', module: 'reasoning',
        route: 'unavailable', output: '', provider: null, errorCode: 'UNKNOWN_CAPABILITY',
      };
    }
    if (!request.trim() || request.length > 8000) {
      return {
        ok: false, phase, capabilityId, label: capability.label, module: resolveCapabilityModule(phase, capabilityId),
        route: 'unavailable', output: '', provider: null, errorCode: 'INVALID_CAPABILITY_REQUEST',
      };
    }

    const module = resolveCapabilityModule(phase, capabilityId);

    if (phase === 1 && capabilityId >= 21 && capabilityId <= 32) {
      const deterministic = trySolveDeterministically(request);
      if (deterministic) {
        this.recordAudit('deterministic-thoth', 'SUCCESS', `capability:${phase}:${capabilityId}`);
        return {
          ok: true, phase, capabilityId, label: capability.label, module,
          route: 'deterministic-thoth', output: deterministic.answer,
          provider: 'orion-thoth-deterministic',
        };
      }
    }

    const reply = await this.respond(
      [
        `Capacité ORION Phase ${phase} — ${capabilityId} : ${capability.label}.`,
        CAPABILITY_MODULE_INSTRUCTIONS[module],
        'Traite la demande par le circuit normal de CORE. Ne prétends pas exécuter une action externe et ne mémorise rien durablement.',
        `Demande : ${request.trim()}`,
      ].join('\n'),
      conversation
    );
    return {
      ok: reply.state === OrionReplyState.MODEL_ANSWER,
      phase,
      capabilityId,
      label: capability.label,
      module,
      route: reply.state !== OrionReplyState.MODEL_ANSWER
        ? 'unavailable'
        : reply.provider === 'orion-thoth-deterministic'
          ? 'deterministic-thoth'
          : reply.provider?.startsWith('orion-domain:')
            ? 'specialized-domain'
            : 'conversation-pipeline',
      output: reply.text,
      provider: reply.provider ?? null,
      ...(reply.state === OrionReplyState.MODEL_ANSWER ? {} : { errorCode: reply.state }),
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
    return this.resourceGuard.evaluateCurrentEnvironment({
      activeHeavyTasks: this.activeCalls,
      waitingHeavyTasks: this.waitingCalls,
      ...overrides,
    });
  }

  listSpecializedDomains(): OrionSpecializedDomainDescriptor[] {
    return this.domainsEngine.listDomains();
  }

  invokeDomain(
    id: OrionSpecializedDomainId,
    input: Record<string, unknown>,
    ctxOverride?: OrionDomainContext
  ): OrionDomainResult {
    const descriptor = this.domainsEngine.getDomain(id);
    if (!descriptor) {
      return {
        domainId: id,
        domainName: id,
        ok: false,
        summary: 'Domaine spécialisé inconnu.',
        warnings: [],
        errorCode: 'UNKNOWN_SPECIALIZED_DOMAIN',
        requiresQwen: false,
        deterministic: true,
        returnedToIdle: true,
      };
    }

    const domainComponentId = `domain:${id}`;
    const lifecycleRecord = this.lifecycleManager.get(domainComponentId);
    if (!lifecycleRecord || lifecycleRecord.state !== 'PRET') {
      return {
        domainId: id,
        domainName: descriptor.name,
        ok: false,
        summary: lifecycleRecord?.state === 'EN_ERREUR'
          ? 'Le domaine est en erreur et exige une récupération contrôlée.'
          : 'Le cycle de vie du domaine ne permet pas son activation.',
        warnings: [],
        errorCode: lifecycleRecord?.state === 'EN_ERREUR'
          ? 'SPECIALIZED_DOMAIN_RECOVERY_REQUIRED'
          : 'SPECIALIZED_DOMAIN_LIFECYCLE_NOT_READY',
        requiresQwen: descriptor.requiresQwenForDeepAnalysis,
        deterministic: true,
        returnedToIdle: true,
      };
    }

    const groupActivation = this.activateTransversalGroup(9);
    if (!groupActivation.ok) {
      return {
        domainId: id,
        domainName: descriptor.name,
        ok: false,
        summary: groupActivation.reason ?? 'Groupe transversal spécialisé indisponible.',
        warnings: [],
        errorCode: 'SPECIALIST_GROUP_UNAVAILABLE',
        requiresQwen: descriptor.requiresQwenForDeepAnalysis,
        deterministic: true,
        returnedToIdle: true,
      };
    }

    const lifecycleActivation = this.lifecycleManager.transition(domainComponentId, 'ACTIF');
    if (!lifecycleActivation.ok) {
      this.suspendTransversalGroup(9);
      return {
        domainId: id,
        domainName: descriptor.name,
        ok: false,
        summary: lifecycleActivation.reason ?? 'Cycle de vie du domaine indisponible.',
        warnings: [],
        errorCode: 'SPECIALIZED_DOMAIN_LIFECYCLE_UNAVAILABLE',
        requiresQwen: descriptor.requiresQwenForDeepAnalysis,
        deterministic: true,
        returnedToIdle: true,
      };
    }

    try {
      const mergedCtx: OrionDomainContext = {
        ...this.domainContextProvider(),
        ...ctxOverride,
      };
      const result = this.domainsEngine.invoke(id, input, mergedCtx);
      if (!result.ok && result.errorCode === 'DOMAIN_EXCEPTION') {
        this.lifecycleManager.transition(domainComponentId, 'EN_ERREUR', 'SPECIALIZED_DOMAIN_EXCEPTION');
      }
      this.recordAudit('specialized-domain', result.ok ? 'SUCCESS' : 'ERROR', `orion-domain:${id}`);
      return result;
    } catch {
      this.lifecycleManager.transition(domainComponentId, 'EN_ERREUR', 'SPECIALIZED_DOMAIN_UNEXPECTED_FAILURE');
      this.recordAudit('specialized-domain', 'ERROR', `orion-domain:${id}`);
      return {
        domainId: id,
        domainName: descriptor.name,
        ok: false,
        summary: 'Échec isolé du domaine spécialisé.',
        warnings: [],
        errorCode: 'SPECIALIZED_DOMAIN_UNEXPECTED_FAILURE',
        requiresQwen: descriptor.requiresQwenForDeepAnalysis,
        deterministic: true,
        returnedToIdle: true,
      };
    } finally {
      if (this.lifecycleManager.get(domainComponentId)?.state === 'ACTIF') {
        this.lifecycleManager.transition(domainComponentId, 'PRET');
      }
      this.suspendTransversalGroup(9);
    }
  }

  listTransversalGroups(): OrionTransversalGroup[] {
    return this.groupsManager.listGroups();
  }

  /** Recover a failed specialized domain only after a successful health check. */
  async recoverSpecializedDomain(
    id: OrionSpecializedDomainId,
    healthCheck: (domain: OrionSpecializedDomainDescriptor) => boolean | Promise<boolean>
  ): Promise<{ ok: boolean; reason?: string }> {
    const descriptor = this.domainsEngine.getDomain(id);
    if (!descriptor) return { ok: false, reason: 'UNKNOWN_SPECIALIZED_DOMAIN' };
    const componentId = `domain:${id}`;
    const current = this.lifecycleManager.get(componentId);
    if (!current || (current.state !== 'EN_ERREUR' && current.state !== 'INDISPONIBLE')) {
      return { ok: false, reason: 'SPECIALIZED_DOMAIN_NOT_IN_RECOVERABLE_STATE' };
    }

    let healthy = false;
    try {
      healthy = await healthCheck(descriptor);
    } catch {
      healthy = false;
    }
    if (!healthy) return { ok: false, reason: 'SPECIALIZED_DOMAIN_HEALTH_CHECK_FAILED' };

    const recovering = this.lifecycleManager.transitionTo(componentId, 'EN_RECUPERATION');
    if (!recovering.ok) return { ok: false, reason: recovering.reason ?? 'SPECIALIZED_DOMAIN_RECOVERY_FAILED' };
    const ready = this.lifecycleManager.transitionTo(componentId, 'PRET');
    if (!ready.ok) return { ok: false, reason: ready.reason ?? 'SPECIALIZED_DOMAIN_RECOVERY_INCOMPLETE' };
    return { ok: true };
  }

  getSensors(): OrionSensorState {
    return this.groupsManager.getSensors();
  }

  setSensor(sensor: 'camera' | 'microphone', enabled: boolean, explicitUserConsent: boolean) {
    if (enabled && this.groupsManager.listGroups().find((group) => group.id === 7)?.state !== 'ACTIVE') {
      return {
        ok: false,
        reason: 'Le groupe de perception 7 doit être activé explicitement avant tout capteur.',
      };
    }
    return this.groupsManager.setSensor(sensor, enabled, explicitUserConsent);
  }

  activateTransversalGroup(id: number, explicitUserConsent = false) {
    const current = this.lifecycleManager.get(`group:${id}`);
    if (!current) return { ok: false, reason: 'GROUP_LIFECYCLE_RECORD_MISSING' };
    if (current.state === 'EN_ERREUR' || current.state === 'INDISPONIBLE' || current.state === 'ARRETE') {
      return { ok: false, reason: 'GROUP_RECOVERY_REQUIRED' };
    }

    const result = this.groupsManager.activateGroup(id, { explicitUserConsent });
    if (result.ok && result.group && result.group.classification !== 'A' && current.state !== 'ACTIF') {
      const lifecycle = this.lifecycleManager.transition(`group:${id}`, 'ACTIF');
      if (!lifecycle.ok) {
        this.groupsManager.suspendGroup(id);
        return { ok: false, reason: lifecycle.reason ?? 'GROUP_LIFECYCLE_UNAVAILABLE' };
      }
    }
    return result;
  }

  suspendTransversalGroup(id: number) {
    const current = this.lifecycleManager.get(`group:${id}`);
    if (!current) return { ok: false, reason: 'GROUP_LIFECYCLE_RECORD_MISSING' };
    if (current.state === 'EN_ERREUR' || current.state === 'INDISPONIBLE' || current.state === 'ARRETE') {
      return { ok: false, reason: 'GROUP_RECOVERY_REQUIRED' };
    }

    const result = this.groupsManager.suspendGroup(id);
    if (result.ok && result.group) {
      if (id === 7) {
        this.groupsManager.setSensor('camera', false, false);
        this.groupsManager.setSensor('microphone', false, false);
      }
      const target = result.group.classification === 'B' ? 'PRET' : 'SUSPENDU';
      if (current.state !== target) this.lifecycleManager.transition(`group:${id}`, target);
    }
    return result;
  }

  listMemorySpacePolicies(): OrionMemorySpacePolicy[] {
    return this.memorySpaces.listPolicies();
  }

  getMemorySpacesManager(): OrionMemorySpacesManager {
    return this.memorySpaces;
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

  getInteractionRules(): Array<{ id: number; title: string; enforcedBy: string }> {
    return [
      { id: 1, title: 'Circuit central d’exécution CORE', enforcedBy: 'OrionCore.respond / invokeDomain' },
      { id: 2, title: 'Coopération multi-domaines', enforcedBy: 'OrionMasterAgent DAG' },
      { id: 3, title: 'Partage selon les permissions', enforcedBy: 'OrionMemorySpaces + consentements' },
      { id: 4, title: 'Arbitrage des conflits', enforcedBy: 'OrionIntelligentMemory (détection contradictions)' },
      { id: 5, title: 'Isolation des erreurs et repli', enforcedBy: 'try/finally IDLE + fallback CORE' },
      { id: 6, title: 'Priorité et ressources', enforcedBy: 'File séquentielle 1 active / 1 en attente' },
      { id: 7, title: 'Contrôle des actions externes', enforcedBy: 'Passerelle loopback + consentement recherche' },
      { id: 8, title: 'Communication et traçabilité', enforcedBy: 'Journal d’audit sans texte utilisateur' },
      { id: 9, title: 'Apprentissage contrôlé', enforcedBy: 'Mémoire expérientielle explicite' },
      { id: 10, title: 'Continuité et récupération', enforcedBy: 'Sauvegarde chiffrée ORIONBK1 + orion-recover' },
    ];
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
    const plan = buildAgentPlan(originalRequest);
    const result = await this.masterAgent.execute(originalRequest.trim(), plan, options);
    this.recordAudit('orchestrated-mission', result.success ? 'SUCCESS' : 'ERROR', 'orion-master-agent');
    return result;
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

    // Deterministic specialized-domain routing passes through the same CORE lifecycle gate as direct calls.
    const domainRequest = this.domainsEngine.matchNaturalPrompt(normalized);
    if (domainRequest) {
      const domainResult = this.invokeDomain(domainRequest.id, domainRequest.input);
      return {
        text: domainResult.summary,
        state: domainResult.ok ? OrionReplyState.MODEL_ANSWER : OrionReplyState.PROVIDER_ERROR,
        provider: `orion-domain:${domainResult.domainId}`,
        model: domainResult.domainName,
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
            localKnowledge = this.searchLocalKnowledge(normalized, this.embedKnowledge ? 10 : this.retrievalLimit).filter(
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

          if (this.embedKnowledge && localKnowledge.length > 1) {
            try {
              localKnowledge = await searchDocumentPassagesHybrid(
                localKnowledge,
                normalized,
                this.embedKnowledge,
                this.retrievalLimit
              );
            } catch {
              localKnowledge = localKnowledge.slice(0, this.retrievalLimit);
            }
          } else {
            localKnowledge = localKnowledge.slice(0, this.retrievalLimit);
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
