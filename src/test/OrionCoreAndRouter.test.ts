import { describe, expect, it, vi } from 'vitest';
import {
  OrionCore,
  OrionPersonalTaskManagerPort,
  OrionIntelligentMemoryPort,
  OrionModelCandidate,
  OrionModelGatewayRouter,
  evaluateModelCandidate,
  extractExplicitMemoryText,
} from '../core/OrionCore';
import { OrionMasterAgent, createBuiltInSpecialists } from '../core/OrionMasterAgent';
import type { OrionDomainContext } from '../core/OrionSpecializedDomains';
import type { OrionMainDomainAuthorizer } from '../core/OrionMainDomainExecutors';
import { OrionTaskManager } from '../core/OrionTaskManager';
import { OrionIntelligentMemory } from '../core/OrionIntelligentMemory';
import {
  OrionKnowledgeItem,
  OrionReplyState,
  OrionRuntimeProfile,
  OrionTurnRole,
  OrionModelGateway,
} from '../core/types';

function makeCore(options: {
  answer?: string | null;
  throwError?: boolean;
  memories?: OrionKnowledgeItem[];
  localKnowledge?: OrionKnowledgeItem[];
  onlineKnowledge?: OrionKnowledgeItem[];
  saveSpy?: (item: OrionKnowledgeItem) => boolean;
  allowRetrievedKnowledgePersistence?: () => boolean;
  domainContextProvider?: () => OrionDomainContext;
  verifyPersonalMemoryIntegrity?: () => boolean;
  modelGatewayOverride?: OrionModelGateway;
  personalTaskManager?: OrionPersonalTaskManagerPort;
  intelligentMemory?: OrionIntelligentMemoryPort;
  captureRequest?: (req: unknown) => void;
  mainDomainAuthorizer?: OrionMainDomainAuthorizer;
}) {
  const defaultGateway = {
    generate: vi.fn(async (req: unknown) => {
      options.captureRequest?.(req);
      if (options.throwError) throw new Error('boom');
      if (options.answer === null || options.answer === undefined) return null;
      return { answer: options.answer, provider: 'mock-provider', model: 'mock-model' };
    }),
  };
  const gateway: OrionModelGateway = options.modelGatewayOverride ?? defaultGateway;

  const searchProvider = {
    id: 'mock-search',
    label: 'Mock Search',
    search: vi.fn(async () => options.onlineKnowledge ?? []),
  };

  const saveKnowledge = vi.fn(options.saveSpy ?? (() => true));
  const specialists = createBuiltInSpecialists({
    modelGateway: gateway,
    searchMemory: () => options.memories ?? [],
    searchProvider,
  });

  const core = new OrionCore({
    modelGateway: gateway,
    searchMemory: () => options.memories ?? [],
    searchLocalKnowledge: () => options.localKnowledge ?? [],
    saveKnowledge,
    searchProvider,
    masterAgent: new OrionMasterAgent(specialists),
    personalTaskManager: options.personalTaskManager,
    intelligentMemory: options.intelligentMemory,
    allowRetrievedKnowledgePersistence: options.allowRetrievedKnowledgePersistence,
    domainContextProvider: options.domainContextProvider,
    verifyPersonalMemoryIntegrity: options.verifyPersonalMemoryIntegrity,
    mainDomainAuthorizer: options.mainDomainAuthorizer,
  });

  return { core, gateway, searchProvider, saveKnowledge };
}

describe('extractExplicitMemoryText', () => {
  it('extracts supported French explicit memory prefixes', () => {
    expect(extractExplicitMemoryText('Mémorise que mon projet est ORION')).toBe(
      'mon projet est ORION'
    );
    expect(extractExplicitMemoryText('mémorise : j’utilise un Infinix')).toBe(
      'j’utilise un Infinix'
    );
    expect(extractExplicitMemoryText('Souviens-toi que je préfère le mode sombre')).toBe(
      'je préfère le mode sombre'
    );
    expect(extractExplicitMemoryText('Note que : réunion demain 10h')).toBe(
      'réunion demain 10h'
    );
  });

  it('ignores normal conversation and empty prefix payloads', () => {
    expect(extractExplicitMemoryText('Parle-moi de ma mémoire')).toBeNull();
    expect(extractExplicitMemoryText('mémorise :   ')).toBeNull();
  });
});

