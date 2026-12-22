import { OrionApiAdapter } from './OrionApiAdapter';
import { OrionKnowledgeItem, OrionSearchProvider } from './types';

/** Authenticated Termux-side research provider. Results remain transient until CORE/user approval. */
export class TermuxWebResearchProvider implements OrionSearchProvider {
  readonly id = 'termux-web-research';
  readonly label = 'Recherche Web ORION / Termux';

  constructor(private readonly tokenProvider: () => string) {}

  async search(query: string, limit: number, signal?: AbortSignal): Promise<OrionKnowledgeItem[]> {
    if (!query.trim() || limit <= 0 || signal?.aborted || !this.tokenProvider().trim()) return [];
    const api = new OrionApiAdapter({ tokenProvider: this.tokenProvider });
    const result = await api.searchWebResearch(query, 18000);
    if (!result.ok || signal?.aborted) return [];
    const raw = result.data.results;
    if (!Array.isArray(raw)) return [];
    return raw.slice(0, Math.min(5, limit)).flatMap((item): OrionKnowledgeItem[] => {
      if (!item || typeof item !== 'object') return [];
      const value = item as Record<string, unknown>;
      if (typeof value.title !== 'string' || typeof value.snippet !== 'string' || typeof value.canonical_url !== 'string') return [];
      if (!value.canonical_url.startsWith('https://')) return [];
      return [{
        title: value.title.slice(0, 240),
        content: value.snippet.slice(0, 1200),
        source: value.canonical_url,
        createdAtMillis: typeof value.collected_at === 'number' ? value.collected_at * 1000 : Date.now(),
      }];
    });
  }
}
