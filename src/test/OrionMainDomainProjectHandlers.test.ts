import { describe, expect, it, vi } from 'vitest';
import { createOrionMainDomain11Handlers } from '../core/OrionMainDomainProjectHandlers';
import { ORION_MAIN_DOMAIN_DEFINITIONS } from '../core/OrionMainDomainCatalog';

describe('main domain 11 — project management', () => {
  const domain = ORION_MAIN_DOMAIN_DEFINITIONS[10];
  const modelGateway = {
    generate: vi.fn(async () => ({ answer: 'Analyse structurée.', provider: 'qwen-local', model: 'qwen-test' })),
  };
  const handlers = createOrionMainDomain11Handlers(modelGateway as never);
  const context = { taskId: 'project-test', requestedBy: 'core' as const };

  it('registers every catalog capability', () => {
    expect(Object.keys(handlers)).toHaveLength(domain.capabilities.length);
  });

  it('uses Qwen without conversation or memory injection and requires CORE validation', async () => {
    const output = await handlers['main-domain-11:Découpage en lots'](
      { project: 'Projet test : livrer une application.' }, context, domain,
    ) as Record<string, unknown>;
    expect(output).toMatchObject({
      analysis: 'Analyse structurée.',
      engine: 'qwen-local',
      persistence: 'NONE',
      externalAction: 'NONE',
      requiresCoreValidation: true,
    });
    expect(modelGateway.generate).toHaveBeenCalledWith(expect.objectContaining({
      conversation: [], memories: [], knowledge: [],
    }));
  });

  it('rejects missing project context', async () => {
    await expect(handlers['main-domain-11:Gestion des dépendances'](
      {}, context, domain,
    )).rejects.toThrow('PROJECT_CONTEXT_REQUIRED');
  });
});
