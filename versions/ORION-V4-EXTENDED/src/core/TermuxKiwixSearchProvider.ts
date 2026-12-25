import { OrionApiAdapter } from './OrionApiAdapter';
import { OrionKnowledgeItem, OrionSearchProvider } from './types';

/** Retrieves snippets from locally stored, SHA-256-verified ZIM archives. No network access. */
export class TermuxKiwixSearchProvider implements OrionSearchProvider {
  readonly id = 'termux-kiwix-local';
  readonly label = 'Bibliothèque locale Kiwix';

  constructor(private readonly tokenProvider: () => string) {}

  async search(query: string, limit: number, signal?: AbortSignal): Promise<OrionKnowledgeItem[]> {
    if (!query.trim() || limit <= 0 || signal?.aborted || !this.tokenProvider().trim()) return [];
    const api = new OrionApiAdapter({ tokenProvider: this.tokenProvider });
    const result = await api.searchKiwix(query, undefined, Math.min(10, limit), 12000);
    if (!result.ok || signal?.aborted) return [];
    return result.data.map((item) => ({
      title: item.title || item.book_title,
      content: [item.book_title, item.snippet].filter(Boolean).join('\n'),
      source: `kiwix://local/${item.sha256}/${encodeURIComponent(item.path)}`,
      createdAtMillis: Date.now(),
    }));
  }
}
