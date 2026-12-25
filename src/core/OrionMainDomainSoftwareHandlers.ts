import type { OrionMainDomainCapabilityHandlers } from './OrionMainDomainExecutors';
import type { OrionModelGateway } from './types';

const GUIDANCE: Record<string, string> = {
  'Architecture logicielle': 'Analyse les composants, contrats, dépendances, flux, invariants, risques de régression et étapes de migration. Préserve les interfaces existantes.',
  'Programmation': 'Propose une solution de code cohérente avec le contexte et les conventions fournies. Signale les hypothèses, cas limites et fichiers qui devraient être modifiés. Ne prétends pas avoir écrit ou exécuté le code.',
  'Revue de code': 'Recherche défauts, erreurs de typage, failles de sécurité, problèmes de concurrence, régressions et tests manquants. Classe les constats par gravité et cite les extraits fournis.',
  'Documentation': 'Rédige une documentation technique fidèle au code et aux contrats fournis. Signale les éléments non confirmés et n’invente pas de comportement.',
};

export function createOrionMainDomain17Handlers(modelGateway: OrionModelGateway): OrionMainDomainCapabilityHandlers {
  const create = (capability: string) => async (input: Readonly<Record<string, unknown>>, context: { signal?: AbortSignal }) => {
    const source = typeof input.source === 'string' ? input.source : typeof input.request === 'string' ? input.request : '';
    if (!source.trim()) throw new Error('SOFTWARE_CONTEXT_REQUIRED');
    if (source.length > 20_000) throw new Error('SOFTWARE_CONTEXT_TOO_LONG');
    if (context.signal?.aborted) throw new Error('ABORTED');
    const response = await modelGateway.generate({
      userMessage: [
        'Tu es le moteur d’ingénierie logicielle du domaine 17 d’ORION. CORE garde l’autorité sur les changements.',
        'Capacité : ' + capability,
        GUIDANCE[capability],
        'Respecte les interfaces et la compatibilité. N’affirme pas qu’un changement est appliqué, testé, compilé ou validé.',
        'N’effectue aucune opération Git, écriture de fichier, fusion, publication ou exécution de commande.',
        'Contexte technique fourni :',
        source,
      ].join('\n\n'),
      conversation: [], memories: [], knowledge: [],
      languageHint: 'fr', maxOutputCharacters: 7_000,
    });
    if (context.signal?.aborted) throw new Error('ABORTED');
    if (!response || typeof response.answer !== 'string' || !response.answer.trim()) {
      throw new Error('SOFTWARE_ENGINE_UNAVAILABLE');
    }
    return {
      capability,
      proposal: response.answer.trim(),
      engine: response.provider,
      model: response.model ?? null,
      repositoryMutation: 'NONE',
      commandExecution: 'NONE',
      requiresCoreValidation: true,
    };
  };
  return {
    'main-domain-17:Architecture logicielle': create('Architecture logicielle'),
    'main-domain-17:Programmation': create('Programmation'),
    'main-domain-17:Revue de code': create('Revue de code'),
    'main-domain-17:Documentation': create('Documentation'),
  };
}
