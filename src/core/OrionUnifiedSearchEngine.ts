import { OrionKiwixLibrary } from './OrionKiwixLibrary';
import { OrionKnowledgeItem, OrionSearchProvider } from './types';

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

function isPrivateOrLoopbackHost(rawHost: string): boolean {
  const host = rawHost.trim().toLowerCase().replace(/^\[|\]$/g, '');
  if (!host) return true;
  if (
    host === 'localhost' ||
    host.endsWith('.localhost') ||
    host.endsWith('.local') ||
    host.endsWith('.internal') ||
    host === 'ip6-localhost' ||
    host === 'ip6-loopback'
  ) {
    return true;
  }

  // IPv4 dotted quad checks
  const ipv4Match = /^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$/.exec(host);
  if (ipv4Match) {
    const octets = ipv4Match.slice(1).map((n) => Number(n));
    if (octets.some((o) => Number.isNaN(o) || o < 0 || o > 255)) return true;
    const [a, b] = octets;
    if (a === 0 || a === 10 || a === 127) return true;
    if (a === 169 && b === 254) return true;
    if (a === 172 && b >= 16 && b <= 31) return true;
    if (a === 192 && b === 168) return true;
    if (a === 100 && b >= 64 && b <= 127) return true; // CGNAT 100.64.0.0/10
    if (a >= 224) return true; // multicast / reserved
    return false;
  }

  // Literal IPv6 checks (loopback, unspecified, ULA fc00::/7, link-local fe80::/10, mapped IPv4)
  if (host.includes(':')) {
    if (
      host === '::' ||
      host === '::1' ||
      host.startsWith('fe80:') ||
      host.startsWith('fc') ||
      host.startsWith('fd') ||
      host.startsWith('::ffff:')
    ) {
      return true;
    }
  }

  return false;
}

/**
 * Strict SSRF guard for user-configured or external OPDS / academic HTTPS feeds.
 * Allows only public HTTPS URLs without embedded credentials and outside private/loopback ranges.
 */
export function isSafePublicHttpsUrl(rawUrl?: string | null): URL | null {
  if (typeof rawUrl !== 'string') return null;
  const trimmed = rawUrl.trim();
  if (!trimmed || /[\u0000-\u001f\u007f]/.test(trimmed)) return null;
  try {
    const url = new URL(trimmed);
    if (url.protocol !== 'https:') return null;
    if (url.username || url.password) return null;
    if (isPrivateOrLoopbackHost(url.hostname)) return null;
    url.hash = '';
    return url;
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

function reconstructInvertedAbstract(index?: Record<string, number[]> | null): string {
  if (!index || typeof index !== 'object') return '';
  const words: Array<{ pos: number; word: string }> = [];
  for (const [word, positions] of Object.entries(index)) {
    if (!Array.isArray(positions)) continue;
    for (const pos of positions) {
      if (typeof pos === 'number' && Number.isInteger(pos) && pos >= 0 && pos < 120) {
        words.push({ pos, word });
      }
    }
  }
  return words
    .sort((a, b) => a.pos - b.pos)
    .map((entry) => entry.word)
    .join(' ')
    .slice(0, 500);
}

/**
 * Public scientific literature search adapter via OpenAlex HTTPS API (no API key required).
 */
export class OpenAlexSearchProvider implements OrionSearchProvider {
  readonly id = 'openalex-science';
  readonly label = 'OpenAlex Scientifique';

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
        `https://api.openalex.org/works?search=${encoded}&per-page=${safeLimit}&select=id,title,publication_year,doi,abstract_inverted_index`,
        {
          method: 'GET',
          headers: { Accept: 'application/json' },
          signal: controller.signal,
        }
      );
      if (!response.ok) return [];
      const payload = (await response.json()) as {
        results?: Array<{
          id?: string;
          title?: string;
          publication_year?: number;
          doi?: string | null;
          abstract_inverted_index?: Record<string, number[]> | null;
        }>;
      };
      const items = payload.results ?? [];
      const out: OrionKnowledgeItem[] = [];
      for (const work of items) {
        const title = stripHtmlTags((work.title ?? '').trim());
        if (!title) continue;
        const abstractText = stripHtmlTags(reconstructInvertedAbstract(work.abstract_inverted_index));
        const year = typeof work.publication_year === 'number' ? `(${work.publication_year})` : '';
        const source = normalizedWebSource(work.doi ?? work.id ?? null);
        if (!source) continue;
        const content = [year ? `Publication scientifique ${year}.` : 'Publication scientifique.', abstractText]
          .filter(Boolean)
          .join(' ')
          .trim();
        out.push({
          title,
          content,
          source,
          createdAtMillis: Date.now(),
        });
        if (out.length >= safeLimit) break;
      }
      return out;
    } catch {
      return [];
    } finally {
      globalThis.clearTimeout(timer);
      if (signal) signal.removeEventListener('abort', onCallerAbort);
    }
  }
}

