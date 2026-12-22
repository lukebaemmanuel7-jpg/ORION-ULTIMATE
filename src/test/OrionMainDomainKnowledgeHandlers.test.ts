import { describe, expect, it, vi } from 'vitest';
import { createOrionMainDomain16Handlers } from '../core/OrionMainDomainKnowledgeHandlers';
import { ORION_MAIN_DOMAIN_DEFINITIONS } from '../core/OrionMainDomainCatalog';

describe('main domain 16 — knowledge library and watch', () => {
  const domain = ORION_MAIN_DOMAIN_DEFINITIONS[15];
  const provider = { id: 'web-test', label: 'Test', search: vi.fn(async () => [{ title: 'Finding', content: 'Result', source: 'https://example.test' }]) };
  const port = {
    searchLocal: vi.fn(() => [{ id: 'k1', title: 'Local fact', content: 'Fact', source: 'source:1', createdAtMillis: 1_000 }]),
    searchProvider: provider,
    externalSearchEnabled: vi.fn(() => true),
  };
  const handlers = createOrionMainDomain16Handlers(port);
  const context = { taskId: 'knowledge-test', requestedBy: 'core' as const };

  it('registers every catalog capability', () => {
    expect(Object.keys(handlers)).toHaveLength(domain.capabilities.length);
  });

  it('indexes local knowledge without performing a write', () => {
    const output = handlers['main-domain-16:Indexation'](
      { query: 'fact' }, context, domain,
    ) as Record<string, unknown>;
    expect(output).toMatchObject({ total: 1, writePerformed: false });
  });

  it('proposes watch findings but never performs durable learning', async () => {
    const output = await handlers['main-domain-16:Veille'](
      { query: 'nouveautés' }, context, domain,
    ) as Record<string, unknown>;
    expect(output).toMatchObject({
      updateProposalOnly: true,
      durableLearningPerformed: false,
      requiresExplicitApprovalForPersistence: true,
    });
  });

  it('evaluates freshness and traces provenance', () => {
    const freshness = handlers['main-domain-16:Évaluation de fraîcheur'](
      { nowMillis: 86_401_000, maxAgeDays: 1, items: [{ id: 'a', title: 'A', createdAtMillis: 1_000 }] },
      context, domain,
    ) as { items: Array<{ freshness: string }> };
    expect(freshness.items[0].freshness).toBe('CURRENT');
    const trace = handlers['main-domain-16:Traçabilité des connaissances'](
      { query: 'fact' }, context, domain,
    ) as { provenance: Array<{ provenancePresent: boolean }> };
    expect(trace.provenance[0].provenancePresent).toBe(true);
  });

  it('respects external search disablement', async () => {
    port.externalSearchEnabled.mockReturnValue(false);
    await expect(handlers['main-domain-16:Veille'](
      { query: 'nouveautés' }, context, domain,
    )).rejects.toThrow('EXTERNAL_SEARCH_DISABLED');
  });
});
