import { describe, expect, it, vi } from 'vitest';
import { createOrionMainDomain07Handlers, type OrionVisualRuntimeAdapter } from '../core/OrionMainDomainVisualHandlers';
import { ORION_MAIN_DOMAIN_DEFINITIONS } from '../core/OrionMainDomainCatalog';

const image = 'data:image/png;base64,aGVsbG8=';
const result = {
  summary: 'Une page contenant du texte.',
  extractedText: 'Exemple',
  relevantElements: ['titre'],
  uncertainties: [],
  provenance: 'user-provided-image' as const,
};

function makeAdapter(): OrionVisualRuntimeAdapter {
  return {
    analyzeImage: vi.fn(async () => result),
    readDocument: vi.fn(async () => result),
    detectRelevantElements: vi.fn(async () => result),
    captureFrame: vi.fn(async () => image),
    cameraAuthorized: vi.fn(() => true),
    onCameraState: vi.fn(),
  };
}

describe('main domain 07 — visual perception', () => {
  const domain = ORION_MAIN_DOMAIN_DEFINITIONS[6];
  const context = { taskId: 'visual-test', requestedBy: 'core' as const };

  it('registers all declared visual capabilities', () => {
    const handlers = createOrionMainDomain07Handlers(makeAdapter());
    expect(Object.keys(handlers)).toHaveLength(domain.capabilities.length);
    for (const capability of domain.capabilities) {
      expect(handlers['main-domain-07:' + capability]).toBeTypeOf('function');
    }
  });

  it('routes image analysis through the supplied adapter and preserves provenance', async () => {
    const adapter = makeAdapter();
    const handlers = createOrionMainDomain07Handlers(adapter);
    const output = await handlers['main-domain-07:Analyse d’image'](
      { imageDataUrl: image, prompt: 'Décris la scène.' }, context, domain,
    ) as Record<string, unknown>;
    expect(adapter.analyzeImage).toHaveBeenCalledOnce();
    expect(output).toMatchObject({
      summary: result.summary,
      provenance: 'user-provided-image',
      persistence: 'NONE',
      requiresCoreValidation: true,
    });
  });

  it('routes document reading and relevant-element detection independently', async () => {
    const adapter = makeAdapter();
    const handlers = createOrionMainDomain07Handlers(adapter);
    await handlers['main-domain-07:Lecture visuelle de documents'](
      { imageDataUrl: image }, context, domain,
    );
    await handlers['main-domain-07:Détection d’éléments pertinents'](
      { imageDataUrl: image, criteria: 'titres' }, context, domain,
    );
    expect(adapter.readDocument).toHaveBeenCalledOnce();
    expect(adapter.detectRelevantElements).toHaveBeenCalledOnce();
  });

  it('requires explicit consent and CORE camera authorization for camera capture', async () => {
    const adapter = makeAdapter();
    const handlers = createOrionMainDomain07Handlers(adapter);
    await expect(
      handlers['main-domain-07:Analyse d’image'](
        { source: 'camera', explicitUserConsent: false }, context, domain,
      ),
    ).rejects.toThrow('CAMERA_CONSENT_OR_ADAPTER_REQUIRED');
    expect(adapter.captureFrame).not.toHaveBeenCalled();
  });

  it('shows camera activity only around an explicitly authorized capture', async () => {
    const adapter = makeAdapter();
    adapter.analyzeImage = vi.fn(async () => ({ ...result, provenance: 'explicit-camera-capture' as const }));
    const handlers = createOrionMainDomain07Handlers(adapter);
    await handlers['main-domain-07:Analyse d’image'](
      { source: 'camera', explicitUserConsent: true }, context, domain,
    );
    expect(adapter.onCameraState).toHaveBeenNthCalledWith(1, true);
    expect(adapter.onCameraState).toHaveBeenNthCalledWith(2, false);
  });

  it('fails closed when no real visual adapter is connected', async () => {
    const handlers = createOrionMainDomain07Handlers();
    await expect(
      handlers['main-domain-07:Analyse d’image'](
        { imageDataUrl: image }, context, domain,
      ),
    ).rejects.toThrow('VISUAL_ADAPTER_UNAVAILABLE');
  });

  it('rejects malformed image payloads and provenance mismatches', async () => {
    const adapter = makeAdapter();
    const handlers = createOrionMainDomain07Handlers(adapter);
    await expect(
      handlers['main-domain-07:Analyse d’image'](
        { imageDataUrl: 'javascript:alert(1)' }, context, domain,
      ),
    ).rejects.toThrow('VALID_IMAGE_DATA_URL_REQUIRED');
    adapter.analyzeImage = vi.fn(async () => ({ ...result, provenance: 'explicit-camera-capture' as const }));
    await expect(
      handlers['main-domain-07:Analyse d’image'](
        { imageDataUrl: image }, context, domain,
      ),
    ).rejects.toThrow('VISUAL_PROVENANCE_MISMATCH');
  });
});
