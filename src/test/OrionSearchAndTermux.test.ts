import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  KiwixCatalogSearchProvider,
  OpenAlexSearchProvider,
  OpdsCatalogProvider,
  OrionUnifiedSearchEngine,
  WikipediaSearchProvider,
  isSafePublicHttpsUrl,
} from '../core/OrionUnifiedSearchEngine';
import { OrionKiwixLibrary } from '../core/OrionKiwixLibrary';
import { OrionApiAdapter, isAllowedSecureEndpoint } from '../core/OrionApiAdapter';
import { TermuxQwenModelGateway, inspectLocalRuntime, inspectOsceDiagnostics } from '../core/OrionStorage';
import { OrionTurnRole } from '../core/types';

describe('OrionUnifiedSearchEngine', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('ranks title matches higher, drops invalid URLs, deduplicates, and caches hits', async () => {
    const providerA = {
      id: 'a',
      label: 'A',
      search: vi.fn(async () => [
        { title: 'Invalid', content: 'no url', source: 'javascript:alert(1)' },
        { title: 'Divers', content: 'mention orion', source: 'https://example.com/divers' },
        { title: 'Orion Constellation', content: 'étoile', source: 'https://example.com/orion#top' },
      ]),
    };
    const providerB = {
      id: 'b',
      label: 'B',
      search: vi.fn(async () => [
        { title: 'Orion Duplicate', content: 'dup', source: 'https://EXAMPLE.COM:443/orion' },
      ]),
    };

    const engine = new OrionUnifiedSearchEngine([providerA, providerB]);
    const first = await engine.search('orion', 5);
    expect(first.length).toBe(2);
    expect(first[0].title).toBe('Orion Constellation');

    const second = await engine.search('ORION', 5);
    expect(second.length).toBe(2);
    expect(providerA.search).toHaveBeenCalledTimes(1);
    expect(providerB.search).toHaveBeenCalledTimes(1);
  });

  it('tolerates partial provider failures and timeouts', async () => {
    const failing = {
      id: 'fail',
      label: 'Fail',
      search: async () => {
        throw new Error('network down');
      },
    };
    const slow = {
      id: 'slow',
      label: 'Slow',
      search: () =>
        new Promise<Array<{ title: string; content: string; source: string }>>((resolve) =>
          setTimeout(
            () => resolve([{ title: 'Late', content: 'slow', source: 'https://example.com/late' }]),
            400
          )
        ),
    };
    const fast = {
      id: 'fast',
      label: 'Fast',
      search: async () => [
        { title: 'Fast hit', content: 'ok', source: 'https://example.com/fast' },
      ],
    };

    const engine = new OrionUnifiedSearchEngine([failing, slow, fast], { timeoutMillis: 80 });
    const results = await engine.search('test', 5);
    expect(results.map((r) => r.title)).toEqual(['Fast hit']);
  });

  it('enforces per-provider rate limit and circuit breaker error isolation', async () => {
    const flaky = {
      id: 'flaky',
      label: 'Flaky',
      search: vi.fn(async () => {
        throw new Error('upstream 502');
      }),
    };
    const healthy = {
      id: 'healthy',
      label: 'Healthy',
      search: vi.fn(async (q: string) => [
        { title: `Result ${q}`, content: 'données valides', source: `https://example.com/${encodeURIComponent(q)}` },
      ]),
    };

    const engine = new OrionUnifiedSearchEngine([flaky, healthy], {
      failureThreshold: 2,
      circuitCooldownMillis: 60_000,
      maxRequestsPerMinute: 3,
    });

    await engine.search('q1', 5);
    await engine.search('q2', 5);
    // After 2 consecutive failures, flaky circuit must open and not be called on q3
    const third = await engine.search('q3', 5);
    expect(third.length).toBe(1);
    expect(flaky.search).toHaveBeenCalledTimes(2);
    expect(healthy.search).toHaveBeenCalledTimes(3);

    const health = engine.getProviderHealthSnapshot();
    expect(health.find((h) => h.providerId === 'flaky')?.circuitState).toBe('OPEN');
    expect(health.find((h) => h.providerId === 'healthy')?.circuitState).toBe('CLOSED');

    // 4th unique query exceeds maxRequestsPerMinute=3 on healthy provider cleanly
    const fourth = await engine.search('q4', 5);
    expect(fourth).toEqual([]);
    expect(healthy.search).toHaveBeenCalledTimes(3);
  });

  it('supports OpenAlex academic search, SSRF-hardened OPDS feeds, and local Kiwix catalog search', async () => {
    // SSRF guard must block HTTP, localhost, loopback, private IPv4/IPv6, link-local, and embedded creds
    expect(isSafePublicHttpsUrl('http://library.kiwix.org/catalog.xml')).toBeNull();
    expect(isSafePublicHttpsUrl('https://127.0.0.1/opds')).toBeNull();
    expect(isSafePublicHttpsUrl('https://192.168.1.5/opds')).toBeNull();
    expect(isSafePublicHttpsUrl('https://169.254.169.254/latest/meta-data')).toBeNull();
    expect(isSafePublicHttpsUrl('https://[::1]/opds')).toBeNull();
    expect(isSafePublicHttpsUrl('https://user:pass@opds.example.org/feed.xml')).toBeNull();
    expect(isSafePublicHttpsUrl('https://library.kiwix.org/catalog/search')).not.toBeNull();

    const fetchMock = vi.fn();
    vi.stubGlobal('fetch', fetchMock);

    // Blocked SSRF OPDS provider never triggers fetch
    const unsafeOpds = new OpdsCatalogProvider({ catalogUrl: 'https://10.0.0.5/feed.xml' });
    expect(await unsafeOpds.search('physique', 5)).toEqual([]);
    expect(fetchMock).not.toHaveBeenCalled();

    // Safe OPDS feed
    fetchMock.mockResolvedValueOnce({
      ok: true,
      text: async () => `
        <feed>
          <entry>
            <title>Mécanique quantique appliquée</title>
            <summary>Introduction rigoureuse aux opérateurs et spectres.</summary>
            <link href="/zim/physics_fr.zim" />
          </entry>
        </feed>
      `,
    });
    const safeOpds = new OpdsCatalogProvider({ catalogUrl: 'https://library.kiwix.org/catalog/v2/entries' });
    const opdsHits = await safeOpds.search('quantique', 3);
    expect(opdsHits.length).toBe(1);
    expect(opdsHits[0].source).toBe('https://library.kiwix.org/zim/physics_fr.zim');

    // OpenAlex scientific search
    fetchMock.mockResolvedValueOnce({
      ok: true,
      json: async () => ({
        results: [
          {
            id: 'https://openalex.org/W123456',
            title: 'Shannon Capacity over <b>Fading</b> Channels',
            publication_year: 2024,
            doi: 'https://doi.org/10.1000/shannon-test',
            abstract_inverted_index: { Bandwidth: [0], efficiency: [1], analysis: [2] },
          },
        ],
      }),
    });
    const openAlex = new OpenAlexSearchProvider();
    const scienceHits = await openAlex.search('Shannon', 3);
    expect(scienceHits.length).toBe(1);
    expect(scienceHits[0].title).toBe('Shannon Capacity over Fading Channels');
    expect(scienceHits[0].content).toContain('Bandwidth efficiency analysis');
    expect(scienceHits[0].source).toBe('https://doi.org/10.1000/shannon-test');

    // Local Kiwix catalog provider (zero network)
    const fetchCallsBeforeKiwix = fetchMock.mock.calls.length;
    const kiwix = new KiwixCatalogSearchProvider(new OrionKiwixLibrary());
    const kiwixHits = await kiwix.search('médicale', 3);
    expect(kiwixHits.length).toBeGreaterThanOrEqual(1);
    expect(kiwixHits[0].source).toContain('https://download.kiwix.org/');
    expect(fetchMock).toHaveBeenCalledTimes(fetchCallsBeforeKiwix);
  });
});

