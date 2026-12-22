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

const DOMAIN_03_INSTRUCTIONS: Readonly<Record<string, string>> = {
  'Analyse multicritère': 'Comparer les options selon des critères explicites, des poids déclarés et des données disponibles. Signaler tout poids ou donnée manquante au lieu de l’inventer.',
  'Scénarios': 'Construire des scénarios de référence, favorables et défavorables à partir des hypothèses fournies. Distinguer les hypothèses des faits et exposer les sensibilités.',
  'Optimisation sous contraintes': 'Formaliser l’objectif, les variables, les contraintes dures et souples. Proposer une solution ou une méthode calculable et vérifier la faisabilité.',
  'Analyse de risques décisionnels': 'Identifier les risques, leur probabilité et leur impact uniquement lorsque les éléments le permettent. Décrire les incertitudes et les mesures de réduction possibles.',
};

function createDomain03Handler(
  modelGateway: OrionModelGateway,
  capability: string,
): OrionMainDomainCapabilityHandler {
  return async (input, context) => {
    const message = readMessage(input);
    if (context.signal?.aborted) throw new Error('ABORTED');
    const response = await modelGateway.generate({
      userMessage: [
        'Tu es le moteur d’analyse décisionnelle du domaine 3 d’ORION. Tu prépares une aide à la décision; CORE et l’utilisateur conservent la décision.',
        'Capacité : ' + capability,
        DOMAIN_03_INSTRUCTIONS[capability],
        'Présente les critères, hypothèses, données, résultats, compromis et limites. Ne fabrique ni chiffres ni probabilités.',
        'N’exécute aucune décision, transaction, commande ou engagement externe. Ne mémorise rien.',
        'Demande d’analyse :',
        message,
      ].join('\\n\\n'),
      conversation: [],
      memories: [],
      knowledge: [],
      languageHint: 'fr',
      maxOutputCharacters: 6_000,
    });
    if (context.signal?.aborted) throw new Error('ABORTED');
    if (!response?.answer.trim()) throw new Error('DECISION_ENGINE_UNAVAILABLE');
    return {
      capability,
      analysisEngine: response.provider,
      model: response.model ?? null,
      analysis: response.answer.trim(),
      source: 'current-task-input-only',
      decisionAuthority: 'CORE_AND_USER',
      requiresCoreValidation: true,
    };
  };
}

/** Complete Qwen-backed handlers for the four capabilities of main domain 03. */
export function createOrionMainDomain03Handlers(
  modelGateway: OrionModelGateway,
): OrionMainDomainCapabilityHandlers {
  const handlers: Record<string, OrionMainDomainCapabilityHandler> = {};
  for (const capability of Object.keys(DOMAIN_03_INSTRUCTIONS)) {
    handlers['main-domain-03:' + capability] = createDomain03Handler(modelGateway, capability);
  }
  return handlers;
}

const DOMAIN_04_INSTRUCTIONS: Readonly<Record<string, string>> = {
  'Adaptation contextuelle': 'Adapter la forme, le niveau de détail et la méthode à l’objectif explicite, au contexte autorisé et aux contraintes de la tâche. Ne pas inférer de préférence durable.',
  'Gestion des priorités': 'Classer les éléments selon urgence, importance, dépendances, coût et risque explicitement fournis. Expliquer les critères et signaler les données absentes.',
  'Détection des contradictions': 'Comparer les informations du message et du contexte fourni, repérer les contradictions et préciser leur portée. Ne pas résoudre arbitrairement un conflit de faits.',
  'Calibration de l’incertitude': 'Distinguer faits, déductions, hypothèses et inconnues. Qualifier l’incertitude de manière qualitative si aucune base chiffrée fiable n’existe.',
};

function createDomain04Handler(
  modelGateway: OrionModelGateway,
  capability: string,
): OrionMainDomainCapabilityHandler {
  return async (input, context) => {
    const message = readMessage(input);
    if (context.signal?.aborted) throw new Error('ABORTED');
    const response = await modelGateway.generate({
      userMessage: [
        'Tu es le moteur d’intelligence contextuelle du domaine 4 d’ORION. CORE reste l’autorité de routage et de validation.',
        'Capacité : ' + capability,
        DOMAIN_04_INSTRUCTIONS[capability],
        'Utilise uniquement le contexte transmis dans la demande courante. N’invente pas de préférences, souvenirs ou faits manquants.',
        'Expose les éléments explicites, les inférences, les contradictions et les incertitudes. Ne déclenche aucune action et ne mémorise rien.',
        'Demande :',
        message,
      ].join('\\n\\n'),
      conversation: [],
      memories: [],
      knowledge: [],
      languageHint: 'fr',
      maxOutputCharacters: 4_000,
    });
    if (context.signal?.aborted) throw new Error('ABORTED');
    if (!response?.answer.trim()) throw new Error('CONTEXT_ENGINE_UNAVAILABLE');
    return {
      capability,
      contextEngine: response.provider,
      model: response.model ?? null,
      analysis: response.answer.trim(),
      source: 'current-task-input-only',
      requiresCoreValidation: true,
    };
  };
}