describe('OrionCore', () => {
  it('exposes the consolidated runtime architecture and global lifecycle registry', () => {
    let personalMemoryEnabled = true;
    const memory = new OrionIntelligentMemory();
    memory.remember({
      subject: 'Préférence',
      predicate: 'langue',
      value: 'français',
      content: 'La langue préférée est le français.',
      source: 'test:user',
      scope: 'personal',
    });
    const { core } = makeCore({
      intelligentMemory: memory,
      domainContextProvider: () => ({ personalMemoryEnabled }),
    });
    const overview = core.getArchitectureOverview();

    expect(overview.runtimeArchitecture.validation.valid).toBe(true);
    expect(overview.runtimeArchitecture.mainDomains).toHaveLength(32);
    expect(overview.runtimeArchitecture.specializedDomains).toHaveLength(10);
    expect(overview.runtimeArchitecture.groupings).toHaveLength(11);
    expect(overview.runtimeArchitecture.memories).toHaveLength(6);
    expect(overview.runtimeArchitecture.connections).toHaveLength(12);
    expect(overview.runtimeArchitecture.memoryFacadeComplete).toBe(true);
    expect(overview.runtimeArchitecture.memoryAccessRoutedByCore).toBe(true);
    expect(overview.lifecycle.filter((item) => item.componentId.startsWith('main-domain:'))).toHaveLength(32);
    expect(overview.lifecycle.filter((item) => item.componentId.startsWith('connection:'))).toHaveLength(12);
    expect(core.getMainDomainRuntimeContract('main-domain-01')?.executionStatus).toBe('SPECIFICATION_ONLY');
    expect(core.getFunctionalGroupingRuntimeContract(1)?.responsibilities.length).toBeGreaterThan(0);

    personalMemoryEnabled = false;
    expect(core.searchMemorySpace('personal', '', 'core')).toEqual([]);
    expect(core.searchMemorySpace('personal', '', 'core', { personalMemoryEnabled: true })).toEqual([]);
  });

  it('routes explicit memory writes and backup restore through CORE consent checks', () => {
    let personalEnabled = false;
    const memory = new OrionIntelligentMemory();
    const { core } = makeCore({
      answer: 'OK',
      intelligentMemory: memory,
      domainContextProvider: () => ({ personalMemoryEnabled: personalEnabled }),
      verifyPersonalMemoryIntegrity: () => true,
    });

    const denied = core.rememberMemory({
      subject: 'Préférence',
      predicate: 'langue',
      value: 'français',
      content: 'La langue de réponse préférée est le français.',
      source: 'manual:user',
      scope: 'personal',
    });
    expect(denied).toBeNull();
    expect(memory.snapshot()).toHaveLength(0);

    const missionFact = core.rememberMemory({
      subject: 'Projet',
      predicate: 'état',
      value: 'en cours',
      content: 'Le projet de validation est en cours.',
      source: 'manual:user',
      scope: 'mission',
    });
    expect(missionFact).not.toBeNull();

    personalEnabled = true;
    const personalFact = core.rememberMemory({
      subject: 'Préférence',
      predicate: 'langue',
      value: 'français',
      content: 'La langue de réponse préférée est le français.',
      source: 'manual:user',
      scope: 'personal',
    });
    expect(personalFact).not.toBeNull();
    expect(core.getSupervisionSnapshot().memory).toMatchObject({ total: 2, personal: 1, mission: 1 });
    expect(core.getMemoryFacts()).toHaveLength(2);

    personalEnabled = false;
    const currentFacts = memory.snapshot();
    const existingPersonal = currentFacts.find((fact) => fact.scope === 'personal')!;
    const importedPersonal = {
      ...existingPersonal,
      id: 'backup-personal-fact-not-consented',
      subject: 'Préférence importée',
    };
    const restored = core.restoreMemoryFacts([...currentFacts, importedPersonal]);
    expect(restored.some((fact) => fact.id === existingPersonal.id)).toBe(true);
    expect(restored.some((fact) => fact.id === importedPersonal.id)).toBe(false);
    expect(core.getSupervisionSnapshot().memory).toMatchObject({ total: 1, personal: 0, mission: 1 });
    expect(core.getMemoryFacts().every((fact) => fact.scope === 'mission')).toBe(true);
    expect(core.searchMemorySpace('personal', '', 'core', { personalMemoryEnabled: true })).toEqual([]);
  });



  it('keeps personal memory disabled until migration integrity is explicitly verified', () => {
    const memory = new OrionIntelligentMemory();
    memory.remember({ subject: 'Préférence', predicate: 'langue', value: 'français', content: 'La langue préférée est le français.', source: 'test:user', scope: 'personal' });
    const { core } = makeCore({
      intelligentMemory: memory,
      domainContextProvider: () => ({ personalMemoryEnabled: true }),
    });
    expect(core.getMemoryFacts()).toEqual([]);
    expect(core.searchMemorySpace('personal', '', 'core')).toEqual([]);
    expect(core.rememberMemory({ subject: 'Préférence', predicate: 'langue', value: 'français', content: 'Français', source: 'test:user', scope: 'personal' })).toBeNull();
  });
  it('fails closed when personal-memory consent is absent and exposes no manager mutators', async () => {
    const personalMemory = new OrionIntelligentMemory();
    personalMemory.remember({ subject: 'Préférence', predicate: 'langue', value: 'français', content: 'La langue préférée est le français.', source: 'test:user', scope: 'personal' });
    const captured: { request?: { memories?: OrionKnowledgeItem[] } } = {};
    const { core } = makeCore({
      answer: 'Réponse sans mémoire personnelle.',
      memories: [{ id: 'legacy-memory', title: 'Legacy', content: 'Unscoped', source: 'legacy' }],
      intelligentMemory: personalMemory,
      captureRequest: (request) => { captured.request = request as { memories?: OrionKnowledgeItem[] }; },
    });
    expect(core.getMemoryFacts()).toEqual([]);
    expect(core.searchMemorySpace('personal', '', 'core', { personalMemoryEnabled: true })).toEqual([]);
    expect('searchSpace' in core.getMemorySpacesManager()).toBe(false);
    await core.respond('Explique le fonctionnement de CORE.', []);
    expect(captured.request?.memories).toEqual([]);
  });

  it('does not fall back to an unscoped legacy memory adapter when the governed backend is absent', async () => {
    const captured: { request?: { memories?: OrionKnowledgeItem[] } } = {};
    const { core } = makeCore({
      answer: 'Réponse sans mémoire non gouvernée.',
      memories: [{ id: 'legacy-memory', title: 'Legacy', content: 'Unscoped', source: 'legacy' }],
      captureRequest: (request) => { captured.request = request as { memories?: OrionKnowledgeItem[] }; },
    });
    await core.respond('Explique le fonctionnement de CORE.', []);
    expect(captured.request?.memories).toEqual([]);
  });

  it('routes orchestrated memory retrieval through the CORE-scoped provider', async () => {
    const { core } = makeCore({
      answer: 'Synthèse sans mémoire non gouvernée.',
      memories: [{ id: 'legacy-memory', title: 'Legacy', content: 'Unscoped', source: 'legacy' }],
    });
    const result = await core.orchestrateRequest('Rappelle-moi ma mémoire');
    expect(result.success).toBe(true);
    expect(result.taskResults['retrieve-memory'].content).toContain('Aucun élément correspondant');
    expect(result.taskResults['retrieve-memory'].artifacts).toEqual([]);
  });
  it('connects personal task operations to CORE and exposes their supervision counters', () => {
    const manager = new OrionTaskManager();
    const { core } = makeCore({ answer: 'OK', personalTaskManager: manager });
    expect(core.getLifecycleManager().get('task-manager')?.state).toBe('PRET');

    const created = core.addPersonalTask({
      title: 'Préparer les tests Termux',
      priority: 'high',
      notes: 'Vérifier les raccordements ORION.',
    });
    expect(created?.title).toBe('Préparer les tests Termux');
    expect(core.getPersonalTasks()).toHaveLength(1);

    const updated = core.setPersonalTaskStatus(created!.id, 'in_progress');
    expect(updated?.status).toBe('in_progress');
    expect(core.getSupervisionSnapshot().personalTasks).toMatchObject({
      total: 1,
      inProgress: 1,
      pending: 0,
    });

    expect(core.removePersonalTask(created!.id)).toBe(true);
    expect(core.getPersonalTasks()).toHaveLength(0);
    core.clearPersonalTasks();
  });

  it('exposes a live supervision snapshot for connected components and degraded dependencies', () => {
    const { core } = makeCore({ answer: 'OK' });
    const snapshot = core.getSupervisionSnapshot({
      probe: {
        bridgeReachable: false,
        modelReachable: false,
        externalSearchEnabled: false,
        personalMemoryEnabled: false,
      },
      hasBackup: true,
      modelGatewayHealth: {
        qwen: { consecutiveFailures: 2, coolingDown: true, retryAtMillis: Date.now() + 5000 },
      },
    });

    expect(snapshot.overall).toBe('DEGRADED');
    expect(snapshot.domains).toEqual({ total: 10, idle: 10, active: 0, error: 0 });
    expect(snapshot.groups.total).toBe(12);
    expect(snapshot.sensors).toEqual({ camera: false, microphone: false });
    expect(snapshot.queue).toEqual({ active: 0, waiting: 0, maxActive: 1, maxWaiting: 1 });
    expect(snapshot.connections).toHaveLength(12);
    expect(snapshot.connections.find((item) => item.id === 'core-to-domains')?.status).toBe('DEGRADE');
    expect(snapshot.connections.find((item) => item.id === 'domains-to-domains')?.status).toBe('DEGRADE');
    expect(snapshot.lifecycle.some((item) => item.componentId === 'core-supervisor')).toBe(true);
    expect(snapshot.lifecycle.find((item) => item.componentId === 'task-manager')?.state).toBe('ABSENT');
    expect(snapshot.alerts.some((alert) => alert.includes('refroidissement'))).toBe(true);
  });

  it('applies resource suspension reversibly without touching permanent class A groups', () => {
    let constrained = true;
    const { core } = makeCore({
      answer: 'OK',
      domainContextProvider: () => constrained
        ? { availableRamMb: 600, availableStorageMb: 300, cpuCores: 4, thermalStatus: 'nominal' }
        : { availableRamMb: 3000, availableStorageMb: 8000, cpuCores: 8, thermalStatus: 'nominal' },
    });

    expect(core.activateTransversalGroup(5).ok).toBe(true);
    expect(core.activateTransversalGroup(8).ok).toBe(true);
    expect(core.setSensor('camera', true, true).ok).toBe(false);
    expect(core.activateTransversalGroup(7, true).ok).toBe(true);
    expect(core.setSensor('camera', true, true).ok).toBe(true);
    expect(core.setSensor('microphone', true, true).ok).toBe(true);
    const constrainedState = core.applyResourcePolicy();
    expect(constrainedState.mode).toBe('DEGRADED_SAFE');
    expect(core.listTransversalGroups().find((group) => group.id === 1)?.state).toBe('AVAILABLE');
    expect(core.listTransversalGroups().find((group) => group.id === 5)?.state).toBe('IDLE');
    expect(core.listTransversalGroups().find((group) => group.id === 8)?.state).toBe('SUSPENDED');
    expect(core.listTransversalGroups().find((group) => group.id === 7)?.state).toBe('SUSPENDED');
    expect(core.getSensors()).toEqual({ camera: false, microphone: false });
    const blockedDomain = core.invokeDomain('energy', {
      dailyWh: 600,
      autonomyDays: 2,
      systemVoltage: 12,
      peakSunHours: 5,
    });
    expect(blockedDomain.ok).toBe(false);
    expect(blockedDomain.errorCode).toBe('RESOURCE_DEGRADED_SAFE');

    constrained = false;
    core.applyResourcePolicy();
    expect(core.listTransversalGroups().find((group) => group.id === 5)?.state).toBe('ACTIVE');
    expect(core.listTransversalGroups().find((group) => group.id === 8)?.state).toBe('ACTIVE');
    expect(core.listTransversalGroups().find((group) => group.id === 7)?.state).toBe('SUSPENDED');
    expect(core.getSensors()).toEqual({ camera: false, microphone: false });
    expect(core.listTransversalGroups().filter((group) => group.classification === 'A').every((group) => group.state === 'AVAILABLE')).toBe(true);
  });

  it('shares the one-active/one-waiting queue between conversations and orchestrated missions', async () => {
    const { core } = makeCore({ answer: 'Réponse conversationnelle' });
    let finishMission!: (value: { success: boolean; taskResults: Record<string, never>; executionOrder: string[] }) => void;
    const internals = core as unknown as {
      masterAgent: {
        execute: (...args: unknown[]) => Promise<{ success: boolean; taskResults: Record<string, never>; executionOrder: string[] }>;
      };
    };
    internals.masterAgent.execute = vi.fn(() => new Promise<{ success: boolean; taskResults: Record<string, never>; executionOrder: string[] }>((resolve) => {
      finishMission = resolve;
    }));

    const mission = core.orchestrateRequest('Mission de test');
    expect(core.getQueueStatus()).toMatchObject({ active: 1, waiting: 0 });

    const conversation = core.respond('Explique le fonctionnement du système', []);
    expect(core.getQueueStatus()).toMatchObject({ active: 1, waiting: 1 });

    const rejected = await core.orchestrateRequest('Troisième tâche');
    expect(rejected.success).toBe(false);
    expect(rejected.errorCode).toBe('QUEUE_FULL');
    const rejectedPipeline = await core.executeDomainPipeline([
      {
        stepId: 'solar',
        domainId: 'energy',
        input: { dailyWh: 600, autonomyDays: 2, systemVoltage: 12, peakSunHours: 5 },
      },
    ]);
    expect(rejectedPipeline.success).toBe(false);
    expect(rejectedPipeline.errorCode).toBe('QUEUE_FULL');

    finishMission({ success: true, taskResults: {}, executionOrder: [] });
    expect((await mission).success).toBe(true);
    expect((await conversation).state).toBe(OrionReplyState.MODEL_ANSWER);
    expect(core.getQueueStatus()).toMatchObject({ active: 0, waiting: 0 });
  });

  it('requires an explicit action and a verified local-only gateway for deep domain analysis', async () => {
    const localModel = {
      generate: vi.fn(async () => ({
        answer: 'Analyse locale : les limites et hypothèses sont signalées.',
        provider: 'qwen-local',
      })),
    };
    const router = new OrionModelGatewayRouter([
      {
        id: 'qwen-local',
        label: 'Qwen local',
        gateway: localModel,
        requirements: {
          minimumAvailableRamBytes: 0,
          minimumAvailableStorageBytes: 0,
          minimumCpuCores: 1,
          requiresNetwork: false,
          localOnly: true,
          preferred: true,
        },
      },
    ]);
    const { core } = makeCore({ answer: 'OK', modelGatewayOverride: router });
    const input = { text: 'Contrat avec renouvellement automatique et clause de résiliation.' };

    const withoutConsent = await core.invokeDomainWithLocalModel('legal_intelligence', input, false);
    expect(withoutConsent.ok).toBe(true);
    expect(withoutConsent.requiresQwen).toBe(true);
    expect(localModel.generate).not.toHaveBeenCalled();

    const withConsent = await core.invokeDomainWithLocalModel('legal_intelligence', input, true);
    expect(withConsent.ok).toBe(true);
    expect(withConsent.requiresQwen).toBe(false);
    expect(withConsent.summary).toContain('Analyse complémentaire par modèle local');
    expect(localModel.generate).toHaveBeenCalledTimes(1);
    expect(core.listSpecializedDomains().find((domain) => domain.id === 'legal_intelligence')?.state).toBe('IDLE');
    expect(core.getLifecycleManager().get('engine-qwen')?.state).toBe('PRET');
  });

  it('serializes circular specialist input safely for the local model', async () => {
    const capturedMessages: string[] = [];
    const localModel: OrionModelGateway = {
      generate: vi.fn(async (request) => {
        capturedMessages.push(request.userMessage);
        return { answer: 'Analyse locale terminée.', provider: 'qwen-local' };
      }),
    };
    const router = new OrionModelGatewayRouter([
      {
        id: 'qwen-local',
        label: 'Qwen local',
        gateway: localModel,
        requirements: {
          minimumAvailableRamBytes: 0,
          minimumAvailableStorageBytes: 0,
          minimumCpuCores: 1,
          requiresNetwork: false,
          localOnly: true,
          preferred: true,
        },
      },
    ]);
    const { core } = makeCore({ answer: 'OK', modelGatewayOverride: router });
    const circularInput: Record<string, unknown> = { text: 'Clause à analyser et résilier.' };
    circularInput.self = circularInput;

    const result = await core.invokeDomainWithLocalModel('legal_intelligence', circularInput, true);
    expect(result.ok).toBe(true);
    expect(capturedMessages[0]).toContain('[Circular]');
  });

  it('routes natural-language specialist work back through CORE lifecycle management', async () => {
    const { core, gateway } = makeCore({ answer: 'unused' });
    const reply = await core.respond(
      'Dimensionnement solaire 600 Wh pour 2 jours, 12V et 5h soleil',
      []
    );

    expect(reply.text).toContain('Dimensionnement solaire autonome');
    expect(gateway.generate).not.toHaveBeenCalled();
    expect(core.getLifecycleManager().get('domain:energy')?.state).toBe('PRET');
    expect(core.listTransversalGroups().find((group) => group.id === 9)?.state).toBe('IDLE');
  });

  it('routes domain-to-domain dependencies sequentially through CORE', async () => {
    const { core } = makeCore({ answer: 'OK' });
    const result = await core.executeDomainPipeline([
      {
        stepId: 'solar-sizing',
        domainId: 'energy',
        input: { dailyWh: 600, autonomyDays: 2, systemVoltage: 12, peakSunHours: 5 },
      },
      {
        stepId: 'continuity-risk',
        domainId: 'risk_continuity',
        dependsOn: ['solar-sizing'],
        mapInput: (completed) => {
          const batteryWh = Number(completed['solar-sizing'].data?.batteryWh ?? 0);
          return {
            name: 'Continuité du système solaire',
            likelihood: batteryWh > 1000 ? 2 : 3,
            impact: 4,
          };
        },
      },
    ]);

    expect(result.success).toBe(true);
    expect(result.executionOrder).toEqual(['solar-sizing', 'continuity-risk']);
    expect(result.results['solar-sizing'].ok).toBe(true);
    expect(result.results['continuity-risk'].ok).toBe(true);
    expect(core.listTransversalGroups().find((group) => group.id === 9)?.state).toBe('IDLE');
    expect(core.getLifecycleManager().get('domain:energy')?.state).toBe('PRET');
    expect(core.getLifecycleManager().get('domain:risk_continuity')?.state).toBe('PRET');
  });

  it('rejects a domain pipeline whose dependency has not completed', async () => {
    const { core } = makeCore({ answer: 'OK' });
    const result = await core.executeDomainPipeline([
      {
        stepId: 'first',
        domainId: 'energy',
        dependsOn: ['later'],
        input: { dailyWh: 600, autonomyDays: 2, systemVoltage: 12, peakSunHours: 5 },
      },
      {
        stepId: 'later',
        domainId: 'risk_continuity',
        input: { name: 'test', likelihood: 2, impact: 3 },
      },
    ]);
    expect(result.success).toBe(false);
    expect(result.errorCode).toBe('DEPENDENCY_NOT_COMPLETED');
    expect(result.executionOrder).toEqual([]);
  });

  it('surfaces isolated specialist failures in the supervision snapshot', () => {
    const { core } = makeCore({ answer: 'OK' });
    const failed = core.invokeDomain('energy', {
      dailyWh: -100,
      autonomyDays: 2,
      systemVoltage: 12,
      peakSunHours: 5,
    });
    expect(failed.ok).toBe(false);

    const snapshot = core.getSupervisionSnapshot({ hasBackup: true });
    expect(snapshot.domains.error).toBe(1);
    expect(snapshot.alerts.some((alert) => alert.includes('Gestion énergétique'))).toBe(true);
    expect(snapshot.overall).toBe('CRITICAL');
  });

  it('tracks Qwen lifecycle correctly as ready, waiting or unavailable', () => {
    const { core } = makeCore({ answer: 'OK' });
    core.verifyConnections({
      bridgeReachable: true,
      modelReachable: true,
      externalSearchEnabled: true,
      personalMemoryEnabled: true,
      hasDomains: true,
      hasGroups: true,
      hasMemorySpaces: true,
      hasBackupSupport: true,
    });
    expect(core.getLifecycleManager().get('engine-qwen')?.state).toBe('PRET');

    core.verifyConnections({
      bridgeReachable: false,
      modelReachable: false,
      externalSearchEnabled: true,
      personalMemoryEnabled: true,
      hasDomains: true,
      hasGroups: true,
      hasMemorySpaces: true,
      hasBackupSupport: true,
    });
    expect(core.getLifecycleManager().get('engine-qwen')?.state).toBe('INDISPONIBLE');
  });

  it('recovers Qwen through the official lifecycle path after an error', () => {
    const { core } = makeCore({ answer: 'OK' });
    core.verifyConnections({ bridgeReachable: true, modelReachable: true });
    expect(core.getLifecycleManager().transition('engine-qwen', 'EN_ERREUR', 'test error').ok).toBe(true);

    core.verifyConnections({ bridgeReachable: true, modelReachable: false });
    expect(core.getLifecycleManager().get('engine-qwen')?.state).toBe('EN_ATTENTE');

    expect(core.getLifecycleManager().transition('engine-qwen', 'EN_ERREUR', 'second test error').ok).toBe(true);
    core.verifyConnections({ bridgeReachable: true, modelReachable: true });
    expect(core.getLifecycleManager().get('engine-qwen')?.state).toBe('PRET');
  });

  it('does not mutate lifecycle state when a render-only supervision snapshot is requested', () => {
    const { core } = makeCore({ answer: 'OK' });
    core.verifyConnections({ bridgeReachable: true, modelReachable: true });
    core.getLifecycleManager().transition('engine-qwen', 'EN_ERREUR', 'test error');

    core.getSupervisionSnapshot({
      probe: { bridgeReachable: false, modelReachable: false },
      syncLifecycle: false,
    });

    expect(core.getLifecycleManager().get('engine-qwen')?.state).toBe('EN_ERREUR');
  });

  it('returns EMPTY_INPUT for blank messages', async () => {
    const { core, gateway } = makeCore({ answer: 'ignored' });
    const reply = await core.respond('   ', []);
    expect(reply.state).toBe(OrionReplyState.EMPTY_INPUT);
    expect(gateway.generate).not.toHaveBeenCalled();
  });

  it('bounds conversation context with fair-share budget across retained turns', async () => {
    let captured: { conversation: Array<{ role: OrionTurnRole; content: string }> } | null = null;
    const { core } = makeCore({
      answer: 'OK',
      captureRequest: (req) => {
        captured = req as typeof captured;
      },
    });

    const longTurns = Array.from({ length: 30 }, (_, idx) => ({
      role: idx % 2 === 0 ? OrionTurnRole.USER : OrionTurnRole.ASSISTANT,
      content: `Turn ${idx} ` + 'x'.repeat(1800),
    }));

    const reply = await core.respond('Résumé', longTurns);
    expect(reply.state).toBe(OrionReplyState.MODEL_ANSWER);
    expect(captured!.conversation.length).toBeLessThanOrEqual(24);
    const totalChars = captured!.conversation.reduce((acc, t) => acc + t.content.length, 0);
    expect(totalChars).toBeLessThanOrEqual(8000);
    expect(captured!.conversation.every((t) => t.content.length <= 1600)).toBe(true);
  });

  it('skips short-greeting search and never persists retrieved hits without opt-in', async () => {
    const greet = makeCore({
      answer: null,
      onlineKnowledge: [
        { title: 'Should not fetch', content: 'nope', source: 'https://example.com/a' },
      ],
    });
    const greetReply = await greet.core.respond('Bonjour', []);
    expect(greetReply.state).toBe(OrionReplyState.MODEL_UNAVAILABLE);
    expect(greet.searchProvider.search).not.toHaveBeenCalled();

    const search = makeCore({
      answer: 'Réponse synthétisée',
      localKnowledge: [
        {
          title: 'Local A',
          content: 'Déjà présent',
          source: 'https://fr.wikipedia.org/wiki/Orion#section',
        },
      ],
      onlineKnowledge: [
        {
          title: 'Duplicate from web',
          content: 'Identique sans fragment',
          source: 'https://FR.WIKIPEDIA.ORG:443/wiki/Orion',
        },
        {
          title: 'Fresh web hit',
          content: 'Nouvelle information',
          source: 'https://fr.wikipedia.org/wiki/Astronomie',
        },
      ],
    });

    const reply = await search.core.respond('Explique la constellation Orion', []);
    expect(reply.state).toBe(OrionReplyState.MODEL_ANSWER);
    expect(reply.references.length).toBe(2);
    expect(search.saveKnowledge).not.toHaveBeenCalled();
  });

  it('persists deduplicated online knowledge only after explicit opt-in', async () => {
    const search = makeCore({
      answer: 'Réponse synthétisée',
      allowRetrievedKnowledgePersistence: () => true,
      localKnowledge: [
        { title: 'Local', content: 'Déjà présent', source: 'https://example.com/local' },
      ],
      onlineKnowledge: [
        { title: 'Fresh web hit', content: 'Nouvelle information', source: 'https://example.com/fresh' },
      ],
    });

    const reply = await search.core.respond('Explique une notion scientifique', []);
    expect(reply.state).toBe(OrionReplyState.MODEL_ANSWER);
    expect(search.saveKnowledge).toHaveBeenCalledTimes(1);
    expect(search.saveKnowledge).toHaveBeenCalledWith(
      expect.objectContaining({ title: 'Fresh web hit' })
    );
  });

  it('reports PROVIDER_ERROR when the model gateway throws', async () => {
    const { core } = makeCore({ throwError: true });
    const reply = await core.respond('Test erreur', []);
    expect(reply.state).toBe(OrionReplyState.PROVIDER_ERROR);
  });
});

