/**
 * Source-backed capability traceability.
 * The 50 Phase-1 requirements and 14 Phase-2 comparison rows are transcribed
 * from the recovered master document. These are requirements, not proof of
 * implementation. Validation remains PENDING until tests are actually run.
 */
export type CapabilityValidationStatus = 'PENDING' | 'TESTED' | 'VALIDATED' | 'BLOCKED';

export interface Phase1Capability {
  id: number;
  phase: 1;
  label: string;
  required: true;
  validationStatus: CapabilityValidationStatus;
}

export interface Phase2SubCapability {
  id: number;
  phase: 2;
  label: string;
  referenceChatgpt: boolean;
  orionSpecific: boolean;
  communicatedStatus: 'CONFIRMED' | 'PARTIAL' | 'TO_AUDIT';
  validationStatus: CapabilityValidationStatus;
}

export const CAPABILITY_SOURCE = {
  path: 'docs/specifications/intelligence/point-2-1-comprehension-et-raisonnement.md',
  phase1HistoricalCommit: '9472e0290f623f1db65f1f254e759fb4fdd4829d',
  phase2HistoricalCommit: '6101639c772de0c449caf8291dc6ab39b989e44e',
} as const;

export const ORION_PHASE1_CAPABILITIES: readonly Phase1Capability[] = [
  {
    "id": 1,
    "label": "Compréhension du langage naturel",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 2,
    "label": "Compréhension des phrases complexes",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 3,
    "label": "Compréhension des synonymes et formulations équivalentes",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 4,
    "label": "Compréhension du langage familier",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 5,
    "label": "Interprétation des fautes de frappe et de langue",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 6,
    "label": "Compréhension des instructions complexes",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 7,
    "label": "Reconnaissance de l'intention d'une demande",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 8,
    "label": "Compréhension des demandes implicites",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 9,
    "label": "Interprétation du sens d'une phrase selon son contexte",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 10,
    "label": "Compréhension de plusieurs langues",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 11,
    "label": "Traduction entre différentes langues",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 12,
    "label": "Conservation du contexte d'une conversation",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 13,
    "label": "Prise en compte des messages précédents",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 14,
    "label": "Compréhension des références aux éléments précédents",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 15,
    "label": "Maintien du sujet d'une conversation",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 16,
    "label": "Gestion des changements de sujet",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 17,
    "label": "Suivi des conversations longues",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 18,
    "label": "Adaptation des réponses au contexte",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 19,
    "label": "Prise en compte des instructions et préférences mémorisées",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 20,
    "label": "Demande de précisions lorsque nécessaire",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 21,
    "label": "Raisonnement logique",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 22,
    "label": "Raisonnement en plusieurs étapes",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 23,
    "label": "Résolution de problèmes",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 24,
    "label": "Décomposition de problèmes complexes",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 25,
    "label": "Analyse de situations",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 26,
    "label": "Comparaison de plusieurs possibilités",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 27,
    "label": "Identification des relations entre différents éléments",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 28,
    "label": "Formulation et examen d'hypothèses",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 29,
    "label": "Raisonnement causal",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 30,
    "label": "Vérification de la cohérence d'une réponse",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 31,
    "label": "Détection de contradictions",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 32,
    "label": "Révision d'une réponse après réception de nouvelles informations",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 33,
    "label": "Production de réponses structurées",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 34,
    "label": "Explication de concepts complexes",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 35,
    "label": "Adaptation du niveau de détail",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 36,
    "label": "Présentation de plusieurs solutions",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 37,
    "label": "Présentation des avantages et inconvénients",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 38,
    "label": "Formulation de recommandations",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 39,
    "label": "Justification des recommandations",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 40,
    "label": "Reconnaissance des limites de ses connaissances",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 41,
    "label": "Reconnaissance de l'incertitude",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 42,
    "label": "Correction des erreurs détectées",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 43,
    "label": "Adaptation de la profondeur du raisonnement selon la demande",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 44,
    "label": "Réponses rapides aux demandes simples",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 45,
    "label": "Réflexion approfondie sur les problèmes complexes",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 46,
    "label": "Gestion de plusieurs consignes simultanées",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 47,
    "label": "Gestion de demandes comportant plusieurs objectifs",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 48,
    "label": "Adaptation du style de communication",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 49,
    "label": "Adaptation aux connaissances de l'interlocuteur",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  },
  {
    "id": 50,
    "label": "Amélioration d'une réponse à partir des corrections reçues",
    "phase": 1,
    "required": true,
    "validationStatus": "PENDING"
  }
] as const;

