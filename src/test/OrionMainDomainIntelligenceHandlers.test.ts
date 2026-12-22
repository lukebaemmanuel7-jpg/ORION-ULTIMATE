import { describe, expect, it, vi } from 'vitest';
import { createOrionMainDomain01Handlers } from '../core/OrionMainDomainIntelligenceHandlers';
import { ORION_MAIN_DOMAIN_DEFINITIONS } from '../core/OrionMainDomainCatalog';

describe('main domain 01 — linguistic capabilities', () => {
  const domain = ORION_MAIN_DOMAIN_DEFINITIONS[0];
  const context = { taskId: 'test-task', requestedBy: 'core' as const };

  it('provides a handler for every declared domain-01 capability', () => {
    const handlers = createOrionMainDomain01Handlers({
      generate: vi.fn(async () => ({ answer: 'Analyse structurée.', provider: 'mock-qwen' })),
    });
    for (const capability of domain.capabilities) {
      expect(handlers['main-domain-01:' + capability]).toBeTypeOf('function');
    }
    expect(Object.keys(handlers)).toHaveLength(domain.capabilities.length);
  });

  it('routes each capability through the language gateway without memory injection', async () => {
    const generate = vi.fn(async () => ({
      answer: 'Langue : français. Intention : demander une explication.',
      provider: 'mock-qwen',
      model: 'mock-model',
    }));
    const handlers = createOrionMainDomain01Handlers({ generate });
    for (const capability of domain.capabilities) {
      const result = await handlers['main-domain-01:' + capability](
        { message: 'Explique le fonctionnement de CORE.' },
        context,
        domain,
      );
      expect(result).toMatchObject({
        capability,
        languageEngine: 'mock-qwen',
        source: 'current-request-only',
        requiresCoreValidation: true,
      });
    }
    expect(generate).toHaveBeenCalledTimes(domain.capabilities.length);
    for (const call of generate.mock.calls) {
      expect(call[0].conversation).toEqual([]);
      expect(call[0].memories).toEqual([]);
      expect(call[0].knowledge).toEqual([]);
    }
  });

  it('rejects missing messages and unavailable language engines', async () => {
    const handlers = createOrionMainDomain01Handlers({
      generate: vi.fn(async () => null),
    });
    await expect(
      handlers['main-domain-01:' + domain.capabilities[0]]({}, context, domain),
    ).rejects.toThrow('MESSAGE_REQUIRED');
    await expect(
      handlers['main-domain-01:' + domain.capabilities[0]](
        { message: 'Bonjour ORION.' }, context, domain,
      ),
    ).rejects.toThrow('LINGUISTIC_ENGINE_UNAVAILABLE');
  });
});
