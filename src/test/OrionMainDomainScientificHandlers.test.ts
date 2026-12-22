import { describe, expect, it, vi } from 'vitest';
import { createOrionMainDomain14Handlers } from '../core/OrionMainDomainScientificHandlers';
import { ORION_MAIN_DOMAIN_DEFINITIONS } from '../core/OrionMainDomainCatalog';

describe('main domain 14 — scientific and technical analysis', () => {
  const domain = ORION_MAIN_DOMAIN_DEFINITIONS[13];
  const modelGateway = {
    generate: vi.fn(async () => ({ answer: 'Analyse avec hypothèses explicites.', provider: 'qwen-local' })),
  } as never;
  const handlers = createOrionMainDomain14Handlers(modelGateway);
  const context = { taskId: 'science-test', requestedBy: 'core' as const };

  it('registers every catalog capability', () => {
    expect(Object.keys(handlers)).toHaveLength(domain.capabilities.length);
  });

  it('uses the model only with current input and no memory injection', async () => {
    const output = await handlers['main-domain-14:Analyse technique'](
      { problem: 'Étudier un circuit RC.' }, context, domain,
    ) as Record<string, unknown>;
    expect(output).toMatchObject({ analysis: 'Analyse avec hypothèses explicites.', persistence: 'NONE' });
    expect(modelGateway.generate).toHaveBeenCalledWith(expect.objectContaining({
      conversation: [], memories: [], knowledge: [],
    }));
  });

  it('compares dimension vectors and reports exact mismatches', () => {
    const output = handlers['main-domain-14:Vérification dimensionnelle'](
      { leftDimension: { L: 1, T: -1 }, rightDimension: { L: 1, T: -2 } },
      context, domain,
    ) as { consistent: boolean; difference: Array<{ dimension: string }> };
    expect(output.consistent).toBe(false);
    expect(output.difference).toEqual([{ dimension: 'T', leftExponent: -1, rightExponent: -2 }]);
  });

  it('rejects invalid dimension exponents', () => {
    expect(() => handlers['main-domain-14:Vérification dimensionnelle'](
      { leftDimension: { L: 1.5 }, rightDimension: { L: 1 } }, context, domain,
    )).toThrow('DIMENSION_VECTOR_INVALID');
  });
});
