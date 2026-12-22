/**
 * Traceability catalogue recovered from the user's 64-capability register.
 * Phase 1 labels follow the restored 50-capability master source; original
 * register wording is preserved in historicalLabel. Phase 2 labels retain
 * the original 64-register wording and link to the separate comparison matrix.
 * All source statuses remain audit_pending until code and tests provide evidence.
 */
export type OrionCapabilityAuditStatus =
  | 'audit_pending' | 'not_started' | 'in_development' | 'implemented'
  | 'core_connected' | 'tested' | 'validated' | 'validated_on_device' | 'blocked';

export interface OrionCapabilityTraceabilityRecord {
  id: number;
  phase: 1 | 2;
  label: string;
  historicalLabel: string;
  comparativeLabel: string | null;
  module: string;
  sourceCategory: string;
  status: OrionCapabilityAuditStatus;
  dependencies: readonly string[];
  permissions: readonly string[];
  tests: readonly string[];
  evidence: readonly string[];
}

export const ORION_CAPABILITY_TRACEABILITY_SOURCES = {
  "phase1Master": {
    "path": "docs/specifications/intelligence/point-2-1-comprehension-et-raisonnement.md",
    "commitSha": "9472e0290f623f1db65f1f254e759fb4fdd4829d",
    "blobSha": "c5232e8f2771b32f27292eefa9fb08e5c9f73a8b"
  },
  "phase2Comparative": {
    "path": "docs/specifications/intelligence/point-2-1-comprehension-et-raisonnement.md",
    "commitSha": "6101639c772de0c449caf8291dc6ab39b989e44e",
    "blobSha": "c5232e8f2771b32f27292eefa9fb08e5c9f73a8b"
  },
  "historical64Register": {
    "path": "docs/coordination/ORION_CAPABILITY_REGISTER_64.json",
    "commitSha": "2cec7fb92faf9b09208bb1db6bb7356e353eedba",
    "blobSha": "12ca86a5f771a0e55d57d7231d59deea96d784dc"
  }
} as const;

