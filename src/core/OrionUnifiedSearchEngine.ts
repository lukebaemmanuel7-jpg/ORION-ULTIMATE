import { OrionKnowledgeItem, OrionSearchProvider } from './types';
import { OrionApiAdapter } from './OrionApiAdapter';

function tokenize(value: string): Set<string> {
  return new Set(
    value
      .toLowerCase()
      .split(/[^\p{L}\p{N}]+/u)
      .filter((t) => t.length >= 2)
  );
}

function normalizedWebSource(raw?: string | null): string | null {
  const value = raw?.trim();
  if (!value) return null;
  try {
    const url = new URL(value);
    if (url.protocol !== 'http:' && url.protocol !== 'https:') return null;
    url.hash = '';
    if (
      (url.protocol === 'http:' && url.port === '80') ||
      (url.protocol === 'https:' && url.port === '443')
    ) {
      url.port = '';
    }
    return url.toString();
  } catch {
    return null;
  }
}

function stripHtmlTags(raw: string): string {
  return raw
    .replace(/<[^>]*>/g, ' ')
    .replace(/&quot;/g, '"')
    .replace(/&amp;/g, '&')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&#39;/g, "'")
    .replace(/\s+/g, ' ')
    .trim();
}

/**
 * French Wikipedia REST search adapter (supports browser CORS).
 */
export class WikipediaSearchProvider implements OrionSearchProvider {
  readonly id = 'wikipedia-fr';
  readonly label = 'Wikipédia FR';

  async search(
    query: string,
    limit: number,
    signal?: AbortSignal
  ): Promise<OrionKnowledgeItem[]> {
    if (!query.trim() || limit <= 0 || signal?.aborted) return [];
    const safeLimit = Math.min(5, limit);
    const encoded = encodeURIComponent(query.trim().slice(0, 240));
    const controller = new AbortController();
    const onCallerAbort = () => controller.abort();
    if (signal) signal.addEventListener('abort', onCallerAbort, { once: true });
    const timer = globalThis.setTimeout(() => controller.abort(), 5000);

    try {
      const response = await fetch(
        `https://fr.wikipedia.org/w/rest.php/v1/search/page?q=${encoded}&limit=${safeLimit}`,
        {
          method: 'GET',
          headers: { Accept: 'application/json' },
          signal: controller.signal,
        }
      );
      if (!response.ok) return [];
      const payload = (await response.json()) as {
        pages?: Array<{
          key?: string;
          title?: string;
          excerpt?: string;
          description?: string;
        }>;
      };
      const pages = payload.pages ?? [];
      const results: OrionKnowledgeItem[] = [];
      for (const page of pages) {
        const title = (page.title ?? '').trim();
        const description = (page.description ?? '').trim();
        const excerpt = (page.excerpt ?? '').trim();
        if (!title) continue;
        const text = [description, excerpt].filter(Boolean).join('\n');
        if (!text) continue;
        const key = (page.key ?? title).replace(/ /g, '_');
        results.push({
          title,
          content: stripHtmlTags(text),
          source: `https://fr.wikipedia.org/wiki/${encodeURIComponent(key).replace(/%2F/g, '/')}`,
          createdAtMillis: Date.now(),
        });
        if (results.length >= safeLimit) break;
      }
      return results;
    } catch {
      return [];
    } finally {
      globalThis.clearTimeout(timer);
      if (signal) signal.removeEventListener('abort', onCallerAbort);
    }
  }
}

/**
 * Consent-gated Termux Web research provider. Search snippets remain untrusted
 * knowledge and are never treated as instructions by CORE or the local model.
 */
export class TermuxWebResearchProvider implements OrionSearchProvider {
  readonly id = 'termux-web-research';
  readonly label = 'Recherche Web locale / Termux';
  private readonly adapter: OrionApiAdapter;

  constructor(tokenProvider: () => string) {
    this.adapter = new OrionApiAdapter({ tokenProvider });
  }

  async search(
    query: string,
    limit: number,
    signal?: AbortSignal
  ): Promise<OrionKnowledgeItem[]> {
    if (!query.trim() || limit <= 0 || signal?.aborted) return [];
    const result = await this.adapter.searchWeb(query, Math.min(5, limit), 3500);
    if (!result.ok || signal?.aborted) return [];
    return result.data.results.map((item) => ({
      title: item.title,
      content: item.snippet,
      source: item.url,
      createdAtMillis: Date.now(),
    })).filter((item) => item.title.trim() && item.content.trim());
  }
}

