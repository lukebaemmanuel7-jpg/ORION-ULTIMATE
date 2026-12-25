import { describe, expect, it, vi } from 'vitest';
import { createOrionMainDomain17Handlers } from '../core/OrionMainDomainSoftwareHandlers';
import { ORION_MAIN_DOMAIN_DEFINITIONS } from '../core/OrionMainDomainCatalog';

describe('main domain 17 — software engineering', () => {
  const domain = ORION_MAIN_DOMAIN_DEFINITIONS[16];
  const modelGateway = {
    generate: vi.fn(async () => ({ answer: 'Proposition technique.', provider: 'qwen-local' })),
  };
  const handlers = createOrionMainDomain17Handlers(modelGateway as never);
  const context = { taskId: 'software-test', requestedBy: 'core' as const };

  it('registers every catalog capability', () => {
    expect(Object.keys(handlers)).toHaveLength(domain.capabilities.length);
  });

  it('returns proposals without repository mutation or command execution', async () => {
    const output = await handlers['main-domain-17:Revue de code'](
      { source: 'function add(a, b) { return a + b; }' }, context, domain,
    ) as Record<string, unknown>;
    expect(output).toMatchObject({
      proposal: 'Proposition technique.',
      repositoryMutation: 'NONE',
      commandExecution: 'NONE',
      requiresCoreValidation: true,
    });
    expect(modelGateway.generate).toHaveBeenCalledWith(expect.objectContaining({
      conversation: [], memories: [], knowledge: [],
    }));
  });

  it('rejects software context above the configured size limit', async () => {
    await expect(handlers['main-domain-17:Programmation'](
      { source: 'x'.repeat(20_001) }, context, domain,
    )).rejects.toThrow('SOFTWARE_CONTEXT_TOO_LONG');
  });

  it('does not call the language engine when the request is already aborted', async () => {
    const controller = new AbortController();
    controller.abort();
    const before = modelGateway.generate.mock.calls.length;
    await expect(handlers['main-domain-17:Programmation'](
      { source: 'const value = 1;' },
      { ...context, signal: controller.signal },
      domain,
    )).rejects.toThrow('ABORTED');
    expect(modelGateway.generate).toHaveBeenCalledTimes(before);
  });

  it('rejects missing software context', async () => {
    await expect(handlers['main-domain-17:Programmation'](
      {}, context, domain,
    )).rejects.toThrow('SOFTWARE_CONTEXT_REQUIRED');
  });
});
