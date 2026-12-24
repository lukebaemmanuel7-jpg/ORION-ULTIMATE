import { describe, expect, it, vi } from 'vitest';
import { OrionCore } from '../core/OrionCore';
import { ORION_MAIN_DOMAIN_DEFINITIONS } from '../core/OrionMainDomainCatalog';
import { OrionMasterAgent, createBuiltInSpecialists } from '../core/OrionMasterAgent';
import type { OrionModelGateway } from '../core/types';

function makeCore(options?: {
  authorizer?: (domain: any, capability: string, input: Readonly<Record<string, unknown>>, context: any) => boolean;
}) {
  const modelGateway: OrionModelGateway = {
    generate: vi.fn(async () => ({
      answer: 'Analyse produite par le moteur de test.',
      provider: 'test-language-engine',
      model: 'test-model',
    })),
  };
  const searchProvider = {
    id: 'test-search',
    label: 'Test Search',
    search: vi.fn(async () => []),
  };
  const masterAgent = new OrionMasterAgent(createBuiltInSpecialists({
    modelGateway,
    searchMemory: () => [],
    searchProvider,
  }));
  const core = new OrionCore({
    modelGateway,
    searchMemory: () => [],
    searchLocalKnowledge: () => [],
    saveKnowledge: () => true,
    searchProvider,
    masterAgent,
    ...(options?.authorizer ? { mainDomainAuthorizer: options.authorizer } : {}),
  });
  return { core, modelGateway };
}

describe('OrionCore — exécution des 32 domaines principaux', () => {
  it('exposes a handler for every catalogued capability without confusing slots with handlers', () => {
    const { core } = makeCore();
    const coverage = core.getMainDomainExecutorCoverage();

    expect(ORION_MAIN_DOMAIN_DEFINITIONS).toHaveLength(32);
    expect(coverage.totalDomains).toBe(32);
    expect(coverage.executorSlots).toBe(32);
    expect(coverage.missingExecutorDomains).toEqual([]);
    expect(coverage.connectedDomains).toBe(32);
    expect(coverage.domainsWithAllCapabilityHandlers).toBe(32);
    expect(coverage.missingCapabilityHandlers).toEqual([]);
    expect(coverage.capabilityHandlers).toBeGreaterThanOrEqual(
      ORION_MAIN_DOMAIN_DEFINITIONS.reduce((total, domain) => total + domain.capabilities.length, 0),
    );
  });

  it('executes a connected language capability through CORE and its model gateway', async () => {
    const { core, modelGateway } = makeCore();
    const result = await core.executeMainDomainCapability(
      'main-domain-01',
      'Compréhension multilingue',
      { message: 'Explique cette demande.' },
      { taskId: 'test-task-01', requestedBy: 'core' },
    );

    expect(result.status).toBe('EXECUTED');
    expect(result.ok).toBe(true);
    expect(result.output).toMatchObject({
      capability: 'Compréhension multilingue',
      languageEngine: 'test-language-engine',
      requiresCoreValidation: true,
    });
    expect(modelGateway.generate).toHaveBeenCalledTimes(1);
  });

  it('denies execution before invoking a handler when CORE authorization rejects it', async () => {
    const { core, modelGateway } = makeCore({ authorizer: () => false });
    const result = await core.executeMainDomainCapability(
      'main-domain-01',
      'Compréhension multilingue',
      { message: 'Demande de test.' },
      { taskId: 'test-task-02', requestedBy: 'core' },
    );

    expect(result.status).toBe('PERMISSION_DENIED');
    expect(result.ok).toBe(false);
    expect(modelGateway.generate).not.toHaveBeenCalled();
  });

  it('returns an unavailable result for an unknown domain without invoking the model', async () => {
    const { core, modelGateway } = makeCore();
    const result = await core.executeMainDomainCapability(
      'main-domain-unknown',
      'Capacité inconnue',
      {},
      { taskId: 'test-task-03', requestedBy: 'core' },
    );

    expect(result.status).toBe('CAPABILITY_UNAVAILABLE');
    expect(result.ok).toBe(false);
    expect(modelGateway.generate).not.toHaveBeenCalled();
  });
});