export const ORION_CAPABILITY_TRACEABILITY: readonly OrionCapabilityTraceabilityRecord[] = [
  {
    "id": 1,
    "phase": 1,
    "label": "Compréhension du langage naturel",
    "historicalLabel": "Compréhension du langage naturel",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 2,
    "phase": 1,
    "label": "Compréhension des phrases complexes",
    "historicalLabel": "Compréhension des phrases complexes",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 3,
    "phase": 1,
    "label": "Compréhension des synonymes et formulations équivalentes",
    "historicalLabel": "Synonymes et formulations équivalentes",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 4,
    "phase": 1,
    "label": "Compréhension du langage familier",
    "historicalLabel": "Langage familier",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 5,
    "phase": 1,
    "label": "Interprétation des fautes de frappe et de langue",
    "historicalLabel": "Tolérance aux fautes de frappe et de langue",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 6,
    "phase": 1,
    "label": "Compréhension des instructions complexes",
    "historicalLabel": "Compréhension d'instructions complexes",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 7,
    "phase": 1,
    "label": "Reconnaissance de l’intention d’une demande",
    "historicalLabel": "Reconnaissance des intentions",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 8,
    "phase": 1,
    "label": "Compréhension des demandes implicites",
    "historicalLabel": "Compréhension des demandes implicites",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 9,
    "phase": 1,
    "label": "Interprétation du sens d’une phrase selon son contexte",
    "historicalLabel": "Interprétation contextuelle du sens",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 10,
    "phase": 1,
    "label": "Compréhension de plusieurs langues",
    "historicalLabel": "Compréhension multilingue",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 11,
    "phase": 1,
    "label": "Traduction entre différentes langues",
    "historicalLabel": "Traduction entre langues",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 12,
    "phase": 1,
    "label": "Conservation du contexte d’une conversation",
    "historicalLabel": "Conservation du contexte conversationnel",
    "comparativeLabel": null,
    "module": "ORION_CONTEXT",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 13,
    "phase": 1,
    "label": "Prise en compte des messages précédents",
    "historicalLabel": "Prise en compte des messages précédents",
    "comparativeLabel": null,
    "module": "ORION_CONTEXT",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 14,
    "phase": 1,
    "label": "Compréhension des références aux éléments précédents",
    "historicalLabel": "Résolution des références implicites",
    "comparativeLabel": null,
    "module": "ORION_CONTEXT",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 15,
    "phase": 1,
    "label": "Maintien du sujet d’une conversation",
    "historicalLabel": "Suivi du sujet",
    "comparativeLabel": null,
    "module": "ORION_CONTEXT",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 16,
    "phase": 1,
    "label": "Gestion des changements de sujet",
    "historicalLabel": "Gestion des changements de sujet",
    "comparativeLabel": null,
    "module": "ORION_CONTEXT",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 17,
    "phase": 1,
    "label": "Suivi des conversations longues",
    "historicalLabel": "Conversations longues",
    "comparativeLabel": null,
    "module": "ORION_CONTEXT",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 18,
    "phase": 1,
    "label": "Adaptation des réponses au contexte",
    "historicalLabel": "Adaptation au contexte",
    "comparativeLabel": null,
    "module": "ORION_CONTEXT",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 19,
    "phase": 1,
    "label": "Prise en compte des instructions et préférences mémorisées",
    "historicalLabel": "Préférences mémorisées",
    "comparativeLabel": null,
    "module": "ORION_CONTEXT",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 20,
    "phase": 1,
    "label": "Demande de précisions lorsque nécessaire",
    "historicalLabel": "Demandes de précisions",
    "comparativeLabel": null,
    "module": "ORION_CONTEXT",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 21,
    "phase": 1,
    "label": "Raisonnement logique",
    "historicalLabel": "Raisonnement logique",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 22,
    "phase": 1,
    "label": "Raisonnement en plusieurs étapes",
    "historicalLabel": "Raisonnement en plusieurs étapes",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 23,
    "phase": 1,
    "label": "Résolution de problèmes",
    "historicalLabel": "Résolution de problèmes",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 24,
    "phase": 1,
    "label": "Décomposition de problèmes complexes",
    "historicalLabel": "Décomposition des problèmes",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 25,
    "phase": 1,
    "label": "Analyse de situations",
    "historicalLabel": "Analyse de situations",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 26,
    "phase": 1,
    "label": "Comparaison de plusieurs possibilités",
    "historicalLabel": "Comparaison de possibilités",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 27,
    "phase": 1,
    "label": "Identification des relations entre différents éléments",
    "historicalLabel": "Identification des relations",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 28,
    "phase": 1,
    "label": "Formulation et examen d’hypothèses",
    "historicalLabel": "Formulation et examen d'hypothèses",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 29,
    "phase": 1,
    "label": "Raisonnement causal",
    "historicalLabel": "Raisonnement causal",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 30,
    "phase": 1,
    "label": "Vérification de la cohérence d’une réponse",
    "historicalLabel": "Vérification de cohérence",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 31,
    "phase": 1,
    "label": "Détection de contradictions",
    "historicalLabel": "Détection de contradictions",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 32,
    "phase": 1,
    "label": "Révision d’une réponse après réception de nouvelles informations",
    "historicalLabel": "Révision après nouvelles informations",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 33,
    "phase": 1,
    "label": "Production de réponses structurées",
    "historicalLabel": "Réponses structurées",
    "comparativeLabel": null,
    "module": "ORION_CORE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 34,
    "phase": 1,
    "label": "Explication de concepts complexes",
    "historicalLabel": "Explication de concepts complexes",
    "comparativeLabel": null,
    "module": "ORION_CORE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 35,
    "phase": 1,
    "label": "Adaptation du niveau de détail",
    "historicalLabel": "Adaptation du niveau de détail",
    "comparativeLabel": null,
    "module": "ORION_CORE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 36,
    "phase": 1,
    "label": "Présentation de plusieurs solutions",
    "historicalLabel": "Présentation de plusieurs solutions",
    "comparativeLabel": null,
    "module": "ORION_CORE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 37,
    "phase": 1,
    "label": "Présentation des avantages et inconvénients",
    "historicalLabel": "Avantages/inconvénients",
    "comparativeLabel": null,
    "module": "ORION_CORE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 38,
    "phase": 1,
    "label": "Formulation de recommandations",
    "historicalLabel": "Recommandations",
    "comparativeLabel": null,
    "module": "ORION_CORE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 39,
    "phase": 1,
    "label": "Justification des recommandations",
    "historicalLabel": "Justification des recommandations",
    "comparativeLabel": null,
    "module": "ORION_CORE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 40,
    "phase": 1,
    "label": "Reconnaissance des limites de ses connaissances",
    "historicalLabel": "Reconnaissance des limites",
    "comparativeLabel": null,
    "module": "ORION_CORE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 41,
    "phase": 1,
    "label": "Reconnaissance de l’incertitude",
    "historicalLabel": "Reconnaissance de l'incertitude",
    "comparativeLabel": null,
    "module": "ORION_CORE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 42,
    "phase": 1,
    "label": "Correction des erreurs détectées",
    "historicalLabel": "Correction des erreurs détectées",
    "comparativeLabel": null,
    "module": "ORION_CORE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 43,
    "phase": 1,
    "label": "Adaptation de la profondeur du raisonnement selon la demande",
    "historicalLabel": "Profondeur adaptative",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 44,
    "phase": 1,
    "label": "Réponses rapides aux demandes simples",
    "historicalLabel": "Réponses rapides",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 45,
    "phase": 1,
    "label": "Réflexion approfondie sur les problèmes complexes",
    "historicalLabel": "Analyse approfondie",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 46,
    "phase": 1,
    "label": "Gestion de plusieurs consignes simultanées",
    "historicalLabel": "Gestion de plusieurs consignes",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 47,
    "phase": 1,
    "label": "Gestion de demandes comportant plusieurs objectifs",
    "historicalLabel": "Gestion de demandes multi-objectifs",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 48,
    "phase": 1,
    "label": "Adaptation du style de communication",
    "historicalLabel": "Adaptation du style",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 49,
    "phase": 1,
    "label": "Adaptation aux connaissances de l’interlocuteur",
    "historicalLabel": "Adaptation au niveau de connaissance",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 50,
    "phase": 1,
    "label": "Amélioration d’une réponse à partir des corrections reçues",
    "historicalLabel": "Amélioration à partir des corrections reçues",
    "comparativeLabel": null,
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "FOUNDATION_0_5_0_CATEGORY_2_1",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 51,
    "phase": 2,
    "label": "Compréhension du langage naturel renforcée",
    "historicalLabel": "Compréhension du langage naturel renforcée",
    "comparativeLabel": "Compréhension du langage naturel",
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "PHASE_2_COMPLEMENTARY",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 52,
    "phase": 2,
    "label": "Compréhension contextuelle approfondie",
    "historicalLabel": "Compréhension contextuelle approfondie",
    "comparativeLabel": "Compréhension contextuelle",
    "module": "ORION_CONTEXT",
    "sourceCategory": "PHASE_2_COMPLEMENTARY",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 53,
    "phase": 2,
    "label": "Reconnaissance avancée des intentions et formulations",
    "historicalLabel": "Reconnaissance avancée des intentions et formulations",
    "comparativeLabel": "Reconnaissance des intentions et formulations",
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "PHASE_2_COMPLEMENTARY",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 54,
    "phase": 2,
    "label": "Gestion avancée des conversations longues",
    "historicalLabel": "Gestion avancée des conversations longues",
    "comparativeLabel": "Gestion des conversations longues",
    "module": "ORION_CONTEXT",
    "sourceCategory": "PHASE_2_COMPLEMENTARY",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 55,
    "phase": 2,
    "label": "Raisonnement et résolution de problèmes renforcés",
    "historicalLabel": "Raisonnement et résolution de problèmes renforcés",
    "comparativeLabel": "Raisonnement et résolution de problèmes",
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "PHASE_2_COMPLEMENTARY",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 56,
    "phase": 2,
    "label": "Analyse des situations complexes",
    "historicalLabel": "Analyse des situations complexes",
    "comparativeLabel": "Analyse des situations complexes",
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "PHASE_2_COMPLEMENTARY",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 57,
    "phase": 2,
    "label": "Comparaison approfondie de plusieurs solutions",
    "historicalLabel": "Comparaison approfondie de plusieurs solutions",
    "comparativeLabel": "Comparaison de plusieurs solutions",
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "PHASE_2_COMPLEMENTARY",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 58,
    "phase": 2,
    "label": "Argumentation et explication",
    "historicalLabel": "Argumentation et explication",
    "comparativeLabel": "Argumentation et explication",
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "PHASE_2_COMPLEMENTARY",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 59,
    "phase": 2,
    "label": "Détection avancée des contradictions",
    "historicalLabel": "Détection avancée des contradictions",
    "comparativeLabel": "Détection des contradictions",
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "PHASE_2_COMPLEMENTARY",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 60,
    "phase": 2,
    "label": "Autocorrection",
    "historicalLabel": "Autocorrection",
    "comparativeLabel": "Autocorrection",
    "module": "ORION_INTELLIGENCE",
    "sourceCategory": "PHASE_2_COMPLEMENTARY",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 61,
    "phase": 2,
    "label": "Réflexion adaptative",
    "historicalLabel": "Réflexion adaptative",
    "comparativeLabel": "Réflexion adaptative",
    "module": "ORION_LEARNING",
    "sourceCategory": "PHASE_2_COMPLEMENTARY",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 62,
    "phase": 2,
    "label": "Questions de clarification intelligentes",
    "historicalLabel": "Questions de clarification intelligentes",
    "comparativeLabel": "Questions de clarification",
    "module": "ORION_CONTEXT",
    "sourceCategory": "PHASE_2_COMPLEMENTARY",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 63,
    "phase": 2,
    "label": "Initiatives et suggestions pertinentes",
    "historicalLabel": "Initiatives et suggestions pertinentes",
    "comparativeLabel": "Initiatives et suggestions pertinentes",
    "module": "ORION_TASK",
    "sourceCategory": "PHASE_2_COMPLEMENTARY",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  },
  {
    "id": 64,
    "phase": 2,
    "label": "Gestion avancée de demandes multiples",
    "historicalLabel": "Gestion avancée de demandes multiples",
    "comparativeLabel": "Gestion de demandes multiples",
    "module": "ORION_TASK",
    "sourceCategory": "PHASE_2_COMPLEMENTARY",
    "status": "audit_pending",
    "dependencies": [],
    "permissions": [],
    "tests": [],
    "evidence": []
  }
] as const;