const MAX_OPDS_BYTES = 262_144;

function extractXmlTag(xmlChunk: string, tag: string): string {
  const match = new RegExp(`<${tag}[^>]*>([\\s\\S]*?)<\\/${tag}>`, 'i').exec(xmlChunk);
  return match ? stripHtmlTags(match[1]) : '';
}

function extractAtomLinkHref(xmlChunk: string): string | null {
  const linkMatch = /<link\b[^>]*\bhref=["']([^"']+)["'][^>]*>/i.exec(xmlChunk);
  return linkMatch ? linkMatch[1] : null;
}

/**
 * SSRF-hardened OPDS Atom catalog search adapter (strictly public HTTPS URLs).
 */
export class OpdsCatalogProvider implements OrionSearchProvider {
  readonly id = 'opds-catalog';
  readonly label: string;
  private readonly catalogUrl: string;

  constructor(options: { catalogUrl: string; label?: string }) {
    this.catalogUrl = options.catalogUrl.trim();
    this.label = options.label?.trim() || 'Catalogue OPDS HTTPS';
  }

  async search(
    query: string,
    limit: number,
    signal?: AbortSignal
  ): Promise<OrionKnowledgeItem[]> {
    const cleanQuery = query.trim();
    if (!cleanQuery || limit <= 0 || signal?.aborted) return [];
    const baseUrl = isSafePublicHttpsUrl(this.catalogUrl);
    if (!baseUrl) return [];

    const requestUrl = new URL(baseUrl.toString());
    requestUrl.searchParams.set('q', cleanQuery.slice(0, 160));
    if (!isSafePublicHttpsUrl(requestUrl.toString())) return [];

    const controller = new AbortController();
    const onCallerAbort = () => controller.abort();
    if (signal) signal.addEventListener('abort', onCallerAbort, { once: true });
    const timer = globalThis.setTimeout(() => controller.abort(), 5000);

    try {
      const response = await fetch(requestUrl.toString(), {
        method: 'GET',
        headers: { Accept: 'application/atom+xml, application/xml, text/xml' },
        signal: controller.signal,
      });
      if (!response.ok) return [];
      const xml = (await response.text()).slice(0, MAX_OPDS_BYTES);
      const queryTerms = Array.from(tokenize(cleanQuery));
      const entries = xml.match(/<entry\b[\s\S]*?<\/entry>/gi) ?? [];
      const out: OrionKnowledgeItem[] = [];

      for (const entryXml of entries) {
        const title = extractXmlTag(entryXml, 'title');
        const summary = extractXmlTag(entryXml, 'summary') || extractXmlTag(entryXml, 'content');
        const rawHref = extractAtomLinkHref(entryXml);
        const resolvedHref = rawHref
          ? (() => {
              try {
                return new URL(rawHref, baseUrl).toString();
              } catch {
                return null;
              }
            })()
          : baseUrl.toString();
        const safeSource = isSafePublicHttpsUrl(resolvedHref)?.toString() ?? null;
        if (!title || !safeSource) continue;

        const haystack = `${title} ${summary}`.toLowerCase();
        const matches =
          queryTerms.length === 0 || queryTerms.some((term) => haystack.includes(term));
        if (!matches) continue;

        out.push({
          title,
          content: summary || `Entrée OPDS depuis ${baseUrl.hostname}`,
          source: safeSource,
          createdAtMillis: Date.now(),
        });
        if (out.length >= limit) break;
      }
      return out;
    } catch {
      return [];
    } finally {
      globalThis.clearTimeout(timer);
      if (signal) signal.removeEventListener('abort', onCallerAbort);
    }
  }
}

