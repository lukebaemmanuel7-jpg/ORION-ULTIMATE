import { describe, expect, it } from 'vitest';
import { OrionCore } from '../core/OrionCore';
import { OrionMainDomainRegistry, type OrionMainDomainDefinition } from '../core/OrionMainDomainRegistry';
import { OrionMasterAgent } from '../core/OrionMasterAgent';

const COMMIT_SHA = 'a'.repeat(40);
const BLOB_SHA = 'b'.repeat(40);

async function sha256(value: string): Promise<string> {
  const digest = await globalThis.crypto.subtle.digest('SHA-256', new TextEncoder().encode(value));
  return Array.from(new Uint8Array(digest))
    .map((byte) => byte.toString(16).padStart(2, '0'))
    .join('');
}

function definition(id: string, ordinal: number, contentSha256: string): OrionMainDomainDefinition {
  return {
    id,
    ordinal,
    officialName: `Domaine fixture ${ordinal}`,
    familyId: 1,
    mission: 'Définition de test uniquement.',
    objectives: ['Vérifier le raccordement runtime.'],
    responsibilities: ['Exécuter uniquement le handler injecté.'],
    capabilities: ['Capacité de fixture.'],
    allowedActions: ['fixture.execute'],
    forbiddenActions: ['external.unapproved'],
    inputs: ['value:number'],
    outputs: ['value:number'],
    memoryAccess: [],
    tools: [],
    engines: [],
    dependencies: [],
    permissions: ['CORE_TEST_PERMISSION'],
    lifecycle: ['PRET', 'ACTIF', 'PRET'],
    tests: ['OrionCoreExecutionIntegration'],
    source: {
      path: `tests/fixtures/${id}.md`,
      commitSha: COMMIT_SHA,
      blobSha: BLOB_SHA,
      contentSha256,
      integrityVerified: false,
      identityReviewed: false,
    },
  };
}

async function verifiedRegistry(): Promise<OrionMainDomainRegistry> {
  const registry = new OrionMainDomainRegistry();
  for (let ordinal = 1; ordinal <= 2; ordinal += 1) {
    const id = `fixture-domain-${ordinal}`;
    const source = `official fixture source ${ordinal}`;
    const result = await registry.registerVerified(
      definition(id, ordinal, await sha256(source)),
      source,
      true
    );
    expect(result).toEqual({ ok: true, errors: [] });
  }
  return registry;
}

function createCore(mainDomainRegistry?: OrionMainDomainRegistry) {
  const modelCalls: string[] = [];
  const modelGateway = {
    generate: async (request: { userMessage: string }) => {
      modelCalls.push(request.userMessage);
      return { answer: 'Réponse exécutée par le moteur de test.', provider: 'test-local-model' };
    },
  };
  const searchProvider = {
    id: 'test-search',
    label: 'Test Search',
    search: async () => [],
  };
  const core = new OrionCore({
    modelGateway,
    searchMemory: () => [],
    searchLocalKnowledge: () => [],
    saveKnowledge: () => true,
    searchProvider,
    masterAgent: new OrionMasterAgent({}),
    externalSearchEnabled: () => false,
    mainDomainRegistry,
  });
  return { core, modelCalls };
}

