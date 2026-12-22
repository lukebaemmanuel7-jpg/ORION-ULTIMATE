import { describe, expect, it, vi } from 'vitest';
import {
  OrionCore,
  OrionModelCandidate,
  OrionModelGatewayRouter,
  evaluateModelCandidate,
  extractExplicitMemoryText,
} from '../core/OrionCore';
import { OrionMasterAgent, createBuiltInSpecialists } from '../core/OrionMasterAgent';
import {
  OrionKnowledgeItem,
  OrionReplyState,
  OrionRuntimeProfile,
  OrionTurnRole,
} from '../core/types';

function makeCore(options: {
  answer?: string | null;
  throwError?: boolean;
  memories?: OrionKnowledgeItem[];
  localKnowledge?: OrionKnowledgeItem[];
  onlineKnowledge?: OrionKnowledgeItem[];
  saveSpy?: (item: OrionKnowledgeItem) => boolean;
  allowRetrievedKnowledgePersistence?: () => boolean;
  captureRequest?: (req: unknown) => void;
}) {
  const gateway = {
    generate: vi.fn(async (req: unknown) => {
      options.captureRequest?.(req);
      if (options.throwError) throw new Error('boom');
      if (options.answer === null || options.answer === undefined) return null;
      return { answer: options.answer, provider: 'mock-provider', model: 'mock-model' };
    }),
  };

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
    allowRetrievedKnowledgePersistence: options.allowRetrievedKnowledgePersistence,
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
    expect(snapshot.connections.find((item) => item.id === 'core-to-specialized-domains')?.status).toBe('OK');
    expect(snapshot.connections.find((item) => item.id === 'core-to-main-domains')?.status).toBe('ABSENT');
    expect(snapshot.lifecycle.some((item) => item.componentId === 'core-supervisor')).toBe(true);
    expect(snapshot.alerts.some((alert) => alert.includes('refroidissement'))).toBe(true);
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
});
