import type { OrionMainDomainCapabilityHandler, OrionMainDomainCapabilityHandlers } from './OrionMainDomainExecutors';
import type { OrionModelGateway } from './types';

const CAPABILITY_INSTRUCTIONS: Readonly<Record<string, string>> = {
  'Compréhension multilingue': 'Comprendre le message dans sa langue d’origine. Identifier la langue, préserver le sens, les nuances et les termes techniques. Ne pas traduire si cela n’est pas utile.',
  'Désambiguïsation': 'Identifier les ambiguïtés qui changent matériellement l’interprétation. Distinguer les interprétations possibles, indiquer les indices et ne poser une question que si une information essentielle manque.',
  'Extraction des contraintes': 'Extraire les objectifs, contraintes explicites, échéances, formats, ressources, exclusions et critères de réussite. Distinguer les éléments explicites des déductions.',
  'Reconnaissance d’intention': 'Identifier l’intention principale et les intentions secondaires, le résultat attendu et le type de traitement requis. Ne pas exécuter d’action : préparer uniquement une qualification pour CORE.',
};

function readMessage(input: Readonly<Record<string, unknown>>): string {
  const value = typeof input.message === 'string' ? input.message : input.text;
  if (typeof value !== 'string' || !value.trim()) throw new Error('MESSAGE_REQUIRED');
  if (value.length > 12_000) throw new Error('MESSAGE_TOO_LONG');
  return value.trim();
}

function createHandler(
  modelGateway: OrionModelGateway,
  capability: string,
): OrionMainDomainCapabilityHandler {
  return async (input, context) => {
    const message = readMessage(input);
    if (context.signal?.aborted) throw new Error('ABORTED');
    const response = await modelGateway.generate({
      userMessage: [
        'Tu es le moteur linguistique du domaine 1 d’ORION. Tu aides CORE, tu ne le remplaces jamais.',
        'Capacité : ' + capability,
        CAPABILITY_INSTRUCTIONS[capability],
        'Retourne une analyse structurée en français, même si le message source est dans une autre langue.',
        'Sépare clairement les faits explicites, les interprétations, les incertitudes et les éventuelles questions.',
        'N’invente aucune information. Ne déclenche aucune action et ne mémorise rien.',
        'Message à analyser :',
        message,
      ].join('\\n\\n'),
      conversation: [],
      memories: [],
      knowledge: [],
      languageHint: 'fr',
      maxOutputCharacters: 4_000,
    });
    if (context.signal?.aborted) throw new Error('ABORTED');
    if (!response?.answer.trim()) throw new Error('LINGUISTIC_ENGINE_UNAVAILABLE');
    return {
      capability,
      languageEngine: response.provider,
      model: response.model ?? null,
      analysis: response.answer.trim(),
      source: 'current-request-only',
      requiresCoreValidation: true,
    };
  };
}

const DOMAIN_02_INSTRUCTIONS: Readonly<Record<string, string>> = {
  'Raisonnement multi-étapes': 'Décomposer le problème en sous-problèmes ordonnés. Expliciter les prémisses, étapes, dépendances et contrôles intermédiaires.',
  'Analyse causale': 'Distinguer corrélation et causalité. Identifier causes possibles, mécanismes, facteurs confondants et éléments nécessaires pour confirmer les liens.',
  'Résolution de problèmes': 'Formaliser le problème, les données, les contraintes et les critères de réussite. Proposer une démarche de résolution vérifiable et signaler les données manquantes.',
  'Vérification logique': 'Contrôler la cohérence des prémisses et conclusions, détecter contradictions, raisonnements circulaires et sauts logiques. Ne pas transformer une plausibilité en preuve.',
};

function createDomain02Handler(
  modelGateway: OrionModelGateway,
  capability: string,
): OrionMainDomainCapabilityHandler {
  return async (input, context) => {
    const message = readMessage(input);
    if (context.signal?.aborted) throw new Error('ABORTED');
    const response = await modelGateway.generate({
      userMessage: [
        'Tu es le moteur de raisonnement du domaine 2 d’ORION. CORE conserve l’autorité et la validation finale.',
        'Capacité : ' + capability,
        DOMAIN_02_INSTRUCTIONS[capability],
        'Fournis une démarche structurée, vérifiable et proportionnée. Distingue les données, hypothèses, inférences et conclusions.',
        'Signale les incertitudes et les informations manquantes. N’invente pas de données, ne déclenche aucune action et ne mémorise rien.',
        'Problème à traiter :',
        message,
      ].join('\\n\\n'),
      conversation: [],
      memories: [],
      knowledge: [],
      languageHint: 'fr',
      maxOutputCharacters: 6_000,
    });
    if (context.signal?.aborted) throw new Error('ABORTED');
    if (!response?.answer.trim()) throw new Error('REASONING_ENGINE_UNAVAILABLE');
    return {
      capability,
      reasoningEngine: response.provider,
      model: response.model ?? null,
      analysis: response.answer.trim(),
      source: 'current-task-input-only',
      requiresCoreValidation: true,
    };
  };
}

/** Complete Qwen-backed handlers for the four capabilities of main domain 02. */
export function createOrionMainDomain02Handlers(
  modelGateway: OrionModelGateway,
): OrionMainDomainCapabilityHandlers {
  const handlers: Record<string, OrionMainDomainCapabilityHandler> = {};
  for (const capability of Object.keys(DOMAIN_02_INSTRUCTIONS)) {
    handlers['main-domain-02:' + capability] = createDomain02Handler(modelGateway, capability);
  }
  return handlers;
}

/** Complete Qwen-backed handlers for the four capabilities of main domain 01. */
export function createOrionMainDomain01Handlers(
  modelGateway: OrionModelGateway,
): OrionMainDomainCapabilityHandlers {
  const handlers: Record<string, OrionMainDomainCapabilityHandler> = {};
  for (const capability of Object.keys(CAPABILITY_INSTRUCTIONS)) {
    handlers['main-domain-01:' + capability] = createHandler(modelGateway, capability);
  }
  return handlers;
}