export const ORION_PHASE2_SUBCAPABILITIES: readonly Phase2SubCapability[] = [
  {
    "id": 1,
    "label": "Compréhension du langage naturel",
    "phase": 2,
    "referenceChatgpt": true,
    "orionSpecific": false,
    "communicatedStatus": "PARTIAL",
    "validationStatus": "PENDING"
  },
  {
    "id": 2,
    "label": "Compréhension contextuelle",
    "phase": 2,
    "referenceChatgpt": true,
    "orionSpecific": false,
    "communicatedStatus": "PARTIAL",
    "validationStatus": "PENDING"
  },
  {
    "id": 3,
    "label": "Reconnaissance des intentions et formulations",
    "phase": 2,
    "referenceChatgpt": true,
    "orionSpecific": false,
    "communicatedStatus": "TO_AUDIT",
    "validationStatus": "PENDING"
  },
  {
    "id": 4,
    "label": "Gestion des conversations longues",
    "phase": 2,
    "referenceChatgpt": true,
    "orionSpecific": false,
    "communicatedStatus": "PARTIAL",
    "validationStatus": "PENDING"
  },
  {
    "id": 5,
    "label": "Raisonnement et résolution de problèmes",
    "phase": 2,
    "referenceChatgpt": true,
    "orionSpecific": false,
    "communicatedStatus": "TO_AUDIT",
    "validationStatus": "PENDING"
  },
  {
    "id": 6,
    "label": "Analyse des situations complexes",
    "phase": 2,
    "referenceChatgpt": true,
    "orionSpecific": false,
    "communicatedStatus": "TO_AUDIT",
    "validationStatus": "PENDING"
  },
  {
    "id": 7,
    "label": "Comparaison de plusieurs solutions",
    "phase": 2,
    "referenceChatgpt": true,
    "orionSpecific": false,
    "communicatedStatus": "TO_AUDIT",
    "validationStatus": "PENDING"
  },
  {
    "id": 8,
    "label": "Argumentation et explication",
    "phase": 2,
    "referenceChatgpt": true,
    "orionSpecific": false,
    "communicatedStatus": "TO_AUDIT",
    "validationStatus": "PENDING"
  },
  {
    "id": 9,
    "label": "Détection des contradictions",
    "phase": 2,
    "referenceChatgpt": true,
    "orionSpecific": false,
    "communicatedStatus": "TO_AUDIT",
    "validationStatus": "PENDING"
  },
  {
    "id": 10,
    "label": "Autocorrection",
    "phase": 2,
    "referenceChatgpt": true,
    "orionSpecific": false,
    "communicatedStatus": "TO_AUDIT",
    "validationStatus": "PENDING"
  },
  {
    "id": 11,
    "label": "Réflexion adaptative",
    "phase": 2,
    "referenceChatgpt": true,
    "orionSpecific": true,
    "communicatedStatus": "PARTIAL",
    "validationStatus": "PENDING"
  },
  {
    "id": 12,
    "label": "Questions de clarification",
    "phase": 2,
    "referenceChatgpt": true,
    "orionSpecific": false,
    "communicatedStatus": "TO_AUDIT",
    "validationStatus": "PENDING"
  },
  {
    "id": 13,
    "label": "Initiatives et suggestions pertinentes",
    "phase": 2,
    "referenceChatgpt": true,
    "orionSpecific": true,
    "communicatedStatus": "TO_AUDIT",
    "validationStatus": "PENDING"
  },
  {
    "id": 14,
    "label": "Gestion de demandes multiples",
    "phase": 2,
    "referenceChatgpt": true,
    "orionSpecific": true,
    "communicatedStatus": "PARTIAL",
    "validationStatus": "PENDING"
  }
] as const;

export function validateCapabilityTraceability(): string[] {
  const errors: string[] = [];
  if (ORION_PHASE1_CAPABILITIES.length !== 50) errors.push('PHASE1_COUNT_MISMATCH');
  if (ORION_PHASE2_SUBCAPABILITIES.length !== 14) errors.push('PHASE2_COUNT_MISMATCH');
  if (ORION_PHASE1_CAPABILITIES.some((item, index) => item.id !== index + 1)) errors.push('PHASE1_IDS_NOT_CONTIGUOUS');
  if (ORION_PHASE2_SUBCAPABILITIES.some((item, index) => item.id !== index + 1)) errors.push('PHASE2_IDS_NOT_CONTIGUOUS');
  if (new Set(ORION_PHASE1_CAPABILITIES.map((item) => item.label)).size !== 50) errors.push('PHASE1_DUPLICATE_LABEL');
  if (new Set(ORION_PHASE2_SUBCAPABILITIES.map((item) => item.label)).size !== 14) errors.push('PHASE2_DUPLICATE_LABEL');
  return errors;
}

export function getOrionCapabilityTraceabilitySummary() {
  return {
    phase1: ORION_PHASE1_CAPABILITIES.length,
    phase2: ORION_PHASE2_SUBCAPABILITIES.length,
    total: ORION_PHASE1_CAPABILITIES.length + ORION_PHASE2_SUBCAPABILITIES.length,
    validationPending: [...ORION_PHASE1_CAPABILITIES, ...ORION_PHASE2_SUBCAPABILITIES]
      .filter((item) => item.validationStatus === 'PENDING').length,
  };
}