describe('OrionModelGatewayRouter & Infinix hardware constraints', () => {
  const localQwenCandidate: OrionModelCandidate = {
    id: 'termux-qwen-local-1.5b',
    label: 'Qwen 1.5B Local (Infinix)',
    gateway: { generate: async () => ({ answer: 'from-local', provider: 'qwen' }) },
    requirements: {
      minimumAvailableRamBytes: 1.5 * 1024 * 1024 * 1024, // 1.5 GiB free RAM
      minimumAvailableStorageBytes: 2 * 1024 * 1024 * 1024, // 2 GiB free storage
      minimumCpuCores: 4,
      requiredAbi: 'arm64-v8a',
      requiresNetwork: false,
      localOnly: true,
      preferred: true,
    },
  };

  it('evaluates realistic Infinix smartphone resource profiles accurately', () => {
    const infinixLowRam: OrionRuntimeProfile = {
      totalRamBytes: 2 * 1024 * 1024 * 1024,
      availableRamBytes: 900 * 1024 * 1024,
      availableStorageBytes: 3 * 1024 * 1024 * 1024,
      cpuCores: 4,
      supportedAbis: ['arm64-v8a'],
      batteryPercent: 45,
      networkAvailable: true,
      userAgent: 'Infinix Smart (2GB)',
    };
    const fitLow = evaluateModelCandidate(localQwenCandidate, infinixLowRam);
    expect(fitLow.eligible).toBe(false);
    expect(fitLow.reasons).toContain('RAM disponible insuffisante');

    const infinixLowStorage: OrionRuntimeProfile = {
      totalRamBytes: 4 * 1024 * 1024 * 1024,
      availableRamBytes: 2.2 * 1024 * 1024 * 1024,
      availableStorageBytes: 1 * 1024 * 1024 * 1024,
      cpuCores: 8,
      supportedAbis: ['arm64-v8a'],
      batteryPercent: 72,
      networkAvailable: true,
      userAgent: 'Infinix Hot (4GB, stockage bas)',
    };
    const fitStorage = evaluateModelCandidate(localQwenCandidate, infinixLowStorage);
    expect(fitStorage.eligible).toBe(false);
    expect(fitStorage.reasons).toContain('Stockage disponible insuffisant');

    const infinix32Bit: OrionRuntimeProfile = {
      totalRamBytes: 3 * 1024 * 1024 * 1024,
      availableRamBytes: 1.8 * 1024 * 1024 * 1024,
      availableStorageBytes: 5 * 1024 * 1024 * 1024,
      cpuCores: 4,
      supportedAbis: ['armeabi-v7a'],
      batteryPercent: 80,
      networkAvailable: false,
      userAgent: 'Infinix 32-bit',
    };
    const fitAbi = evaluateModelCandidate(localQwenCandidate, infinix32Bit);
    expect(fitAbi.eligible).toBe(false);
    expect(fitAbi.reasons).toContain('Architecture requise : arm64-v8a');

    const infinixCompatible: OrionRuntimeProfile = {
      totalRamBytes: 6 * 1024 * 1024 * 1024,
      availableRamBytes: 3.1 * 1024 * 1024 * 1024,
      availableStorageBytes: 12 * 1024 * 1024 * 1024,
      cpuCores: 8,
      supportedAbis: ['arm64-v8a'],
      batteryPercent: 85,
      networkAvailable: false,
      userAgent: 'Infinix Note (6GB, arm64)',
    };
    const fitOk = evaluateModelCandidate(localQwenCandidate, infinixCompatible);
    expect(fitOk.eligible).toBe(true);
    expect(fitOk.reasons).toEqual([]);
    expect(fitOk.score).toBeGreaterThan(120);
  });

  it('fails over to the next candidate and puts failing gateways into cooldown', async () => {
    let primaryCalls = 0;
    const router = new OrionModelGatewayRouter(
      [
        {
          id: 'primary',
          label: 'Primary',
          gateway: {
            generate: async () => {
              primaryCalls++;
              throw new Error('offline');
            },
          },
          requirements: {
            minimumAvailableRamBytes: 0,
            minimumAvailableStorageBytes: 0,
            minimumCpuCores: 1,
            requiresNetwork: false,
            localOnly: true,
            preferred: true,
          },
        },
        {
          id: 'fallback',
          label: 'Fallback',
          gateway: {
            generate: async () => ({ answer: 'fallback-ok', provider: '' }),
          },
          requirements: {
            minimumAvailableRamBytes: 0,
            minimumAvailableStorageBytes: 0,
            minimumCpuCores: 1,
            requiresNetwork: false,
            localOnly: false,
            preferred: false,
          },
        },
      ],
      { failuresBeforeCooldown: 2, cooldownMillis: 30_000 }
    );

    const req = {
      userMessage: 'Bonjour',
      conversation: [],
      memories: [],
      knowledge: [],
    };

    const r1 = await router.generate(req);
    expect(r1?.answer).toBe('fallback-ok');
    expect(r1?.provider).toBe('fallback');
    expect(router.healthSnapshot()['primary'].consecutiveFailures).toBe(1);
    expect(router.healthSnapshot()['primary'].coolingDown).toBe(false);

    await router.generate(req);
    expect(router.healthSnapshot()['primary'].coolingDown).toBe(true);
    expect(primaryCalls).toBe(2);

    // Next request skips primary during cooldown
    await router.generate(req);
    expect(primaryCalls).toBe(2);
  });

  it('does not allow a custom domain authorizer to bypass or replace CORE baseline policy', async () => {
    const permissiveOverride: OrionMainDomainAuthorizer = () => true;
    const permissive = makeCore({ answer: 'OK', mainDomainAuthorizer: permissiveOverride });
    const invalid = await permissive.core.executeMainDomainCapability(
      'main-domain-01',
      'Compréhension multilingue',
      {},
      { taskId: 'test-invalid-input', requestedBy: 'core' }
    );
    expect(invalid.status).toBe('PERMISSION_DENIED');

    const restrictiveOverride: OrionMainDomainAuthorizer = () => false;
    const restrictive = makeCore({ answer: 'OK', mainDomainAuthorizer: restrictiveOverride });
    const denied = await restrictive.core.executeMainDomainCapability(
      'main-domain-01',
      'Compréhension multilingue',
      { message: 'Bonjour ORION' },
      { taskId: 'test-restricted-input', requestedBy: 'core' }
    );
    expect(denied.status).toBe('PERMISSION_DENIED');
  });

});