/**
 * Local Kiwix / ZIM catalog search adapter. Strictly offline (zero network I/O).
 */
export class KiwixCatalogSearchProvider implements OrionSearchProvider {
  readonly id = 'kiwix-catalog-local';
  readonly label = 'Catalogue Kiwix / ZIM local';
  private readonly getLibrary: () => OrionKiwixLibrary;

  constructor(libraryOrGetter: OrionKiwixLibrary | (() => OrionKiwixLibrary)) {
    this.getLibrary =
      typeof libraryOrGetter === 'function' ? libraryOrGetter : () => libraryOrGetter;
  }

  async search(query: string, limit: number, signal?: AbortSignal): Promise<OrionKnowledgeItem[]> {
    if (!query.trim() || limit <= 0 || signal?.aborted) return [];
    const library = this.getLibrary();
    const hits = library.searchCatalog(query).slice(0, Math.min(5, limit));
    const items: OrionKnowledgeItem[] = [];
    for (const entry of hits) {
      const source = normalizedWebSource(entry.sourceUrl);
      if (!source) continue;
      const statusLabel =
        entry.status === 'VERIFIE'
          ? 'Archive ZIM vérifiée hors ligne'
          : entry.installed
            ? 'Archive ZIM présente (SHA-256 non vérifié)'
            : 'Archive ZIM absente localement (catalogue Kiwix)';
      items.push({
        title: `${entry.title} (${entry.filename})`,
        content: `${statusLabel} · ${entry.sizeMb} Mo · ${entry.description}`,
        source: `${source}${encodeURIComponent(entry.filename)}`,
        createdAtMillis: Date.now(),
      });
    }
    return items;
  }
}

interface CacheEntry {
  storedAt: number;
  results: OrionKnowledgeItem[];
}

interface ProviderGuardState {
  timestamps: number[];
  consecutiveFailures: number;
  circuitOpenedAt: number | null;
}

export interface ProviderHealthSnapshot {
  providerId: string;
  label: string;
  circuitState: 'CLOSED' | 'OPEN';
  consecutiveFailures: number;
  recentRequestsLastMinute: number;
}

/**
 * Port of OrionUnifiedSearchEngine.kt with per-provider quota/rate limiting,
 * circuit-breaker error isolation, source URL validation, deduplication,
 * relevance ranking, and TTL cache.
 */
export class OrionUnifiedSearchEngine implements OrionSearchProvider {
  readonly id = 'unified-search';
  readonly label = 'Moteur de recherche unifié';
  private readonly providers: OrionSearchProvider[];
  private readonly maxResults: number;
  private readonly timeoutMillis: number;
  private readonly cacheTtlMillis: number;
  private readonly maxCacheEntries: number;
  private readonly maxRequestsPerMinute: number;
  private readonly failureThreshold: number;
  private readonly circuitCooldownMillis: number;
  private readonly cache: Map<string, CacheEntry> = new Map();
  private readonly providerGuards: Map<string, ProviderGuardState> = new Map();

