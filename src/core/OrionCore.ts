import { OrionMasterAgent, buildAgentPlan } from './OrionMasterAgent';
import {
  OrionOsceBridgeTransport,
  OrionOsceOrchestrator,
  OrionOsceTaskRequest,
  OrionOsceTaskResult,
  getOrionOsceCatalogSummary,
  trySolveDeterministically,
} from './OrionScienceEngine';
import {
  DOMAIN_TO_TRANSVERSAL_GROUP,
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
  ACTION_RISK_POLICIES,
  DATA_SENSITIVITY_RULES,
  EXTERNAL_RESOURCE_SLOTS,
  FIFTY_CAPABILITIES_SECTIONS,
  MISSING_MAIN_DOMAINS_REPORT,
  OFFICIAL_14_SUB_CAPABILITIES,
  OFFICIAL_FUNCTIONAL_FAMILIES,
  OFFICIAL_FUNCTIONAL_GROUPINGS,
  OFFICIAL_HISTORICAL_GAP_SHEETS,
  OFFICIAL_INTERNAL_ROLES,
  OrionActionRiskLevel,
  OrionConnectionProbe,
  OrionConnectionRecord,
  OrionDataSensitivity,
  OrionLifecycleManager,
  evaluateActionAuthorization,
  verifyConnectionRegistry,
} from './OrionArchitectureRegistry';
import {
  OrionResourceGuard,
  ResourceEvaluation,
  ResourceSnapshot,
} from './OrionResourceGuard';
import { OrionKiwixLibrary } from './OrionKiwixLibrary';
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
    | 'osce-scientific'
    | 'specialized-domain'
    | 'conversation-pipeline'
    | 'orchestrated-mission'
    | 'policy-guard'
    | 'rejected';
  outcome: 'SUCCESS' | 'BUSY' | 'ERROR' | 'UNAVAILABLE' | 'EMPTY' | 'REJECTED';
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
  if (r.requiresGpu && !profile.gpuAvailable) {
    reasons.push('Accélérateur GPU requis');
  }
  if (
    r.minimumGpuVramMb &&
    r.minimumGpuVramMb > 0 &&
    (profile.gpuVramMb ?? 0) < r.minimumGpuVramMb
  ) {
    reasons.push(`VRAM GPU insuffisante (${r.minimumGpuVramMb} Mo requis)`);
  }
  if (r.targetTier && profile.executionTier && r.targetTier !== profile.executionTier) {
    const rank = { mobile_local: 1, desktop_cpu: 2, gpu_workstation: 3, remote_server: 4 };
    if (rank[profile.executionTier] < rank[r.targetTier]) {
      reasons.push(`Palier matériel requis : ${r.targetTier}`);
    }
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
  private readonly externalSearchEnabled: () => boolean;
  private readonly maxHistoryMessages = 24;
  private readonly maxCharactersPerMessage = 1600;
  private readonly maxContextCharacters = 8000;
  private readonly retrievalLimit = 5;
  private readonly maxAuditEntries = 60;
  private readonly auditLog: OrionCoreAuditEntry[] = [];
  private readonly domainsEngine = new OrionSpecializedDomainEngine();
  private readonly osceOrchestrator: OrionOsceOrchestrator;
  private readonly groupsManager = new OrionTransversalGroupsManager();
  private readonly memorySpaces = new OrionMemorySpacesManager();
  private readonly lifecycleManager = new OrionLifecycleManager();
  private readonly resourceGuard = new OrionResourceGuard();
  private readonly kiwixLibrary = new OrionKiwixLibrary();
  private readonly domainContextProvider: () => OrionDomainContext;
  private readonly resourceSnapshotProvider?: () => Partial<ResourceSnapshot>;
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
    resourceSnapshotProvider?: () => Partial<ResourceSnapshot>;
    osceBridgeTransport?: OrionOsceBridgeTransport | null;
  }) {
    this.modelGateway = params.modelGateway;
    this.searchMemory = params.searchMemory;
    this.searchLocalKnowledge = params.searchLocalKnowledge;
    this.saveKnowledge = params.saveKnowledge;
    this.searchProvider = params.searchProvider;
    this.masterAgent = params.masterAgent;
    this.externalSearchEnabled = params.externalSearchEnabled ?? (() => true);
    this.domainContextProvider = params.domainContextProvider ?? (() => ({}));
    this.resourceSnapshotProvider = params.resourceSnapshotProvider;
    this.osceOrchestrator = new OrionOsceOrchestrator(params.osceBridgeTransport ?? null);

    this.lifecycleManager.register('orion-core', 'ORION-CORE', 'core', 'ACTIF');
    this.lifecycleManager.register('engine-thoth', 'Moteur scientifique Thoth', 'engine', 'PRET');
    this.lifecycleManager.register('engine-osce', 'Écosystème scientifique OSCE', 'engine', 'PRET');
    this.lifecycleManager.register('engine-qwen', 'Passerelle Qwen / llama-server', 'adapter', 'INDISPONIBLE');
    this.lifecycleManager.register('memory-spaces', '6 espaces mémoire', 'memory', 'ACTIF');
    this.lifecycleManager.register('specialized-domains', '10 domaines spécialisés', 'domain', 'PRET');
    this.lifecycleManager.register('transversal-groups', '12 groupes transversaux', 'group', 'ACTIF');
    this.lifecycleManager.register('main-domains-32', '32 domaines principaux', 'domain', 'ABSENT');
    this.lifecycleManager.register('kiwix-zim', 'Bibliothèque Kiwix / ZIM', 'adapter', 'NON_INSTALLE');
  }

  getArchitectureOverview() {
    return {
      families: OFFICIAL_FUNCTIONAL_FAMILIES,
      groupings: OFFICIAL_FUNCTIONAL_GROUPINGS,
      roles: OFFICIAL_INTERNAL_ROLES,
      subCapabilities14: OFFICIAL_14_SUB_CAPABILITIES,
      fiftyCapabilitiesSections: FIFTY_CAPABILITIES_SECTIONS,
      externalResourceSlots: EXTERNAL_RESOURCE_SLOTS,
      missingMainDomains: MISSING_MAIN_DOMAINS_REPORT,
      historicalGapSheets: OFFICIAL_HISTORICAL_GAP_SHEETS,
      lifecycle: this.lifecycleManager.list(),
    };
  }

  verifyConnections(probe: Partial<OrionConnectionProbe>): OrionConnectionRecord[] {
    const qwenState = this.lifecycleManager.get('engine-qwen')?.state;
    if (probe.modelReachable) {
      if (qwenState === 'INDISPONIBLE' || qwenState === 'SUSPENDU' || qwenState === 'ARRETE') {
        this.lifecycleManager.transition('engine-qwen', 'PRET');
      }
      this.lifecycleManager.transition('engine-qwen', 'ACTIF');
    } else if (probe.bridgeReachable) {
      if (qwenState === 'INDISPONIBLE' || qwenState === 'SUSPENDU' || qwenState === 'ARRETE') {
        this.lifecycleManager.transition('engine-qwen', 'PRET');
      }
      this.lifecycleManager.transition('engine-qwen', 'EN_ATTENTE');
    } else {
      if (qwenState === 'ACTIF' || qwenState === 'EN_ATTENTE') {
        this.lifecycleManager.transition('engine-qwen', 'PRET');
        this.lifecycleManager.transition('engine-qwen', 'INDISPONIBLE');
      } else if (qwenState === 'PRET') {
        this.lifecycleManager.transition('engine-qwen', 'INDISPONIBLE');
      }
    }
    return verifyConnectionRegistry({
      bridgeReachable: probe.bridgeReachable ?? false,
      modelReachable: probe.modelReachable ?? false,
      osceBridgeReachable: probe.osceBridgeReachable ?? this.osceOrchestrator.isBridgeConfigured(),
      externalSearchEnabled: probe.externalSearchEnabled ?? this.externalSearchEnabled(),
      personalMemoryEnabled: probe.personalMemoryEnabled ?? true,
      hasDomains: true,
      hasGroups: true,
      hasMemorySpaces: true,
      hasBackupSupport: probe.hasBackupSupport ?? true,
    });
  }

  getLifecycleManager(): OrionLifecycleManager {
    return this.lifecycleManager;
  }

  getKiwixLibrary(): OrionKiwixLibrary {
    return this.kiwixLibrary;
  }

  authorizeAction(
    level: OrionActionRiskLevel,
    flags: { explicitConsent?: boolean; confirmed?: boolean } = {}
  ): { allowed: boolean; reason?: string } {
    const policy = ACTION_RISK_POLICIES[level];
    const decision = evaluateActionAuthorization(level, flags);
    if (policy.requiresAudit || !decision.allowed) {
      this.recordAudit('policy-guard', decision.allowed ? 'SUCCESS' : 'REJECTED', `risk:${level}`);
    }
    return decision;
  }

  evaluateDataSensitivity(sensitivity: OrionDataSensitivity) {
    return DATA_SENSITIVITY_RULES[sensitivity];
  }

  setOsceBridgeTransport(transport: OrionOsceBridgeTransport | null): void {
    this.osceOrchestrator.setBridgeTransport(transport);
  }

  getOsceStatus() {
    return {
      ...getOrionOsceCatalogSummary(),
      bridgeConfigured: this.osceOrchestrator.isBridgeConfigured(),
      lifecycleState: this.lifecycleManager.get('engine-osce')?.state ?? 'ABSENT',
    };
  }

  async executeOsceTask(
    request: OrionOsceTaskRequest,
    options?: { timeoutMs?: number; signal?: AbortSignal }
  ): Promise<OrionOsceTaskResult> {
    const auth = this.authorizeAction('analyse', { explicitConsent: true });
    if (!auth.allowed) {
      return {
        ok: false,
        engineUsed: 'core-policy-guard',
        executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
        output: null,
        error: auth.reason ?? 'OSCE_POLICY_DENIED',
        provenance: {
          engineId: 'engine-osce',
          libraryName: 'ORION OSCE',
          pythonPackage: 'none',
          familyName: 'Governance',
          executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
          precision: 'none',
          assumptions: ['Blocked by CORE action authorization policy'],
          coreValidated: false,
          requiresCoreValidation: true,
        },
      };
    }

    const resourcePolicy = this.evaluateCurrentResources(this.resourceSnapshotProvider?.());
    if (resourcePolicy.mode === 'DEGRADED_SAFE') {
      this.recordAudit('osce-scientific', 'UNAVAILABLE', 'resource-guard');
      return {
        ok: false,
        engineUsed: 'core-resource-guard',
        executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
        output: null,
        error: `OSCE_DEFERRED_RESOURCE_GUARD:${resourcePolicy.alerts.join(' ')}`.trim(),
        provenance: {
          engineId: 'engine-osce',
          libraryName: 'ORION OSCE',
          pythonPackage: 'none',
          familyName: 'Governance',
          executionMode: 'LOCAL_DETERMINISTIC_FALLBACK',
          precision: 'none',
          assumptions: ['Deferred by CORE resource guard before execution'],
          coreValidated: false,
          requiresCoreValidation: true,
        },
      };
    }

    const currentState = this.lifecycleManager.get('engine-osce')?.state;
    if (currentState === 'PRET') {
      this.lifecycleManager.transition('engine-osce', 'ACTIF', 'osce-task-start');
    }

    try {
      const rawResult = await this.osceOrchestrator.executeViaBridge(request, options);
      const certified = this.osceOrchestrator.validateAndCertifyResult(rawResult);
      const outcome = certified.ok
        ? 'SUCCESS'
        : certified.provenance.selfCertificationBlocked
          ? 'REJECTED'
          : 'ERROR';
      this.recordAudit('osce-scientific', outcome, certified.engineUsed);
      return certified;
    } finally {
      const afterState = this.lifecycleManager.get('engine-osce')?.state;
      if (afterState === 'ACTIF') {
        this.lifecycleManager.transition('engine-osce', 'PRET', 'osce-task-complete');
      }
    }
  }

  evaluateResources(snapshot: ResourceSnapshot): ResourceEvaluation {
    return this.resourceGuard.evaluate(snapshot);
  }

  evaluateCurrentResources(overrides?: Partial<ResourceSnapshot>): ResourceEvaluation {
    return this.resourceGuard.evaluateCurrentEnvironment({
      activeHeavyTasks: this.activeCalls,
      waitingHeavyTasks: this.waitingCalls,
      ...this.resourceSnapshotProvider?.(),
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
    const groupId = DOMAIN_TO_TRANSVERSAL_GROUP[id] ?? 9;
    const groupInfo = this.groupsManager.listGroups().find((g) => g.id === groupId);
    const shouldToggleGroup = groupInfo && groupInfo.classification !== 'A';
    if (shouldToggleGroup) {
      this.groupsManager.activateGroup(groupId, { explicitUserConsent: true });
    }
    try {
      const mergedCtx: OrionDomainContext = {
        ...this.domainContextProvider(),
        ...ctxOverride,
      };
      const result = this.domainsEngine.invoke(id, input, mergedCtx);
      this.recordAudit('specialized-domain', result.ok ? 'SUCCESS' : 'ERROR', `orion-domain:${id}`);
      return result;
    } finally {
      if (shouldToggleGroup) {
        this.groupsManager.suspendGroup(groupId);
      }
    }
  }

  listTransversalGroups(): OrionTransversalGroup[] {
    return this.groupsManager.listGroups();
  }

  getSensors(): OrionSensorState {
    return this.groupsManager.getSensors();
  }

  setSensor(sensor: 'camera' | 'microphone', enabled: boolean, explicitUserConsent: boolean) {
    if (enabled) {
      const auth = this.authorizeAction('operation_appareil', {
        explicitConsent: explicitUserConsent,
        confirmed: explicitUserConsent,
      });
      if (!auth.allowed) {
        return {
          ok: false,
          reason: `L’activation du capteur ${sensor === 'camera' ? 'caméra' : 'microphone'} exige un consentement explicite de l’utilisateur.`,
        };
      }
    }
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
    const resEval = this.evaluateCurrentResources({
      ...(ctx?.availableRamMb != null ? { availableRamMb: ctx.availableRamMb } : {}),
      ...(ctx?.availableDiskMb != null ? { availableStorageMb: ctx.availableDiskMb } : {}),
    });
    const vaultLocked = !this.memorySpaces.isVaultUnlocked();
    const classAGroups = this.groupsManager
      .listGroups()
      .filter((g) => g.classification === 'A');
    const classAIntact = classAGroups.length === 4 && classAGroups.every((g) => g.state !== 'SUSPENDED');
    const coreActive = this.lifecycleManager.get('orion-core')?.state === 'ACTIF';
    const hasBackup = ctx?.hasBackup === true;

    return [
      {
        id: 'security',
        label: 'Sécurité',
        healthy: vaultLocked && coreActive,
        detail: vaultLocked
          ? 'Transport loopback/HTTPS, politiques de risque, anti-prompt-injection et coffre privé verrouillé.'
          : 'Coffre privé actuellement déverrouillé en session : pensez à le reverrouiller après usage.',
      },
      {
        id: 'continuity',
        label: 'Continuité',
        healthy: hasBackup,
        detail: hasBackup
          ? 'Sauvegardes chiffrées ORIONBK1 vérifiées dans cette session.'
          : 'Aucune sauvegarde chiffrée exportée dans cette session.',
      },
      {
        id: 'privacy',
        label: 'Confidentialité',
        healthy: this.memorySpaces.searchSpace('private_vault', '', 'llm').length === 0,
        detail: `Mémoire personnelle ${ctx?.personalMemoryEnabled === false ? 'désactivée' : 'contrôlée par consentement'}, recherche externe ${ctx?.externalSearchEnabled === false ? 'coupée' : 'sur consentement'}, coffre isolé du LLM.`,
      },
      {
        id: 'resilience',
        label: 'Résilience',
        healthy: classAIntact && this.lifecycleManager.get('engine-thoth')?.state !== 'EN_ERREUR',
        detail: ctx?.modelReachable
          ? 'Passerelle Qwen active avec repli autonome CORE.'
          : `Mode CORE autonome actif (Thoth, OSCE fallback, classe A ${classAIntact ? 'intacte' : 'altérée'}).`,
      },
      {
        id: 'resources',
        label: 'Ressources',
        healthy: resEval.mode === 'NORMAL' && this.activeCalls <= 1 && this.waitingCalls <= 1,
        detail: `Mode ${resEval.mode} — séquentiel (actives : ${this.activeCalls}, en attente : ${this.waitingCalls}/1)${ctx?.availableRamMb != null ? `, RAM libre : ${ctx.availableRamMb} Mio` : ''}.`,
      },
      {
        id: 'governance',
        label: 'Gouvernance',
        healthy: coreActive && classAIntact,
        detail: `Autorité centrale CORE ${coreActive ? 'active' : 'dégradée'} (${this.auditLog.length} décision(s) tracée(s) sans données personnelles).`,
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
    let domainResult: OrionDomainResult | null = null;
    const rawDomainCheck = this.domainsEngine.tryHandleNaturalPrompt(normalized, this.domainContextProvider());
    if (rawDomainCheck) {
      const groupId = DOMAIN_TO_TRANSVERSAL_GROUP[rawDomainCheck.domainId] ?? 9;
      const groupInfo = this.groupsManager.listGroups().find((g) => g.id === groupId);
      const shouldToggleGroup = groupInfo && groupInfo.classification !== 'A';
      if (shouldToggleGroup) {
        this.groupsManager.activateGroup(groupId, { explicitUserConsent: true });
      }
      try {
        domainResult = rawDomainCheck;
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
      } finally {
        if (shouldToggleGroup) {
          this.groupsManager.suspendGroup(groupId);
        }
      }
    }

    // Automatic ResourceGuard gate before entering the heavy LLM turn.
    if (this.resourceSnapshotProvider) {
      const resEval = this.evaluateCurrentResources();
      if (resEval.mode === 'DEGRADED_SAFE') {
        this.recordAudit('conversation-pipeline', 'UNAVAILABLE', 'resource-guard');
        const memFallback = this.safeSearchMemory(normalized);
        const knowFallback = this.safeSearchLocalKnowledge(normalized);
        return {
          text: `Mode protection ressources (DEGRADED_SAFE) actif — appel LLM suspendu pour préserver l’appareil.\n\n${this.fallbackResponse(normalized, memFallback, knowFallback)}`,
          state: OrionReplyState.MODEL_UNAVAILABLE,
          provider: 'core-resource-guard',
          references: knowFallback,
        };
      }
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

  private safeSearchMemory(query: string): OrionKnowledgeItem[] {
    try {
      return this.searchMemory(query, this.retrievalLimit).slice(0, this.retrievalLimit);
    } catch {
      return [];
    }
  }

  private safeSearchLocalKnowledge(query: string): OrionKnowledgeItem[] {
    try {
      return this.searchLocalKnowledge(query, this.retrievalLimit).filter(
        (item) => item.title.trim() && item.content.trim()
      );
    } catch {
      return [];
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
          memories = this.safeSearchMemory(normalized);

          const seenSources = new Set<string>();
          const localKnowledge = this.safeSearchLocalKnowledge(normalized).filter((item) => {
            const id = normalizeKnowledgeIdentity(item);
            if (seenSources.has(id)) return false;
            seenSources.add(id);
            return true;
          });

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
                  // Ignore storage failures during retrieval caching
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