export interface OrionCapabilityTraceabilitySummary {
  total: number;
  phase1: number;
  phase2: number;
  byStatus: Record<OrionCapabilityAuditStatus, number>;
  linkedTests: number;
  evidenceItems: number;
}

export function validateOrionCapabilityTraceability(
  records: readonly OrionCapabilityTraceabilityRecord[] = ORION_CAPABILITY_TRACEABILITY,
): string[] {
  const errors: string[] = [];
  if (records.length !== 64) errors.push('CAPABILITY_REGISTER_COUNT_MISMATCH');
  const ids = records.map((record) => record.id);
  if (new Set(ids).size !== records.length) errors.push('CAPABILITY_REGISTER_DUPLICATE_ID');
  if (records.some((record) => !Number.isInteger(record.id) || record.id < 1 || record.id > 64)) {
    errors.push('CAPABILITY_REGISTER_INVALID_ID');
  }
  if (records.filter((record) => record.phase === 1).length !== 50) {
    errors.push('CAPABILITY_REGISTER_PHASE1_COUNT_MISMATCH');
  }
  if (records.filter((record) => record.phase === 2).length !== 14) {
    errors.push('CAPABILITY_REGISTER_PHASE2_COUNT_MISMATCH');
  }
  if (records.some((record) => (record.id <= 50) !== (record.phase === 1))) {
    errors.push('CAPABILITY_REGISTER_PHASE_ID_MISMATCH');
  }
  if (records.some((record) => !record.label.trim() || !record.historicalLabel.trim() ||
      !record.module.trim() || !record.sourceCategory.trim())) {
    errors.push('CAPABILITY_REGISTER_REQUIRED_METADATA_MISSING');
  }
  if (records.some((record) => record.phase === 2 && !record.comparativeLabel?.trim())) {
    errors.push('CAPABILITY_REGISTER_PHASE2_COMPARISON_MISSING');
  }
  return errors;
}

export function getOrionCapabilityTraceabilitySummary(
  records: readonly OrionCapabilityTraceabilityRecord[] = ORION_CAPABILITY_TRACEABILITY,
): OrionCapabilityTraceabilitySummary {
  const statuses: OrionCapabilityAuditStatus[] = [
    'audit_pending', 'not_started', 'in_development', 'implemented',
    'core_connected', 'tested', 'validated', 'validated_on_device', 'blocked',
  ];
  const byStatus = Object.fromEntries(statuses.map((status) => [status, 0])) as Record<OrionCapabilityAuditStatus, number>;
  let linkedTests = 0;
  let evidenceItems = 0;
  for (const record of records) {
    byStatus[record.status] += 1;
    linkedTests += record.tests.length;
    evidenceItems += record.evidence.length;
  }
  return {
    total: records.length,
    phase1: records.filter((record) => record.phase === 1).length,
    phase2: records.filter((record) => record.phase === 2).length,
    byStatus,
    linkedTests,
    evidenceItems,
  };
}