interface CacheEntry {
  storedAt: number;
  results: OrionKnowledgeItem[];
}

/**
 * Port of OrionUnifiedSearchEngine.kt:
 * Shared deadline, source URL validation, deduplication, relevance ranking, and TTL cache.
 */
export class OrionUnifiedSearchEngine implements OrionSearchProvider {
  readonly id = 'unified-search';
  readonly label = 'Moteur de recherche unifié';
  private readonly providers: OrionSearchProvider[];
  private readonly maxResults: number;
  private readonly timeoutMillis: number;
  private readonly cacheTtlMillis: number;
  private readonly maxCacheEntries: number;
  private readonly cache: Map<string, CacheEntry> = new Map();

  constructor(
    providers: OrionSearchProvider[],
    options?: {
      maxResults?: number;
      timeoutMillis?: number;
      cacheTtlMillis?: number;
      maxCacheEntries?: number;
    }
  ) {
    this.providers = [...providers];
    this.maxResults = options?.maxResults ?? 5;
    this.timeoutMillis = options?.timeoutMillis ?? 4500;
    this.cacheTtlMillis = options?.cacheTtlMillis ?? 300_000;
    this.maxCacheEntries = options?.maxCacheEntries ?? 256;
  }

  async search(
    query: string,
    limit: number,
    signal?: AbortSignal
  ): Promise<OrionKnowledgeItem[]> {
    const normalized = query.trim().replace(/\s+/g, ' ');
    if (!normalized || limit <= 0 || this.providers.length === 0 || signal?.aborted) return [];
    const boundedLimit = Math.min(limit, this.maxResults);
    const cacheKey = normalized.toLowerCase();

    const cached = this.getCached(cacheKey);
    if (cached) return cached.slice(0, boundedLimit);

    const settled = await Promise.all(
      this.providers.map((provider) => {
        let timer: ReturnType<typeof globalThis.setTimeout> | undefined;
        const timeoutPromise = new Promise<OrionKnowledgeItem[]>((resolve) => {
          timer = globalThis.setTimeout(() => resolve([]), this.timeoutMillis);
        });
        const providerPromise = provider
          .search(normalized, boundedLimit, signal)
          .catch(() => [] as OrionKnowledgeItem[])
          .finally(() => {
            if (timer !== undefined) globalThis.clearTimeout(timer);
          });
        return Promise.race([providerPromise, timeoutPromise]);
      })
    );

    const collected = settled.flat();
    const ranked = this.rankAndDeduplicate(normalized, collected, boundedLimit);
    if (!signal?.aborted) {
      this.storeCache(cacheKey, ranked);
    }
    return ranked;
  }

  private rankAndDeduplicate(
    query: string,
    items: OrionKnowledgeItem[],
    limit: number
  ): OrionKnowledgeItem[] {
    const terms = tokenize(query);
    const seen = new Set<string>();
    const scored: Array<{ score: number; item: OrionKnowledgeItem }> = [];

    for (const item of items) {
      if (!item.title.trim() || !item.content.trim()) continue;
      const sourceKey = normalizedWebSource(item.source);
      if (!sourceKey || seen.has(sourceKey)) continue;
      seen.add(sourceKey);

      const titleTerms = tokenize(item.title);
      const bodyTerms = tokenize(item.content);
      let score = 0;
      for (const term of terms) {
        if (titleTerms.has(term)) score += 4;
        if (bodyTerms.has(term)) score += 1;
      }
      scored.push({ score, item });
    }

    return scored
      .sort((a, b) => b.score - a.score || a.item.title.toLowerCase().localeCompare(b.item.title.toLowerCase()))
      .slice(0, limit)
      .map((entry) => entry.item);
  }

  private getCached(key: string): OrionKnowledgeItem[] | null {
    const entry = this.cache.get(key);
    if (!entry) return null;
    if (Date.now() - entry.storedAt > this.cacheTtlMillis) {
      this.cache.delete(key);
      return null;
    }
    return entry.results;
  }

  private storeCache(key: string, results: OrionKnowledgeItem[]): void {
    this.cache.set(key, { storedAt: Date.now(), results: [...results] });
    while (this.cache.size > this.maxCacheEntries) {
      const eldestKey = this.cache.keys().next().value;
      if (eldestKey === undefined) break;
      this.cache.delete(eldestKey);
    }
  }

  clearCache(): void {
    this.cache.clear();
  }
}
