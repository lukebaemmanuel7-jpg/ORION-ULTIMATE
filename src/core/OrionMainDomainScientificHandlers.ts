import type { OrionMainDomainCapabilityHandlers } from './OrionMainDomainExecutors';
import type { OrionModelGateway } from './types';

const GUIDANCE: Record<string, string> = {
  'Recherche scientifique': 'Évalue les hypothèses, méthodes, données et sources fournies. Sépare consensus, résultats isolés, limites et questions non résolues. N’invente aucune référence.',
  'Analyse technique': 'Formalise le système, les paramètres, hypothèses, contraintes, unités et modes de défaillance. Distingue calcul, estimation et mesure.',
};
function readProblem(input: Readonly<Record<string, unknown>>): string {
  const value = typeof input.problem === 'string' ? input.problem : typeof input.message === 'string' ? input.message : '';
  if (!value.trim() || value.length > 14_000) throw new Error('SCIENTIFIC_PROBLEM_REQUIRED_OR_TOO_LONG');
  return value.trim();
}
function dimension(value: unknown): Record<string, number> {
  if (!value || typeof value !== 'object' || Array.isArray(value)) throw new Error('DIMENSION_VECTOR_REQUIRED');
  const output: Record<string, number> = {};
  for (const [key, exponent] of Object.entries(value as Record<string, unknown>)) {
    if (!/^[A-Z][A-Z0-9_]{0,15}$/.test(key) || typeof exponent !== 'number' ||
        !Number.isInteger(exponent) || exponent < -12 || exponent > 12) throw new Error('DIMENSION_VECTOR_INVALID');
    output[key] = exponent;
  }
  return Object.fromEntries(Object.entries(output).filter(([, exponent]) => exponent !== 0).sort(([a], [b]) => a.localeCompare(b)));
}

export function createOrionMainDomain14Handlers(modelGateway: OrionModelGateway): OrionMainDomainCapabilityHandlers {
  const analyze = (capability: string) => async (input: Readonly<Record<string, unknown>>, context: { signal?: AbortSignal }) => {
    const problem = readProblem(input);
    if (context.signal?.aborted) throw new Error('ABORTED');
    const response = await modelGateway.generate({
      userMessage: [
        'Tu es le moteur scientifique et technique du domaine 14 d’ORION. CORE garde l’autorité et la validation.',
        'Capacité : ' + capability,
        GUIDANCE[capability],
        'N’invente ni mesures, ni expériences, ni sources. Indique explicitement les hypothèses, incertitudes et données manquantes.',
        'Problème et données :',
        problem,
      ].join('\n\n'),
      conversation: [], memories: [], knowledge: [],
      languageHint: 'fr', maxOutputCharacters: 6_000,
    });
    if (context.signal?.aborted) throw new Error('ABORTED');
    if (!response?.answer.trim()) throw new Error('SCIENTIFIC_ENGINE_UNAVAILABLE');
    return { capability, analysis: response.answer.trim(), engine: response.provider, model: response.model ?? null, persistence: 'NONE', requiresCoreValidation: true };
  };
  return {
    'main-domain-14:Recherche scientifique': analyze('Recherche scientifique'),
    'main-domain-14:Analyse technique': analyze('Analyse technique'),
    'main-domain-14:Vérification dimensionnelle': (input) => {
      const left = dimension(input.leftDimension);
      const right = dimension(input.rightDimension);
      const consistent = JSON.stringify(left) === JSON.stringify(right);
      return {
        consistent,
        leftDimension: left,
        rightDimension: right,
        difference: consistent ? [] : [...new Set([...Object.keys(left), ...Object.keys(right)])]
          .filter((key) => (left[key] ?? 0) !== (right[key] ?? 0))
          .map((key) => ({ dimension: key, leftExponent: left[key] ?? 0, rightExponent: right[key] ?? 0 })),
        method: 'dimension-vector-comparison',
        requiresCoreValidation: true,
      };
    },
  };
}
