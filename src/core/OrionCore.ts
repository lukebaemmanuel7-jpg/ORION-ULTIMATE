import { OrionMasterAgent, buildAgentPlan } from './OrionMasterAgent';
import { trySolveDeterministically } from './OrionScienceEngine';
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
  private readonly searchLocalKnowledge: (query: string, limit: number) => OrionKnowledgeItem[] | Promise<OrionKnowledgeItem[]>;
  private readonly saveKnowledge: (item: OrionKnowledgeItem) => boolean;
  private readonly searchProvider: OrionSearchProvider;
  private readonly masterAgent: OrionMasterAgent;
  private readonly externalSearchEnabled: () => boolean;
  private readonly maxHistoryMessages = 24;
  private readonly maxCharactersPerMessage = 1600;
  private readonly maxContextCharacters = 8000;
  private readonly retrievalLimit = 5;

  constructor(params: {
    modelGateway: OrionModelGateway;
    searchMemory: (query: string, limit: number) => OrionKnowledgeItem[];
    searchLocalKnowledge: (query: string, limit: number) => OrionKnowledgeItem[] | Promise<OrionKnowledgeItem[]>;
    saveKnowledge: (item: OrionKnowledgeItem) => boolean;
    searchProvider: OrionSearchProvider;
    masterAgent: OrionMasterAgent;
    externalSearchEnabled?: () => boolean;
  }) {
    this.modelGateway = params.modelGateway;
    this.searchMemory = params.searchMemory;
    this.searchLocalKnowledge = params.searchLocalKnowledge;
    this.saveKnowledge = params.saveKnowledge;
    this.searchProvider = params.searchProvider;
    this.masterAgent = params.masterAgent;
    this.externalSearchEnabled = params.externalSearchEnabled ?? (() => true);
  }

  async orchestrateRequest(
    originalRequest: string,
    options?: { signal?: AbortSignal }
  ): Promise<OrionMasterAgentResult> {
    const plan = buildAgentPlan(originalRequest);
    return this.masterAgent.execute(originalRequest.trim(), plan, options);
  }

  async respond(
    message: string,
    previousConversation: OrionConversationTurn[]
  ): Promise<OrionAssistantReply> {
    const normalized = message.trim().replace(/\s+/g, ' ');
    if (!normalized) {
      return {
        text: 'Votre message est vide.',
        state: OrionReplyState.EMPTY_INPUT,
        references: [],
      };
    }

    // Deterministic zero-LLM scientific/math fast path under CORE authority (Thoth).
    const deterministic = trySolveDeterministically(normalized);
    if (deterministic) {
      return {
        text: deterministic.answer,
        state: OrionReplyState.MODEL_ANSWER,
        provider: 'orion-thoth-deterministic',
        model: deterministic.kind,
        references: [],
      };
    }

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
            localKnowledge = (await this.searchLocalKnowledge(normalized, this.retrievalLimit)).filter(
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
