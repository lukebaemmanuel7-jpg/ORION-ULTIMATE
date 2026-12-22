import { describe, expect, it, vi } from 'vitest';
import { createOrionMainDomain13Handlers } from '../core/OrionMainDomainResearchHandlers';
import { ORION_MAIN_DOMAIN_DEFINITIONS } from '../core/OrionMainDomainCatalog';

describe('main domain 13 — documentary and web research', () => {
  const domain = ORION_MAIN_DOMAIN_DEFINITIONS[12];
  const item = { title: 'Source A', content: 'Information', source: 'https://example.test/a' };
  const searchProvider = { id: 'test-search', label: 'Test', search: vi.fn(async () => [item]) };
  const port = {
    searchProvider,
    searchLocal: vi.fn(() => [{ title: 'Local', content: 'Local info', source: 'local:1' }]),
    externalSearchEnabled: vi.fn(() => true),
  };
  const handlers = createOrionMainDomain13Handlers(port);
  const context = { taskId: 'research-test', requestedBy: 'core' as const };

  it('registers all catalog capabilities', () => {
    expect(Object.keys(handlers)).toHaveLength(domain.capabilities.length);
  });

  it('runs web research through the configured provider', async () => {
    const output = await handlers['main-domain-13:Recherche web'](
      { query: 'ORION' }, context, domain,
    ) as Record<string, unknown>;
    expect(output).toMatchObject({ query: 'ORION', provider: 'test-search', persistence: 'NONE' });
    expect(searchProvider.search).toHaveBeenCalledOnce();
  });

  it('keeps local document research separate from external search', () => {
    const output = handlers['main-domain-13:Recherche documentaire'](
      { query: 'ORION' }, context, domain,
    ) as Record<string, unknown>;
    expect(output).toMatchObject({ repository: 'authorized-local-knowledge', sourceCount: 1 });
    expect(searchProvider.search).toHaveBeenCalledOnce();
  });

  it('requires external search permission and reports cross-source limitations', async () => {
    port.externalSearchEnabled.mockReturnValue(false);
    await expect(handlers['main-domain-13:Recherche web'](
      { query: 'ORION' }, context, domain,
    )).rejects.toThrow('EXTERNAL_SEARCH_DISABLED');
    port.externalSearchEnabled.mockReturnValue(true);
    const output = await handlers['main-domain-13:Vérification croisée'](
      { query: 'ORION' }, context, domain,
    ) as { resultSets: { primary: unknown[]; secondary: unknown[] }; limitation: string };
    expect(output.resultSets.primary).toHaveLength(1);
    expect(output.resultSets.secondary).toHaveLength(1);
    expect(output.limitation).toContain('indépendance');
  });
});
