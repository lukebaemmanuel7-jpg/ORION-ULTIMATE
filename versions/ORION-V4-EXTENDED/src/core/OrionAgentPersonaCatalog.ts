export type OrionPersonaGroup = 'master' | 'specialist' | 'internal';

export interface OrionAgentPersona {
  id: string;
  displayName: string;
  role: string;
  group: OrionPersonaGroup;
  description: string;
  symbol: string;
}

/**
 * Full 24-persona ORION catalog aligned with OrionAgentPersonaCatalog / OrionAgentsInterface.kt.
 * Canonical rule: every persona is a subordinate capability controlled by CORE, never an
 * independent orchestrator.
 */
export const ORION_AGENT_PERSONAS: OrionAgentPersona[] = [
  {
    id: 'orion',
    displayName: 'ORION',
    role: 'Autorité centrale (CORE)',
    group: 'master',
    description: 'Identité unique du système. Contrôle, assemble et vérifie toutes les réponses.',
    symbol: '◉',
  },
  // Specialists (20)
  {
    id: 'athena',
    displayName: 'ATHENA',
    role: 'Stratégie & arbitrage',
    group: 'specialist',
    description: 'Analyse des compromis, priorisation et cadrage de décision.',
    symbol: '◈',
  },
  {
    id: 'thoth',
    displayName: 'THOTH',
    role: 'Sciences & calcul',
    group: 'specialist',
    description: 'Mathématiques, physique, chimie et vérification logique déterministe.',
    symbol: '△',
  },
  {
    id: 'seshat',
    displayName: 'SESHAT',
    role: 'Recherche documentaire',
    group: 'specialist',
    description: 'Investigation RAG locale et recherche distante Wikipédia FR consentie.',
    symbol: '⌕',
  },
  {
    id: 'mnemosyne',
    displayName: 'MNEMOSYNE',
    role: 'Mémoire structurée',
    group: 'specialist',
    description: 'Indexation des faits personnels/mission et suivi des contradictions.',
    symbol: '▣',
  },
  {
    id: 'hephaestus',
    displayName: 'HEPHAESTUS',
    role: 'Ingénierie & code',
    group: 'specialist',
    description: 'Conception logicielle, scripts, correction de défauts et outillage.',
    symbol: '⌘',
  },
  {
    id: 'ptah',
    displayName: 'PTAH',
    role: 'Architecture système',
    group: 'specialist',
    description: 'Cohérence des modules, contrats d’interface et budgets ressources.',
    symbol: '⬡',
  },
  {
    id: 'horus',
    displayName: 'HORUS',
    role: 'Observation & diagnostic',
    group: 'specialist',
    description: 'Inspection des états runtime, mémoire, stockage et disponibilité.',
    symbol: '◎',
  },
  {
    id: 'argus',
    displayName: 'ARGUS',
    role: 'Sécurité défensive',
    group: 'specialist',
    description: 'Audit des permissions, jetons, sauvegardes chiffrées et entrées.',
    symbol: '◇',
  },
  {
    id: 'hygieia',
    displayName: 'HYGIEIA',
    role: 'Qualité & tests',
    group: 'specialist',
    description: 'Validation unitaire, intégration, régression et propreté du code.',
    symbol: '✓',
  },
  {
    id: 'sophia',
    displayName: 'SOPHIA',
    role: 'Pédagogie & fiches',
    group: 'specialist',
    description: 'Explication progressive, vulgarisation et fiches de révision.',
    symbol: '✦',
  },
  {
    id: 'apollo',
    displayName: 'APOLLO',
    role: 'Planification & objectifs',
    group: 'specialist',
    description: 'Découpage séquentiel des missions et suivi des livrables.',
    symbol: '⌖',
  },
  {
    id: 'hermes',
    displayName: 'HERMES',
    role: 'Communication & passerelles',
    group: 'specialist',
    description: 'Adaptateurs typés, échanges locaux loopback et formatage clair.',
    symbol: '⇄',
  },
  {
    id: 'iris',
    displayName: 'IRIS',
    role: 'Notifications & synthèse vocale',
    group: 'specialist',
    description: 'Restitution claire des alertes, états hors ligne et réponses vocales.',
    symbol: '◌',
  },
  {
    id: 'maat',
    displayName: 'MAAT',
    role: 'Éthique & consentement',
    group: 'specialist',
    description: 'Vérification des autorisations explicites avant transfert ou mémorisation.',
    symbol: '⚖',
  },
  {
    id: 'isis',
    displayName: 'ISIS',
    role: 'Design & ergonomie',
    group: 'specialist',
    description: 'Clarté visuelle, thèmes tactiques et accessibilité multi-écrans.',
    symbol: '✧',
  },
  {
    id: 'bes',
    displayName: 'BES',
    role: 'Assistance quotidienne',
    group: 'specialist',
    description: 'Rappels simples, routines personnelles et interactions rapides.',
    symbol: '●',
  },
  {
    id: 'kronos',
    displayName: 'KRONOS',
    role: 'Temporalité & historique',
    group: 'specialist',
    description: 'Horodatage, échéances et traçabilité chronologique des faits.',
    symbol: '◷',
  },
  {
    id: 'demeter',
    displayName: 'DEMETER',
    role: 'Bibliothèque & données',
    group: 'specialist',
    description: 'Organisation documentaire, imports Office/texte et sauvegardes.',
    symbol: '▤',
  },
  {
    id: 'talos',
    displayName: 'TALOS',
    role: 'Maintenance & résilience',
    group: 'specialist',
    description: 'Gestion des pannes réseau, replis hors ligne et récupération.',
    symbol: '⬢',
  },
  {
    id: 'harmonia',
    displayName: 'HARMONIA',
    role: 'Synthèse finale',
    group: 'specialist',
    description: 'Consolidation cohérente des apports multi-spécialistes sous CORE.',
    symbol: '◈',
  },
  // Internal adapters (3)
  {
    id: 'conversation',
    displayName: 'Conversation',
    role: 'Adaptateur interne',
    group: 'internal',
    description: 'Relie CORE au moteur linguistique local ou au repli déterministe.',
    symbol: '○',
  },
  {
    id: 'memory',
    displayName: 'Mémoire',
    role: 'Adaptateur interne',
    group: 'internal',
    description: 'Exécute les requêtes de recherche structurée pour OrionMasterAgent.',
    symbol: '○',
  },
  {
    id: 'watchtower',
    displayName: 'Watchtower',
    role: 'Adaptateur interne',
    group: 'internal',
    description: 'Encapsule les recherches externes soumises au consentement explicite.',
    symbol: '○',
  },
];
