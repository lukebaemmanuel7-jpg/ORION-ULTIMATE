import { afterEach, describe, expect, it, vi } from 'vitest';
import { OrionApiAdapter } from '../core/OrionApiAdapter';

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('OrionApiAdapter redirect protection', () => {
  it('rejects automatic redirects for authenticated bridge requests', async () => {
    const fetchMock = vi.fn(async () => ({
      ok: true,
      status: 200,
      json: async () => ({ status: 'ok', modelReady: false, runtimeId: 'test' }),
    }));
    vi.stubGlobal('fetch', fetchMock);

    const adapter = new OrionApiAdapter({
      baseUrl: 'http://127.0.0.1:8080',
      tokenProvider: () => 'test-pairing-token',
    });

    const result = await adapter.checkHealth();

    expect(result.ok).toBe(true);
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(fetchMock.mock.calls[0][1]).toEqual(
      expect.objectContaining({
        redirect: 'error',
        headers: expect.objectContaining({
          Authorization: 'Bearer test-pairing-token',
        }),
      })
    );
  });
});
