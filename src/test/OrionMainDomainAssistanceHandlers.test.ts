import { describe, expect, it, vi } from 'vitest';
import { createOrionMainDomain12Handlers } from '../core/OrionMainDomainAssistanceHandlers';
import { ORION_MAIN_DOMAIN_DEFINITIONS } from '../core/OrionMainDomainCatalog';

describe('main domain 12 — personal assistance', () => {
  const domain = ORION_MAIN_DOMAIN_DEFINITIONS[11];
  const modelGateway = {
    generate: vi.fn(async () => ({ answer: 'Étapes proposées et points à vérifier.', provider: 'qwen-local' })),
  };
  const handlers = createOrionMainDomain12Handlers(modelGateway as never);
  const context = { taskId: 'assistance-test', requestedBy: 'core' as const };

  it('registers all declared capabilities', () => {
    expect(Object.keys(handlers)).toHaveLength(domain.capabilities.length);
  });

  it('prepares guidance without memory injection or external actions', async () => {
    const output = await handlers['main-domain-12:Préparation de démarches'](
      { request: 'Préparer un dossier de candidature.' }, context, domain,
    ) as Record<string, unknown>;
    expect(output).toMatchObject({
      guidance: 'Étapes proposées et points à vérifier.',
      engine: 'qwen-local',
      externalActions: 'NONE',
      persistence: 'NONE',
      requiresCoreValidation: true,
    });
    expect(modelGateway.generate).toHaveBeenCalledWith(expect.objectContaining({
      conversation: [], memories: [], knowledge: [],
    }));
  });

  it('rejects empty requests', async () => {
    await expect(handlers['main-domain-12:Suivi de demandes'](
      {}, context, domain,
    )).rejects.toThrow('ASSISTANCE_REQUEST_REQUIRED');
  });
});
