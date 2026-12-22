import type { OrionMainDomainCapabilityHandlers } from './OrionMainDomainExecutors';

export interface OrionVisualAnalysisResult {
  readonly summary: string;
  readonly extractedText?: string;
  readonly relevantElements?: readonly string[];
  readonly uncertainties?: readonly string[];
  readonly provenance: 'user-provided-image' | 'explicit-camera-capture';
}

export interface OrionVisualRuntimeAdapter {
  analyzeImage(input: { imageDataUrl: string; prompt?: string; signal?: AbortSignal }): Promise<OrionVisualAnalysisResult>;
  readDocument(input: { imageDataUrl: string; signal?: AbortSignal }): Promise<OrionVisualAnalysisResult>;
  detectRelevantElements(input: { imageDataUrl: string; criteria?: string; signal?: AbortSignal }): Promise<OrionVisualAnalysisResult>;
  captureFrame?(input: { signal?: AbortSignal }): Promise<string>;
  cameraAuthorized(): boolean;
  onCameraState(active: boolean): void;
}

const MAX_IMAGE_DATA_URL_LENGTH = 16 * 1024 * 1024;
const IMAGE_DATA_URL = /^data:image\/(png|jpeg|webp|gif);base64,[A-Za-z0-9+/]+={0,2}$/;

function validateImageDataUrl(value: unknown): string {
  if (typeof value !== 'string' || value.length > MAX_IMAGE_DATA_URL_LENGTH || !IMAGE_DATA_URL.test(value)) {
    throw new Error('VALID_IMAGE_DATA_URL_REQUIRED');
  }
  return value;
}

function validateResult(result: OrionVisualAnalysisResult): OrionVisualAnalysisResult {
  if (!result || typeof result.summary !== 'string' || !result.summary.trim()) {
    throw new Error('VISUAL_ADAPTER_RETURNED_INVALID_RESULT');
  }
  if (!['user-provided-image', 'explicit-camera-capture'].includes(result.provenance)) {
    throw new Error('VISUAL_PROVENANCE_MISSING');
  }
  return {
    summary: result.summary,
    ...(result.extractedText ? { extractedText: result.extractedText } : {}),
    ...(result.relevantElements ? { relevantElements: [...result.relevantElements] } : {}),
    ...(result.uncertainties ? { uncertainties: [...result.uncertainties] } : {}),
    provenance: result.provenance,
  };
}

export function createOrionMainDomain07Handlers(
  adapter?: OrionVisualRuntimeAdapter,
): OrionMainDomainCapabilityHandlers {
  const execute = async (
    capability: 'Analyse d’image' | 'Lecture visuelle de documents' | 'Détection d’éléments pertinents',
    input: Readonly<Record<string, unknown>>,
    context: { signal?: AbortSignal },
  ) => {
    if (!adapter) throw new Error('VISUAL_ADAPTER_UNAVAILABLE');
    if (context.signal?.aborted) throw new Error('ABORTED');

    let imageDataUrl: string;
    let provenance: OrionVisualAnalysisResult['provenance'];
    if (input.source === 'camera') {
      if (input.explicitUserConsent !== true || !adapter.cameraAuthorized() || !adapter.captureFrame) {
        throw new Error('CAMERA_CONSENT_OR_ADAPTER_REQUIRED');
      }
      adapter.onCameraState(true);
      try {
        imageDataUrl = validateImageDataUrl(await adapter.captureFrame({ signal: context.signal }));
      } finally {
        adapter.onCameraState(false);
      }
      provenance = 'explicit-camera-capture';
    } else {
      imageDataUrl = validateImageDataUrl(input.imageDataUrl);
      provenance = 'user-provided-image';
    }

    const common = { imageDataUrl, signal: context.signal };
    let result: OrionVisualAnalysisResult;
    if (capability === 'Analyse d’image') {
      result = await adapter.analyzeImage({
        ...common,
        ...(typeof input.prompt === 'string' ? { prompt: input.prompt.slice(0, 1_000) } : {}),
      });
    } else if (capability === 'Lecture visuelle de documents') {
      result = await adapter.readDocument(common);
    } else {
      result = await adapter.detectRelevantElements({
        ...common,
        ...(typeof input.criteria === 'string' ? { criteria: input.criteria.slice(0, 1_000) } : {}),
      });
    }
    if (context.signal?.aborted) throw new Error('ABORTED');
    const checked = validateResult(result);
    if (checked.provenance !== provenance) throw new Error('VISUAL_PROVENANCE_MISMATCH');
    return {
      ...checked,
      capability,
      persistence: 'NONE',
      externalAction: 'NONE',
      requiresCoreValidation: true,
    };
  };

  return {
    'main-domain-07:Analyse d’image': (input, context) => execute('Analyse d’image', input, context),
    'main-domain-07:Lecture visuelle de documents': (input, context) => execute('Lecture visuelle de documents', input, context),
    'main-domain-07:Détection d’éléments pertinents': (input, context) => execute('Détection d’éléments pertinents', input, context),
  };
}
