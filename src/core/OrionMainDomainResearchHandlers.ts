import type { OrionMainDomainCapabilityHandlers } from './OrionMainDomainExecutors';
import type { OrionKnowledgeItem, OrionSearchProvider } from './types';

export interface OrionResearchRuntimePort {
  searchProvider: OrionSearchProvider;
  searchLocal(query: string, limit: number): OrionKnowledgeItem[];
  externalSearchEnabled(): boolean;
}

function readQuery(input: Readonly<Record<string, unknown>>): string {
  const query = typeof input.query === 'string' ? input.query.trim() : '';
  if (!query || query.length > 2_000) throw new Error('RESEARCH_QUERY_REQUIRED_OR_TOO_LONG');
  return query;
}

export function createOrionMainDomain13Handlers(port: OrionResearchRuntimePort): OrionMainDomainCapabilityHandlers {
  return {
    'main-domain-13:Recherche web': async (input, context) => {
      if (!port.externalSearchEnabled()) throw new Error('EXTERNAL_SEARCH_DISABLED');
      const query = readQuery(input);
      const results = await port.searchProvider.search(query, 10, context.signal);
      if (context.signal?.aborted) throw new Error('ABORTED');
      return { query, provider: port.searchProvider.id, results, sourceCount: results.length, persistence: 'NONE', requiresCoreValidation: true };
    },
    'main-domain-13:Recherche documentaire': (input) => {
      const query = readQuery(input);
      const results = port.searchLocal(query, 20);
      return { query, repository: 'authorized-local-knowledge', results, sourceCount: results.length, persistence: 'NONE', requiresCoreValidation: true };
    },
    'main-domain-13:Vérification croisée': async (input, context) => {
      if (!port.externalSearchEnabled()) throw new Error('EXTERNAL_SEARCH_DISABLED');
      const query = readQuery(input);
      const secondaryQuery = typeof input.secondaryQuery === 'string' && input.secondaryQuery.trim()
        ? input.secondaryQuery.trim().slice(0, 2_000) : query;
      const [primary, secondary] = await Promise.all([
        port.searchProvider.search(query, 8, context.signal),
        port.searchProvider.search(secondaryQuery, 8, context.signal),
      ]);
      if (context.signal?.aborted) throw new Error('ABORTED');
      const local = port.searchLocal(query, 10);
      const unique = new Map<string, OrionKnowledgeItem>();
      for (const [index, item] of [...primary, ...secondary, ...local].entries()) {
        const key = item.source || item.id || item.title + ':' + index;
        if (!unique.has(key)) unique.set(key, item);
      }
      return {
        query,
        secondaryQuery,
        provider: port.searchProvider.id,
        resultSets: { primary, secondary, local },
        distinctSourceKeys: [...unique.keys()],
        limitation: 'Le recoupement rassemble des sources; CORE doit encore vérifier leur indépendance, date et cohérence.',
        persistence: 'NONE',
        requiresCoreValidation: true,
      };
    },
  };
}