/** Complete Qwen-backed handlers for the four capabilities of main domain 04. */
export function createOrionMainDomain04Handlers(
  modelGateway: OrionModelGateway,
): OrionMainDomainCapabilityHandlers {
  const handlers: Record<string, OrionMainDomainCapabilityHandler> = {};
  for (const capability of Object.keys(DOMAIN_04_INSTRUCTIONS)) {
    handlers['main-domain-04:' + capability] = createDomain04Handler(modelGateway, capability);
  }
  return handlers;
}

const DOMAIN_05_INSTRUCTIONS: Readonly<Record<string, string>> = {
  'Dialogue': 'Produire une réponse conversationnelle directe et cohérente avec la demande. Répondre au besoin exprimé, signaler les limites et ne pas inventer d’actions, de souvenirs ou de sources.',
  'Synthèse': 'Extraire les idées essentielles, préserver les faits, les nuances et les réserves. Organiser la synthèse selon l’objectif et ne pas ajouter de contenu absent de la source.',
  'Reformulation': 'Réécrire le contenu pour améliorer la clarté, la fluidité ou le registre demandé, sans modifier le sens, les faits, les engagements ou le niveau de certitude.',
  'Présentation adaptée': 'Choisir une structure et un niveau de détail adaptés au format demandé. Préserver les informations importantes, rendre les limites visibles et éviter toute mise en forme qui déforme le sens.',
};

function createDomain05Handler(
  modelGateway: OrionModelGateway,
  capability: string,
): OrionMainDomainCapabilityHandler {
  return async (input, context) => {
    const source = readMessage(input);
    if (context.signal?.aborted) throw new Error('ABORTED');
    const requestedFormat = typeof input.format === 'string' ? input.format.slice(0, 120) : 'format clair adapté à la demande';
    const requestedTone = typeof input.tone === 'string' ? input.tone.slice(0, 120) : 'naturel, précis et respectueux';
    const response = await modelGateway.generate({
      userMessage: [
        'Tu es l’exécutant de communication conversationnelle du domaine 5 d’ORION.',
        'CORE t’a transmis un contenu à présenter. Tu ne modifies pas les faits validés, les permissions ou les décisions de CORE.',
        'Capacité : ' + capability,
        DOMAIN_05_INSTRUCTIONS[capability],
        'Format demandé : ' + requestedFormat,
        'Ton demandé : ' + requestedTone,
        'Ne prétends jamais qu’une action a été effectuée si le contenu source ne le confirme pas.',
        'Ne crée aucune mémoire, ne contacte aucun tiers et ne déclenche aucune action externe.',
        'Contenu transmis par CORE :',
        source,
      ].join('\\n\\n'),
      conversation: [],
      memories: [],
      knowledge: [],
      languageHint: 'fr',
      maxOutputCharacters: 8_000,
    });
    if (context.signal?.aborted) throw new Error('ABORTED');
    if (!response?.answer.trim()) throw new Error('COMMUNICATION_ENGINE_UNAVAILABLE');
    return {
      capability,
      communicationEngine: response.provider,
      model: response.model ?? null,
      presentation: response.answer.trim(),
      sourcePreserved: true,
      persistence: 'NONE',
      externalAction: 'NONE',
      requiresCoreValidation: true,
    };
  };
}

/** Complete Qwen-backed handlers for all capabilities of main domain 05. */
export function createOrionMainDomain05Handlers(
  modelGateway: OrionModelGateway,
): OrionMainDomainCapabilityHandlers {
  const handlers: Record<string, OrionMainDomainCapabilityHandler> = {};
  for (const capability of Object.keys(DOMAIN_05_INSTRUCTIONS)) {
    handlers['main-domain-05:' + capability] = createDomain05Handler(modelGateway, capability);
  }
  return handlers;
}
