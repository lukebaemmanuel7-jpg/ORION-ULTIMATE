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
  MISSING_MAIN_DOMAINS_REPORT,
  OFFICIAL_14_SUB_CAPABILITIES,
  OFFICIAL_FUNCTIONAL_FAMILIES,
  OFFICIAL_FUNCTIONAL_GROUPINGS,
  OFFICIAL_HISTORICAL_GAP_SHEETS,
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
    this.lifecycleManager.register('main-domains-32', '32 domaines principaux', 'domain', 'ABSENT');
    this.lifecycleManager.register('kiwix-zim', 'Bibliothèque Kiwix / ZIM', 'adapter', 'NON_INSTALLE');
  }

  getArchitectureOverview() {
    const mainDomainDefinitionStatus = this.mainDomainRegistry.getSnapshot();
    const mainDomainSlots32 = MISSING_MAIN_DOMAINS_REPORT.slots.map((slot) => {
      const definition = this.mainDomainRegistry.get(slot.id);
      return {
        ...slot,
        officialName: definition?.officialName ?? slot.officialName,
        familyId: definition?.familyId ?? null,
        status: definition ? 'SPECIFICATION_RECOVERED' : slot.status,
        definitionStatus: definition ? 'SPECIFICATION_RECOVERED' : 'MISSING',
      };
    });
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
      scenarioCoverage: ORION_SCENARIO_COVERAGE,
      exceptionCoverage: ORION_EXCEPTION_COVERAGE,
      scenarioCoverageSummary: getOrionScenarioCoverageSummary(),
      externalResourceSlots: EXTERNAL_RESOURCE_SLOTS,
      missingMainDomains: {
        ...MISSING_MAIN_DOMAINS_REPORT,
        recoveredCount: mainDomainDefinitionStatus.specificationsRecovered,
        slots: mainDomainSlots32,
      },
      mainDomainDefinitions: this.mainDomainRegistry.list(),
      mainDomainDefinitionStatus,
      mainDomainSlots32,
      historicalGapSheets: OFFICIAL_HISTORICAL_GAP_SHEETS,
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
      hasDomains: probe.hasDomains ?? true,
      hasGroups: probe.hasGroups ?? true,
      hasMemorySpaces: probe.hasMemorySpaces ?? true,
      hasBackupSupport: probe.hasBackupSupport ?? Boolean(this.domainContextProvider().hasBackup),
    };
    this.syncQwenLifecycleFromProbe(normalizedProbe);
    return verifyConnectionRegistry(normalizedProbe);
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
    // Activate transversal group 9 (Connaissances spécialisées et sciences) during domain execution
    this.groupsManager.activateGroup(9);
    try {
      const mergedCtx: OrionDomainContext = {
        ...this.domainContextProvider(),
        ...ctxOverride,
      };
      const result = this.domainsEngine.invoke(id, input, mergedCtx);
      this.recordAudit('specialized-domain', result.ok ? 'SUCCESS' : 'ERROR', `orion-domain:${id}`);
      return result;
    } finally {
      this.groupsManager.suspendGroup(9);
    }
  }

  listTransversalGroups(): OrionTransversalGroup[] {
    return this.groupsManager.listGroups();
  }

  getSensors(): OrionSensorState {
    return this.groupsManager.getSensors();
  }

  setSensor(sensor: 'camera' | 'microphone', enabled: boolean, explicitUserConsent: boolean) {
    return this.groupsManager.setSensor(sensor, enabled, explicitUserConsent);
  }

  activateTransversalGroup(id: number, explicitUserConsent = false) {
    return this.groupsManager.activateGroup(id, { explicitUserConsent });
  }

  suspendTransversalGroup(id: number) {
    return this.groupsManager.suspendGroup(id);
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

    // Deterministic specialized domain routing under CORE authority (10 official domains).
    this.groupsManager.activateGroup(9);
    let domainResult: OrionDomainResult | null = null;
    try {
      domainResult = this.domainsEngine.tryHandleNaturalPrompt(normalized, this.domainContextProvider());
    } finally {
      this.groupsManager.suspendGroup(9);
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