describe('WikipediaSearchProvider & React ↔ Termux contracts', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('parses French Wikipedia REST responses and strips HTML tags safely', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async () => ({
        ok: true,
        json: async () => ({
          pages: [
            {
              key: 'Orion (constellation)',
              title: 'Orion (constellation)',
              description: 'Constellation équatoriale',
              excerpt: 'La <span class="searchmatch">constellation</span> d’Orion &amp; ses étoiles',
            },
          ],
        }),
      }))
    );

    const provider = new WikipediaSearchProvider();
    const hits = await provider.search('orion', 3);
    expect(hits.length).toBe(1);
    expect(hits[0].content).toBe('Constellation équatoriale La constellation d’Orion & ses étoiles');
    expect(hits[0].source).toBe('https://fr.wikipedia.org/wiki/Orion_(constellation)');
  });

  it('verifies Termux runtime health probe contract across reachable, degraded, and offline states', async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal('fetch', fetchMock);

    // 1. Reachable and ready with Bearer token
    fetchMock.mockResolvedValueOnce({ ok: true });
    const ready = await inspectLocalRuntime('token-123');
    expect(ready.bridgeReachable).toBe(true);
    expect(ready.modelReachable).toBe(true);
    expect(ready.ready).toBe(true);
    expect(fetchMock).toHaveBeenCalledWith(
      'http://localhost:8080/health',
      expect.objectContaining({
        method: 'GET',
        headers: { Authorization: 'Bearer token-123' },
      })
    );

    // 2. Reachable but non-2xx (model not ready)
    fetchMock.mockResolvedValueOnce({ ok: false, status: 503 });
    const degraded = await inspectLocalRuntime('');
    expect(degraded.bridgeReachable).toBe(true);
    expect(degraded.modelReachable).toBe(false);
    expect(degraded.ready).toBe(false);

    // 3. Unreachable / network interruption
    fetchMock.mockRejectedValueOnce(new TypeError('Failed to fetch'));
    const offline = await inspectLocalRuntime('');
    expect(offline.bridgeReachable).toBe(false);
    expect(offline.ready).toBe(false);
  });

  it('verifies TermuxQwenModelGateway OpenAI-compatible contract and error handling', async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal('fetch', fetchMock);
    const gateway = new TermuxQwenModelGateway(() => 'paired-secret-token');

    const req = {
      userMessage: 'Quel est le rôle du CORE ?',
      conversation: [{ role: OrionTurnRole.USER, content: 'Bonjour' }],
      memories: [],
      knowledge: [],
    };

    // Valid response
    fetchMock.mockResolvedValueOnce({
      ok: true,
      json: async () => ({
        model: 'qwen2.5-1.5b-instruct',
        choices: [{ message: { content: 'Le CORE orchestre le contexte et les modèles.' } }],
      }),
    });
    const okRes = await gateway.generate(req);
    expect(okRes).toEqual({
      answer: 'Le CORE orchestre le contexte et les modèles.',
      provider: 'termux-qwen-local',
      model: 'qwen2.5-1.5b-instruct',
    });
    expect(fetchMock).toHaveBeenCalledWith(
      'http://localhost:8080/v1/chat/completions',
      expect.objectContaining({
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Authorization: 'Bearer paired-secret-token',
        },
      })
    );

    // HTTP 500 error -> null (triggers failover)
    fetchMock.mockResolvedValueOnce({ ok: false, status: 500 });
    expect(await gateway.generate(req)).toBeNull();

    // Malformed JSON -> null
    fetchMock.mockResolvedValueOnce({
      ok: true,
      json: async () => {
        throw new SyntaxError('Unexpected token');
      },
    });
    expect(await gateway.generate(req)).toBeNull();

    // Blank completion -> null
    fetchMock.mockResolvedValueOnce({
      ok: true,
      json: async () => ({ choices: [{ message: { content: '   ' } }] }),
    });
    expect(await gateway.generate(req)).toBeNull();

    // Abort / timeout interruption -> null
    fetchMock.mockRejectedValueOnce(Object.assign(new Error('aborted'), { name: 'AbortError' }));
    expect(await gateway.generate(req)).toBeNull();
  });

  it('verifies OrionApiAdapter.diagnoseOsce() and endpoint security constraints', async () => {
    expect(isAllowedSecureEndpoint('http://127.0.0.1:8080')).toBe(true);
    expect(isAllowedSecureEndpoint('http://192.168.1.10:8080')).toBe(false);

    const fetchMock = vi.fn().mockResolvedValueOnce({
      ok: true,
      status: 200,
      json: async () => ({
        schema: 'orion.osce.diagnose.v3.6.1-r2',
        generatedAt: '2026-12-23T00:00:00Z',
        globalStatus: 'FALLBACK_ONLY_READY',
        coreAuthority: 'ORION-CORE',
        system: {
          os: 'Linux',
          arch: 'aarch64',
          pythonVersion: '3.12.0',
          isTermuxEnvironment: true,
          readOnlyMode: true,
        },
        summary: {
          totalEngines: 10,
          nativeAvailableCount: 2,
          fallbackOnlyCount: 8,
          unavailableCount: 0,
        },
        engines: [
          {
            id: 'numpy',
            name: 'NumPy',
            taskType: 'matrix_operation',
            nativeAvailable: true,
            nativeVersion: '2.1.0',
            importLatencyMs: 12.3,
            fallbackAvailable: true,
            status: 'NATIVE_AVAILABLE',
          },
        ],
        bridgeProbe: {
          bridgeFound: true,
          ok: true,
          executionMode: 'PYTHON_NATIVE',
          engineUsed: 'numpy',
          coreValidated: false,
        },
      }),
    });
    vi.stubGlobal('fetch', fetchMock);

    const diag = await inspectOsceDiagnostics('paired-token-xyz');
    expect(diag).not.toBeNull();
    expect(diag!.summary.totalEngines).toBe(10);
    expect(diag!.engines[0].nativeVersion).toBe('2.1.0');
    expect(diag!.bridgeProbe?.coreValidated).toBe(false);

    const badAdapter = new OrionApiAdapter({ baseUrl: 'http://evil.example:8080', tokenProvider: () => 'secret' });
    const rejected = await badAdapter.diagnoseOsce();
    expect(rejected.ok).toBe(false);
    if (!rejected.ok) {
      expect(rejected.errorCode).toBe('INVALID_BASE_URL');
    }
  });
});
