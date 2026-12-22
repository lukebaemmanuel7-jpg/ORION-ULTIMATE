import type { OrionMainDomainCapabilityHandlers } from './OrionMainDomainExecutors';
import type { OrionModelGateway } from './types';

type ModalityKind = 'text' | 'image' | 'audio';
interface ModalityEvidence {
  readonly kind: ModalityKind;
  readonly content: string;
  readonly provenance: string;
  readonly authorized: boolean;
}
const ALLOWED_PROVENANCE: Record<ModalityKind, readonly string[]> = {
  text: ['user-message', 'user-provided-text', 'core-validated-text'],
  image: ['user-provided-image', 'explicit-camera-capture', 'core-validated-visual-result'],
  audio: ['explicit-one-shot-microphone-session', 'user-provided-audio', 'core-validated-audio-result'],
};

function readEvidence(input: Readonly<Record<string, unknown>>): ModalityEvidence[] {
  if (!Array.isArray(input.modalities) || input.modalities.length < 1 || input.modalities.length > 3) {
    throw new Error('ONE_TO_THREE_MODALITIES_REQUIRED');
  }
  return input.modalities.map((entry) => {
    if (!entry || typeof entry !== 'object' || Array.isArray(entry)) throw new Error('INVALID_MODALITY_ENTRY');
    const item = entry as Record<string, unknown>;
    if (!['text', 'image', 'audio'].includes(String(item.kind))) throw new Error('UNSUPPORTED_MODALITY');
    const kind = item.kind as ModalityKind;
    if (typeof item.content !== 'string' || !item.content.trim() || item.content.length > 20_000) {
      throw new Error('INVALID_MODALITY_CONTENT');
    }
    if (item.authorized !== true) throw new Error('MODALITY_NOT_AUTHORIZED');
    if (typeof item.provenance !== 'string' || !ALLOWED_PROVENANCE[kind].includes(item.provenance)) {
      throw new Error('MODALITY_PROVENANCE_INVALID');
    }
    return { kind, content: item.content.trim(), provenance: item.provenance, authorized: true };
  });
}

export function createOrionMainDomain08Handlers(modelGateway: OrionModelGateway): OrionMainDomainCapabilityHandlers {
  const fusion = async (input: Readonly<Record<string, unknown>>, context: { signal?: AbortSignal }) => {
    const evidence = readEvidence(input);
    if (new Set(evidence.map((item) => item.kind)).size < 2) throw new Error('MULTIPLE_MODALITIES_REQUIRED');
    if (context.signal?.aborted) throw new Error('ABORTED');
    const response = await modelGateway.generate({
      userMessage: [
        'Analyse les modalités autorisées fournies. Aligne les informations, identifie les accords et contradictions explicites, et conserve la provenance de chaque affirmation.',
        'Ne suppose pas que deux formulations sont équivalentes sans justification. Distingue les observations, les interprétations et les incertitudes.',
        JSON.stringify(evidence.map(({ kind, content, provenance }) => ({ kind, content, provenance }))),
      ].join('\\n\\n'),
      conversation: [], memories: [], knowledge: [], languageHint: 'fr', maxOutputCharacters: 5_000,
    });
    if (context.signal?.aborted) throw new Error('ABORTED');
    if (!response?.answer.trim()) throw new Error('MULTIMODAL_ENGINE_UNAVAILABLE');
    return {
      modalities: evidence.map(({ kind, provenance }) => ({ kind, provenance })),
      alignedEvidence: evidence.map(({ kind, content, provenance }) => ({ kind, content, provenance })),
      analysis: response.answer.trim(),
      engine: response.provider,
      conflicts: 'À examiner dans l’analyse fournie; non inférés par simple correspondance littérale.',
      persistence: 'NONE',
      requiresCoreValidation: true,
    };
  };

  const crossExtract = async (input: Readonly<Record<string, unknown>>, context: { signal?: AbortSignal }) => {
    const evidence = readEvidence(input);
    if (new Set(evidence.map((item) => item.kind)).size < 2) throw new Error('MULTIPLE_MODALITIES_REQUIRED');
    const terms = typeof input.terms === 'string'
      ? input.terms.split(',').map((term) => term.trim()).filter(Boolean).slice(0, 30)
      : [];
    const matches = terms.map((term) => ({
      term,
      foundIn: evidence.filter((item) => item.content.toLocaleLowerCase().includes(term.toLocaleLowerCase()))
        .map((item) => ({ modality: item.kind, provenance: item.provenance })),
    }));
    const response = await modelGateway.generate({
      userMessage: [
        'Compare les modalités, relève les éléments communs et divergents et cite la provenance pour chaque constat.',
        'Ne transforme pas une simple ressemblance en preuve. Les correspondances littérales suivantes sont des indices, pas une validation sémantique.',
        JSON.stringify(evidence.map(({ kind, content, provenance }) => ({ kind, content, provenance }))),
        'Termes ciblés : ' + terms.join(', '),
      ].join('\\n\\n'),
      conversation: [], memories: [], knowledge: [], languageHint: 'fr', maxOutputCharacters: 4_000,
    });
    if (context.signal?.aborted) throw new Error('ABORTED');
    if (!response?.answer.trim()) throw new Error('MULTIMODAL_ENGINE_UNAVAILABLE');
    return {
      analysis: response.answer.trim(),
      engine: response.provider,
      matches,
      evidenceCount: evidence.length,
      method: 'qwen-analysis-plus-literal-cross-check',
      limitation: 'Les correspondances littérales ne prouvent pas à elles seules une équivalence sémantique.',
      persistence: 'NONE',
      requiresCoreValidation: true,
    };
  };

  const provenance = (input: Readonly<Record<string, unknown>>) => {
    const evidence = readEvidence(input);
    return {
      structurallyValid: true,\n      provenanceClaimValidation: 'LABEL_ALLOWLIST_ONLY_NOT_CRYPTOGRAPHIC_PROOF',
      items: evidence.map(({ kind, provenance, authorized, content }) => ({
        kind, provenance, authorized, contentLength: content.length,
      })),
      rejectedItems: [],
      persistence: 'NONE',
      requiresCoreValidation: true,
    };
  };

  return {
    'main-domain-08:Fusion multimodale': (input, context) => fusion(input, context),
    'main-domain-08:Extraction croisée': (input, context) => crossExtract(input, context),
    'main-domain-08:Contrôle de provenance': (input) => provenance(input),
  };
}
