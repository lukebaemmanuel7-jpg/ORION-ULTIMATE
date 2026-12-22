import type { OrionMainDomainCapabilityHandlers } from './OrionMainDomainExecutors';
import type { OrionModelGateway } from './types';

const GUIDANCE: Record<string, string> = {
  'Assistance contextuelle': 'Clarifie la demande pratique, son contexte, les contraintes et les prochaines étapes utiles. Ne suppose pas que l’utilisateur a déjà effectué une démarche.',
  'Préparation de démarches': 'Prépare une liste ordonnée des étapes, documents et informations nécessaires. Distingue les exigences confirmées des points à vérifier auprès de l’organisme concerné.',
  'Suivi de demandes': 'Analyse le statut et les éléments de suivi fournis. Signale les échéances, pièces manquantes et prochaines actions possibles sans contacter de tiers.',
};

export function createOrionMainDomain12Handlers(modelGateway: OrionModelGateway): OrionMainDomainCapabilityHandlers {
  const create = (capability: string) => async (
    input: Readonly<Record<string, unknown>>,
    context: { signal?: AbortSignal },
  ) => {
    const request = typeof input.request === 'string' ? input.request : typeof input.message === 'string' ? input.message : '';
    if (!request.trim()) throw new Error('ASSISTANCE_REQUEST_REQUIRED');
    if (request.length > 12_000) throw new Error('ASSISTANCE_REQUEST_TOO_LONG');
    if (context.signal?.aborted) throw new Error('ABORTED');
    const response = await modelGateway.generate({
      userMessage: [
        'Tu es le moteur d’assistance personnelle du domaine 12 d’ORION. CORE garde l’autorité et toute action externe exige une confirmation distincte.',
        'Capacité : ' + capability,
        GUIDANCE[capability],
        'Réponds en français, de façon claire et structurée. Ne prétends pas avoir contacté un organisme ou effectué une démarche.',
        'Distingue les faits fournis, les informations à vérifier et les recommandations. N’invente pas de coordonnées, de règles ou de délais.',
        'Demande :',
        request,
      ].join('\n\n'),
      conversation: [],
      memories: [],
      knowledge: [],
      languageHint: 'fr',
      maxOutputCharacters: 5_000,
    });
    if (context.signal?.aborted) throw new Error('ABORTED');
    if (!response?.answer.trim()) throw new Error('ASSISTANCE_ENGINE_UNAVAILABLE');
    return {
      capability,
      guidance: response.answer.trim(),
      engine: response.provider,
      model: response.model ?? null,
      externalActions: 'NONE',
      persistence: 'NONE',
      requiresCoreValidation: true,
    };
  };
  return {
    'main-domain-12:Assistance contextuelle': create('Assistance contextuelle'),
    'main-domain-12:Préparation de démarches': create('Préparation de démarches'),
    'main-domain-12:Suivi de demandes': create('Suivi de demandes'),
  };
}
