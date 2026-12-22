import { describe, expect, it, vi } from 'vitest';
import {
  createOrionMainDomain21Handlers, createOrionMainDomain22Handlers,
  createOrionMainDomain23Handlers, createOrionMainDomain24Handlers,
  createOrionMainDomain25Handlers, createOrionMainDomain26Handlers,
  createOrionMainDomain27Handlers, createOrionMainDomain28Handlers,
  createOrionMainDomain29Handlers, createOrionMainDomain30Handlers,
  createOrionMainDomain31Handlers, createOrionMainDomain32Handlers,
} from '../core/OrionMainDomainRemainingHandlers';
import { ORION_MAIN_DOMAIN_DEFINITIONS } from '../core/OrionMainDomainCatalog';

describe('main domains 21–32 — remaining capability contracts', () => {
  const model = { generate: vi.fn(async () => ({ answer: 'Analyse fournie.', provider: 'qwen-local' })) } as never;
  const context = { taskId: 'remaining-test', requestedBy: 'core' as const };
  const factories = [
    createOrionMainDomain21Handlers(model), createOrionMainDomain22Handlers(model),
    createOrionMainDomain23Handlers(model), createOrionMainDomain24Handlers(model),
    createOrionMainDomain25Handlers(model), createOrionMainDomain26Handlers({
      planRoute: vi.fn(async () => ({ durationMinutes: 30 })),
    }),
    createOrionMainDomain27Handlers({
      inspectHome: vi.fn(async () => ({ devices: 2 })),
      proposeScenario: vi.fn(async () => ({ steps: 2 })),
      diagnoseAvailability: vi.fn(async () => ({ available: true })),
    }),
    createOrionMainDomain28Handlers(model), createOrionMainDomain29Handlers(model),
    createOrionMainDomain30Handlers(model), createOrionMainDomain31Handlers(),
    createOrionMainDomain32Handlers({
      inspectBackupState: vi.fn(async () => ({ backups: 1 })),
      prepareBackupPlan: vi.fn(async () => ({ plan: 'proposal' })),
      assessRestoreReadiness: vi.fn(async () => ({ ready: true })),
    }),
  ];

  it('registers every declared capability for domains 21–32', () => {
    for (let index = 0; index < factories.length; index++) {
      const domain = ORION_MAIN_DOMAIN_DEFINITIONS[index + 20];
      expect(Object.keys(factories[index]).sort()).toEqual(
        domain.capabilities.map((capability) => domain.id + ':' + capability).sort(),
      );
    }
  });

  it('keeps creative and physical automation capabilities as proposals only', async () => {
    const visual = await factories[1]['main-domain-22:Production média'](
      { brief: 'Créer une affiche de lancement.', title: 'ORION', subtitle: 'Comprendre. Anticiper. Analyser. Agir.' }, context, ORION_MAIN_DOMAIN_DEFINITIONS[21],
    ) as Record<string, unknown>;
    const robot = await factories[3]['main-domain-24:Automatisation logicielle'](
      { request: 'Préparer un scénario simulé.' }, context, ORION_MAIN_DOMAIN_DEFINITIONS[23],
    ) as Record<string, unknown>;
    expect(visual).toMatchObject({ generationMethod: 'deterministic-safe-svg-template', persistence: 'NONE', externalAction: 'NONE' });
    expect((visual.artifact as { content: string }).content).toContain('<svg');
    expect(robot).toMatchObject({ persistence: 'NONE', externalAction: 'NONE' });
  });

  it('bounds local audio and video generation inputs before using browser encoders', async () => {
    await expect(factories[1]['main-domain-22:Production média'](
      { mediaType: 'audio-tone', frequency: 90, durationSeconds: 3 }, context, ORION_MAIN_DOMAIN_DEFINITIONS[21],
    )).rejects.toThrow('AUDIO_PARAMETERS_INVALID');
    await expect(factories[1]['main-domain-22:Production média'](
      { mediaType: 'audio-tone', frequency: 440, durationSeconds: 13 }, context, ORION_MAIN_DOMAIN_DEFINITIONS[21],
    )).rejects.toThrow('AUDIO_PARAMETERS_INVALID');
    await expect(factories[1]['main-domain-22:Production média'](
      { mediaType: 'video-title', title: 'ORION', durationSeconds: 1 }, context, ORION_MAIN_DOMAIN_DEFINITIONS[21],
    )).rejects.toThrow('VIDEO_PARAMETERS_INVALID');
    await expect(factories[1]['main-domain-22:Production média'](
      { mediaType: 'video-title', title: 'x'.repeat(121), durationSeconds: 4 }, context, ORION_MAIN_DOMAIN_DEFINITIONS[21],
    )).rejects.toThrow('VIDEO_PARAMETERS_INVALID');
  });

  it('runs bounded simulations and labels results as simulated', () => {
    const output = factories[2]['main-domain-23:Simulation'](
      { initialValue: 100, ratePerStep: 0.1, steps: 2, modelType: 'compound-growth' },
      context, ORION_MAIN_DOMAIN_DEFINITIONS[22],
    ) as Record<string, unknown>;
    expect(output).toMatchObject({ finalValue: 121, resultType: 'SIMULATED_NOT_OBSERVED' });
  });

  it('requires location consent and keeps home scenarios unexecuted', async () => {
    await expect(factories[5]['main-domain-26:Planification de trajet'](
      { origin: 'A', destination: 'B' }, context, ORION_MAIN_DOMAIN_DEFINITIONS[25],
    )).rejects.toThrow('ROUTE_INPUT_AND_CONSENT_REQUIRED');
    const home = await factories[6]['main-domain-27:Scénarios domestiques'](
      { scenario: 'Éclairage soirée' }, context, ORION_MAIN_DOMAIN_DEFINITIONS[26],
    ) as Record<string, unknown>;
    expect(home).toMatchObject({ executionPerformed: false, explicitApprovalRequired: true });
  });

  it('calculates budget and compound finance without performing transactions', () => {
    const budget = factories[8]['main-domain-29:Analyse budgétaire'](
      { items: [{ label: 'A', amount: 10 }, { label: 'B', amount: 5 }] },
      context, ORION_MAIN_DOMAIN_DEFINITIONS[28],
    ) as Record<string, unknown>;
    const finance = factories[8]['main-domain-29:Calcul financier'](
      { principal: 100, annualRate: 0.1, years: 2 },
      context, ORION_MAIN_DOMAIN_DEFINITIONS[28],
    ) as Record<string, unknown>;
    expect(budget).toMatchObject({ total: 15, transactionPerformed: false });
    expect(finance).toMatchObject({ simpleInterestTotal: 120, compoundTotal: 121, transactionPerformed: false });
  });

  it('computes descriptive statistics and keeps backup operations non-executing', async () => {
    const stats = factories[10]['main-domain-31:Analyse statistique'](
      { values: [1, 2, 3] }, context, ORION_MAIN_DOMAIN_DEFINITIONS[30],
    ) as Record<string, unknown>;
    const backup = await factories[11]['main-domain-32:Sauvegarde'](
      {}, context, ORION_MAIN_DOMAIN_DEFINITIONS[31],
    ) as Record<string, unknown>;
    expect(stats).toMatchObject({ count: 3, mean: 2, median: 2 });
    expect(backup).toMatchObject({ backupCreated: false, requiresExplicitApprovalForBackupWrite: true });
  });
});