  constructor(
    providers: OrionSearchProvider[],
    options?: {
      maxResults?: number;
      timeoutMillis?: number;
      cacheTtlMillis?: number;
      maxCacheEntries?: number;
      maxRequestsPerMinute?: number;
      failureThreshold?: number;
      circuitCooldownMillis?: number;
    }
  ) {
    this.providers = [...providers];
    this.maxResults = options?.maxResults ?? 5;
    this.timeoutMillis = options?.timeoutMillis ?? 4500;
    this.cacheTtlMillis = options?.cacheTtlMillis ?? 300_000;
    this.maxCacheEntries = options?.maxCacheEntries ?? 256;
    this.maxRequestsPerMinute = Math.max(1, options?.maxRequestsPerMinute ?? 20);
    this.failureThreshold = Math.max(1, options?.failureThreshold ?? 3);
    this.circuitCooldownMillis = Math.max(1000, options?.circuitCooldownMillis ?? 60_000);
  }

  private getGuard(providerId: string): ProviderGuardState {
    let state = this.providerGuards.get(providerId);
    if (!state) {
      state = { timestamps: [], consecutiveFailures: 0, circuitOpenedAt: null };
      this.providerGuards.set(providerId, state);
    }
    return state;
  }

  private canInvokeProvider(providerId: string, now: number): boolean {
    const guard = this.getGuard(providerId);
    if (guard.circuitOpenedAt !== null) {
      if (now - guard.circuitOpenedAt < this.circuitCooldownMillis) {
        return false;
      }
      // Half-open recovery attempt after cooldown
      guard.circuitOpenedAt = null;
      guard.consecutiveFailures = 0;
    }
    guard.timestamps = guard.timestamps.filter((ts) => now - ts < 60_000);
    if (guard.timestamps.length >= this.maxRequestsPerMinute) {
      return false;
    }
    guard.timestamps.push(now);
    return true;
  }

  private recordProviderSuccess(providerId: string): void {
    const guard = this.getGuard(providerId);
    guard.consecutiveFailures = 0;
    guard.circuitOpenedAt = null;
  }

  private recordProviderFailure(providerId: string, now: number): void {
    const guard = this.getGuard(providerId);
    guard.consecutiveFailures += 1;
    if (guard.consecutiveFailures >= this.failureThreshold) {
      guard.circuitOpenedAt = now;
    }
  }

  getProviderHealthSnapshot(now = Date.now()): ProviderHealthSnapshot[] {
    return this.providers.map((provider) => {
      const guard = this.getGuard(provider.id);
      const isOpen =
        guard.circuitOpenedAt !== null && now - guard.circuitOpenedAt < this.circuitCooldownMillis;
      const recent = guard.timestamps.filter((ts) => now - ts < 60_000).length;
      return {
        providerId: provider.id,
        label: provider.label,
        circuitState: isOpen ? 'OPEN' : 'CLOSED',
        consecutiveFailures: guard.consecutiveFailures,
        recentRequestsLastMinute: recent,
      };
    });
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

    const now = Date.now();
    const settled = await Promise.all(
      this.providers.map((provider) => {
        if (!this.canInvokeProvider(provider.id, now)) {
          return Promise.resolve([] as OrionKnowledgeItem[]);
        }

        let timer: ReturnType<typeof globalThis.setTimeout> | undefined;
        let settledFlag = false;
        const timeoutPromise = new Promise<OrionKnowledgeItem[]>((resolve) => {
          timer = globalThis.setTimeout(() => {
            if (!settledFlag) {
              settledFlag = true;
              this.recordProviderFailure(provider.id, Date.now());
            }
            resolve([]);
          }, this.timeoutMillis);
        });
        const providerPromise = provider
          .search(normalized, boundedLimit, signal)
          .then((items) => {
            if (!settledFlag) {
              settledFlag = true;
              this.recordProviderSuccess(provider.id);
            }
            return items;
          })
          .catch(() => {
            if (!settledFlag) {
              settledFlag = true;
              this.recordProviderFailure(provider.id, Date.now());
            }
            return [] as OrionKnowledgeItem[];
          })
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
