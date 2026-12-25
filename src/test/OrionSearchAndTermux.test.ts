import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  OrionUnifiedSearchEngine,
  WikipediaSearchProvider,
} from '../core/OrionUnifiedSearchEngine';
import { TermuxQwenModelGateway, inspectLocalRuntime } from '../core/OrionStorage';
import { OrionTurnRole } from '../core/types';

describe('OrionUnifiedSearchEngine', () => {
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
        { title: 'Fast hit', content: 'test ok', source: 'https://example.com/fast' },
      ],
    };

    const engine = new OrionUnifiedSearchEngine([failing, slow, fast], { timeoutMillis: 80 });
    const results = await engine.search('test', 5);
    expect(results.map((r) => r.title)).toEqual(['Fast hit']);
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
});
