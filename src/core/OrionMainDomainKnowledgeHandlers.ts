import type { OrionMainDomainCapabilityHandlers } from './OrionMainDomainExecutors';
import type { OrionKnowledgeItem, OrionSearchProvider } from './types';

export interface OrionKnowledgeRuntimePort {
  searchLocal(query: string, limit: number): OrionKnowledgeItem[];
  searchProvider: OrionSearchProvider;
  externalSearchEnabled(): boolean;
}
function queryOf(input: Readonly<Record<string, unknown>>): string {
  const query = typeof input.query === 'string' ? input.query.trim() : '';
  if (!query || query.length > 2_000) throw new Error('KNOWLEDGE_QUERY_REQUIRED_OR_TOO_LONG');
  return query;
}

export function createOrionMainDomain16Handlers(port: OrionKnowledgeRuntimePort): OrionMainDomainCapabilityHandlers {
  return {
    'main-domain-16:Indexation': (input) => {
      const query = queryOf(input);
      const results = port.searchLocal(query, 30);
      return {
        query,
        indexProposal: results.map((item) => ({
          id: item.id ?? null, title: item.title, source: item.source ?? null,
          createdAtMillis: item.createdAtMillis ?? null,
        })),
        total: results.length,
        indexingProposalOnly: true,
        writePerformed: false,
        requiresCoreValidation: true,
      };
    },
    'main-domain-16:Veille': async (input, context) => {
      if (!port.externalSearchEnabled()) throw new Error('EXTERNAL_SEARCH_DISABLED');
      const query = queryOf(input);
      const results = await port.searchProvider.search(query, 15, context.signal);
      if (context.signal?.aborted) throw new Error('ABORTED');
      return {
        query, provider: port.searchProvider.id,
        findings: results,
        updateProposalOnly: true,
        durableLearningPerformed: false,
        requiresExplicitApprovalForPersistence: true,
        requiresCoreValidation: true,
      };
    },
    'main-domain-16:Évaluation de fraîcheur': (input) => {
      const now = typeof input.nowMillis === 'number' ? input.nowMillis : Date.now();
      const maxAgeDays = typeof input.maxAgeDays === 'number' && input.maxAgeDays >= 0 ? input.maxAgeDays : 365;
      if (!Array.isArray(input.items) || input.items.length > 500) throw new Error('KNOWLEDGE_ITEMS_REQUIRED');
      const items = (input.items as unknown[]).map((raw) => {
        if (!raw || typeof raw !== 'object') throw new Error('KNOWLEDGE_ITEM_INVALID');
        const item = raw as Record<string, unknown>;
        const timestamp = typeof item.createdAtMillis === 'number' ? item.createdAtMillis : null;
        const ageDays = timestamp === null ? null : Math.max(0, (now - timestamp) / 86_400_000);
        return {
          id: typeof item.id === 'string' ? item.id : null,
          title: typeof item.title === 'string' ? item.title : 'Sans titre',
          ageDays,
          freshness: ageDays === null ? 'UNKNOWN' : ageDays <= maxAgeDays ? 'CURRENT' : 'STALE',
          sourcePresent: typeof item.source === 'string' && Boolean(item.source.trim()),
        };
      });
      return { items, maxAgeDays, evaluatedAtMillis: now, persistence: 'NONE', requiresCoreValidation: true };
    },
    'main-domain-16:Traçabilité des connaissances': (input) => {
      const query = queryOf(input);
      const results = port.searchLocal(query, 50);
      return {
        query,
        provenance: results.map((item) => ({
          id: item.id ?? null,
          title: item.title,
          source: item.source ?? null,
          createdAtMillis: item.createdAtMillis ?? null,
          provenancePresent: Boolean(item.source),
        })),
        limitation: 'La présence d’une source ne garantit pas à elle seule son exactitude ou son indépendance.',
        requiresCoreValidation: true,
      };
    },
  };
}
