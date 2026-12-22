import type { OrionMainDomainCapabilityHandlers } from './OrionMainDomainExecutors';
import type { OrionModelGateway } from './types';

const INSTRUCTIONS: Record<string, string> = {
  'Découpage en lots': 'Décompose le projet fourni en lots de travail cohérents, avec objectifs, livrables, critères d’acceptation, dépendances et risques. Ne crée pas de tâches externes et ne suppose pas de ressources non fournies.',
  'Suivi de livrables': 'Compare les livrables attendus et leur état fourni. Identifie les éléments terminés, en cours, bloqués ou manquants. Ne déclare jamais terminé un livrable sans preuve explicite.',
  'Gestion des dépendances': 'Analyse le graphe de dépendances fourni. Détecte les références absentes, cycles, dépendances bloquantes et séquences possibles. Distingue les faits des recommandations.',
};

export function createOrionMainDomain11Handlers(modelGateway: OrionModelGateway): OrionMainDomainCapabilityHandlers {
  const create = (capability: string) => async (
    input: Readonly<Record<string, unknown>>,
    context: { signal?: AbortSignal },
  ) => {
    const source = typeof input.project === 'string' ? input.project : typeof input.message === 'string' ? input.message : '';
    if (!source.trim()) throw new Error('PROJECT_CONTEXT_REQUIRED');
    if (source.length > 16_000) throw new Error('PROJECT_CONTEXT_TOO_LONG');
    if (context.signal?.aborted) throw new Error('ABORTED');
    const response = await modelGateway.generate({
      userMessage: [
        'Tu es le moteur d’analyse de projets du domaine 11 d’ORION. CORE garde l’autorité, les décisions et la validation finale.',
        'Capacité : ' + capability,
        INSTRUCTIONS[capability],
        'Travaille uniquement à partir des informations fournies. Sépare faits, hypothèses, risques et recommandations.',
        'N’invente aucun état, propriétaire, délai ou livrable. Ne déclenche aucune action externe et ne mémorise rien.',
        'Contexte du projet :',
        source,
      ].join('\n\n'),
      conversation: [],
      memories: [],
      knowledge: [],
      languageHint: 'fr',
      maxOutputCharacters: 6_000,
    });
    if (context.signal?.aborted) throw new Error('ABORTED');
    if (!response?.answer.trim()) throw new Error('PROJECT_ANALYSIS_UNAVAILABLE');
    return {
      capability,
      analysis: response.answer.trim(),
      engine: response.provider,
      model: response.model ?? null,
      source: 'current-project-input-only',
      persistence: 'NONE',
      externalAction: 'NONE',
      requiresCoreValidation: true,
    };
  };
  return {
    'main-domain-11:Découpage en lots': create('Découpage en lots'),
    'main-domain-11:Suivi de livrables': create('Suivi de livrables'),
    'main-domain-11:Gestion des dépendances': create('Gestion des dépendances'),
  };
}