describe('ORION CORE execution integration', () => {
  it('dispatches a catalogued Phase-1 capability through the normal CORE conversation pipeline', async () => {
    const { core, modelCalls } = createCore();
    const result = await core.executeCapability(1, 1, 'Explique une consigne en langage naturel.');
    expect(result.ok).toBe(true);
    expect(result.route).toBe('conversation-pipeline');
    expect(result.label).toBe('Compréhension du langage naturel');
    expect(result.module).toBe('language');
    expect(modelCalls[0]).toContain('Module LANGAGE');
    expect(modelCalls[0]).toContain('Capacité ORION Phase 1 — 1');
  });

  it('executes a source-verified main-domain handler through CORE and restores its lifecycle', async () => {
    const registry = await verifiedRegistry();
    const { core } = createCore(registry);
    const registered = core.registerMainDomainHandler(
      'fixture-domain-1',
      ({ input }) => Number(input.value) * 2,
      () => true
    );
    expect(registered.ok).toBe(true);
    const result = await core.invokeMainDomain('fixture-domain-1', { value: 21 });
    expect(result).toMatchObject({ ok: true, domainId: 'fixture-domain-1', output: 42 });
    expect(core.getLifecycleManager().get('main-domain:fixture-domain-1')?.state).toBe('PRET');
    expect(core.getMainDomainRuntimeSnapshot().executableDomains).toBe(1);
  });

  it('denies a main-domain execution when any declared permission is not granted', async () => {
    const registry = await verifiedRegistry();
    const { core } = createCore(registry);
    let invoked = false;
    expect(core.registerMainDomainHandler(
      'fixture-domain-1',
      () => { invoked = true; return 'forbidden'; },
      () => false
    ).ok).toBe(true);

    const result = await core.invokeMainDomain('fixture-domain-1', {});
    expect(result.errorCode).toBe('MAIN_DOMAIN_PERMISSION_DENIED');
    expect(invoked).toBe(false);
    expect(core.getLifecycleManager().get('main-domain:fixture-domain-1')?.state).toBe('PRET');
  });

  it('requires an explicit successful health check before recovering a failed main domain', async () => {
    const registry = await verifiedRegistry();
    const { core } = createCore(registry);
    let shouldFail = true;
    core.registerMainDomainHandler(
      'fixture-domain-1',
      () => {
        if (shouldFail) throw new Error('controlled fixture failure');
        return 'recovered';
      },
      () => true
    );

    const failed = await core.invokeMainDomain('fixture-domain-1', {});
    expect(failed.errorCode).toBe('MAIN_DOMAIN_HANDLER_FAILED');
    expect(core.getLifecycleManager().get('main-domain:fixture-domain-1')?.state).toBe('EN_ERREUR');

    const deniedRecovery = await core.recoverMainDomain('fixture-domain-1', () => false);
    expect(deniedRecovery).toMatchObject({ ok: false, reason: 'MAIN_DOMAIN_HEALTH_CHECK_FAILED' });
    expect(core.getLifecycleManager().get('main-domain:fixture-domain-1')?.state).toBe('EN_ERREUR');

    shouldFail = false;
    const recovery = await core.recoverMainDomain('fixture-domain-1', () => true);
    expect(recovery.ok).toBe(true);
    expect(core.getLifecycleManager().get('main-domain:fixture-domain-1')?.state).toBe('PRET');
    expect((await core.invokeMainDomain('fixture-domain-1', {})).ok).toBe(true);
  });

  it('runs a dependent main-domain pipeline sequentially through the CORE queue', async () => {
    const registry = await verifiedRegistry();
    const { core } = createCore(registry);
    const order: string[] = [];
    core.registerMainDomainHandler('fixture-domain-1', ({ input }) => {
      order.push('first');
      return Number(input.value) + 1;
    }, () => true);
    core.registerMainDomainHandler('fixture-domain-2', ({ input }) => {
      order.push('second');
      return Number(input.value) * 2;
    }, () => true);

    const result = await core.executeMainDomainPipeline([
      { stepId: 'first-step', domainId: 'fixture-domain-1', input: { value: 4 } },
      {
        stepId: 'second-step',
        domainId: 'fixture-domain-2',
        dependsOn: ['first-step'],
        mapInput: (completed) => ({ value: completed['first-step'].output }),
      },
    ]);

    expect(result.success).toBe(true);
    expect(result.executionOrder).toEqual(['first-step', 'second-step']);
    expect(order).toEqual(['first', 'second']);
    expect(result.results['second-step'].output).toBe(10);
  });

  it('tracks specialized-domain and transversal-group lifecycle during natural-language execution', async () => {
    const { core } = createCore();
    const result = await core.respond('culture tomate 100 m2', []);
    expect(result.state).toBe('MODEL_ANSWER');
    expect(result.provider).toBe('orion-domain:agriculture_food');
    expect(core.getLifecycleManager().get('domain:agriculture_food')?.state).toBe('PRET');
    expect(core.getLifecycleManager().get('group:9')?.state).toBe('PRET');
  });

  it('requires health-checked recovery after a specialized-domain exception', async () => {
    const { core } = createCore();
    const failed = core.invokeDomain(
      'energy',
      { dailyWh: 100, autonomyDays: 2, systemVoltage: 12, peakSunHours: 5 },
      { forceFail: true }
    );
    expect(failed.errorCode).toBe('DOMAIN_EXCEPTION');
    expect(core.getLifecycleManager().get('domain:energy')?.state).toBe('EN_ERREUR');

    const blocked = core.invokeDomain(
      'energy',
      { dailyWh: 100, autonomyDays: 2, systemVoltage: 12, peakSunHours: 5 }
    );
    expect(blocked.errorCode).toBe('SPECIALIZED_DOMAIN_RECOVERY_REQUIRED');

    expect((await core.recoverSpecializedDomain('energy', () => false)).ok).toBe(false);
    expect(core.getLifecycleManager().get('domain:energy')?.state).toBe('EN_ERREUR');
    expect((await core.recoverSpecializedDomain('energy', () => true)).ok).toBe(true);
    expect(core.getLifecycleManager().get('domain:energy')?.state).toBe('PRET');

    const recovered = core.invokeDomain(
      'energy',
      { dailyWh: 100, autonomyDays: 2, systemVoltage: 12, peakSunHours: 5 }
    );
    expect(recovered.ok).toBe(true);
  });

  it('checks all twelve declared connections without marking unregistered main domains ready', () => {
    const { core } = createCore();
    const connections = core.verifyConnections({ hasMainDomains: true });
    expect(connections).toHaveLength(12);
    expect(new Set(connections.map((item) => item.id)).size).toBe(12);
    expect(connections.find((item) => item.id === 'core-to-specialized-domains')?.status).toBe('OK');
    expect(connections.find((item) => item.id === 'core-to-transversal-groups')?.status).toBe('OK');
    expect(connections.find((item) => item.id === 'core-to-main-domains')?.status).toBe('CONNEXION_PREPAREE');
  });

  it('requires explicit activation of perception group 7 and stops sensors when it is suspended', () => {
    const { core } = createCore();
    expect(core.setSensor('camera', true, true).ok).toBe(false);
    expect(core.activateTransversalGroup(7, true).ok).toBe(true);
    expect(core.setSensor('camera', true, true).ok).toBe(true);
    expect(core.getSensors().camera).toBe(true);
    expect(core.suspendTransversalGroup(7).ok).toBe(true);
    expect(core.getSensors().camera).toBe(false);
    expect(core.getLifecycleManager().get('group:7')?.state).toBe('SUSPENDU');
  });

  it('keeps the CORE-to-32-main-domains connection prepared until all executors are source-verified and ready', () => {
    const { core } = createCore();
    const connection = core.verifyConnections({ hasMainDomains: true })
      .find((item) => item.id === 'core-to-main-domains');
    expect(connection?.status).toBe('CONNEXION_PREPAREE');
    expect(connection?.validationStatus).toBe('PENDING');
  });

  it('keeps the 32-domain count separate from verified and executable domains', () => {
    const { core } = createCore();
    expect(core.getMainDomainRuntimeSnapshot()).toMatchObject({
      expectedDomains: 32,
      registeredSpecifications: 0,
      sourceVerifiedSpecifications: 0,
      registeredExecutors: 0,
      executableDomains: 0,
      validationStatus: 'NOT_VALIDATED',
    });
  });
});
