import {
  EXTERNAL_RESOURCE_SLOTS,
  FIFTY_CAPABILITIES_SECTIONS,
  OFFICIAL_14_SUB_CAPABILITIES,
  OFFICIAL_FUNCTIONAL_FAMILIES,
  OFFICIAL_FUNCTIONAL_GROUPINGS,
  OFFICIAL_INTERNAL_ROLES,
  OFFICIAL_LIFECYCLE_STATES,
  type OrionCompletenessStatus,
} from './OrionArchitectureRegistry';
import type { OrionSpecializedDomainDescriptor } from './OrionSpecializedDomains';
import type { OrionTransversalGroup } from './OrionTransversalGroups';

/**
 * Official main-domain definitions are still unavailable. These slots are
 * stable integration points only: they intentionally contain no invented
 * names, family assignments, missions, permissions, or behavior.
 */
export interface OrionMainDomainSlot {
  id: string;
  ordinal: number;
  officialName: null;
  familyId: null;
  mission: null;
  status: 'RESSOURCE_ABSENTE';
  definitionSource: null;
  requiredFields: readonly string[];
}

const MAIN_DOMAIN_REQUIRED_FIELDS = [
  'officialName',
  'familyId',
  'mission',
  'objectives',
  'responsibilities',
  'capabilities',
  'allowedActions',
  'forbiddenActions',
  'inputs',
  'outputs',
  'memoryAccess',
  'tools',
  'engines',
  'dependencies',
  'permissions',
  'lifecycle',
  'tests',
] as const;

export const ORION_MAIN_DOMAIN_SLOTS: readonly OrionMainDomainSlot[] = Array.from(
  { length: 32 },
  (_, index) => ({
    id: `main-domain-slot-${String(index + 1).padStart(2, '0')}`,
    ordinal: index + 1,
    officialName: null,
    familyId: null,
    mission: null,
    status: 'RESSOURCE_ABSENTE' as const,
    definitionSource: null,
    requiredFields: MAIN_DOMAIN_REQUIRED_FIELDS,
  })
);

/** Exact 50 capability labels restored from the master-draft source document. */
export const ORION_OFFICIAL_50_CAPABILITIES = [
  'Compréhension du langage naturel',
  'Compréhension des phrases complexes',
  'Compréhension des synonymes et formulations équivalentes',
  'Compréhension du langage familier',
  'Interprétation des fautes de frappe et de langue',
  'Compréhension des instructions complexes',
  'Reconnaissance de l’intention d’une demande',
  'Compréhension des demandes implicites',
  'Interprétation du sens d’une phrase selon son contexte',
  'Compréhension de plusieurs langues',
  'Traduction entre différentes langues',
  'Conservation du contexte d’une conversation',
  'Prise en compte des messages précédents',
  'Compréhension des références aux éléments précédents',
  'Maintien du sujet d’une conversation',
  'Gestion des changements de sujet',
  'Suivi des conversations longues',
  'Adaptation des réponses au contexte',
  'Prise en compte des instructions et préférences mémorisées',
  'Demande de précisions lorsque nécessaire',
  'Raisonnement logique',
  'Raisonnement en plusieurs étapes',
  'Résolution de problèmes',
  'Décomposition de problèmes complexes',
  'Analyse de situations',
  'Comparaison de plusieurs possibilités',
  'Identification des relations entre différents éléments',
  'Formulation et examen d’hypothèses',
  'Raisonnement causal',
  'Vérification de la cohérence d’une réponse',
  'Détection de contradictions',
  'Révision d’une réponse après réception de nouvelles informations',
  'Production de réponses structurées',
  'Explication de concepts complexes',
  'Adaptation du niveau de détail',
  'Présentation de plusieurs solutions',
  'Présentation des avantages et inconvénients',
  'Formulation de recommandations',
  'Justification des recommandations',
  'Reconnaissance des limites de ses connaissances',
  'Reconnaissance de l’incertitude',
  'Correction des erreurs détectées',
  'Adaptation de la profondeur du raisonnement selon la demande',
  'Réponses rapides aux demandes simples',
  'Réflexion approfondie sur les problèmes complexes',
  'Gestion de plusieurs consignes simultanées',
  'Gestion de demandes comportant plusieurs objectifs',
  'Adaptation du style de communication',
  'Adaptation aux connaissances de l’interlocuteur',
  'Amélioration d’une réponse à partir des corrections reçues',
] as const;

/**
 * The separate 14-row comparative matrix from the recovered source document.
 * Its reported states are historical inputs, not implementation evidence.
 */
export const ORION_COMPARATIVE_14_SUB_CAPABILITIES = [
  { id: 1, label: 'Compréhension du langage naturel', chatgptReference: true, orionNative: false, reportedState: 'PARTIEL' },
  { id: 2, label: 'Compréhension contextuelle', chatgptReference: true, orionNative: false, reportedState: 'PARTIEL' },
  { id: 3, label: 'Reconnaissance des intentions et formulations', chatgptReference: true, orionNative: false, reportedState: 'A_AUDITER' },
  { id: 4, label: 'Gestion des conversations longues', chatgptReference: true, orionNative: false, reportedState: 'PARTIEL' },
  { id: 5, label: 'Raisonnement et résolution de problèmes', chatgptReference: true, orionNative: false, reportedState: 'A_AUDITER' },
  { id: 6, label: 'Analyse des situations complexes', chatgptReference: true, orionNative: false, reportedState: 'A_AUDITER' },
  { id: 7, label: 'Comparaison de plusieurs solutions', chatgptReference: true, orionNative: false, reportedState: 'A_AUDITER' },
  { id: 8, label: 'Argumentation et explication', chatgptReference: true, orionNative: false, reportedState: 'A_AUDITER' },
  { id: 9, label: 'Détection des contradictions', chatgptReference: true, orionNative: false, reportedState: 'A_AUDITER' },
  { id: 10, label: 'Autocorrection', chatgptReference: true, orionNative: false, reportedState: 'A_AUDITER' },
  { id: 11, label: 'Réflexion adaptative', chatgptReference: true, orionNative: true, reportedState: 'PARTIEL' },
  { id: 12, label: 'Questions de clarification', chatgptReference: true, orionNative: false, reportedState: 'A_AUDITER' },
  { id: 13, label: 'Initiatives et suggestions pertinentes', chatgptReference: true, orionNative: true, reportedState: 'A_AUDITER' },
  { id: 14, label: 'Gestion de demandes multiples', chatgptReference: true, orionNative: true, reportedState: 'PARTIEL' },
] as const;

export const ORION_INTERACTION_RULES = [
  { id: 1, title: 'Circuit central d’exécution CORE', enforcedBy: 'OrionCore.respond / invokeDomain' },
  { id: 2, title: 'Coopération multi-domaines', enforcedBy: 'OrionMasterAgent DAG' },
  { id: 3, title: 'Partage selon les permissions', enforcedBy: 'OrionMemorySpaces + consentements' },
  { id: 4, title: 'Arbitrage des conflits', enforcedBy: 'OrionIntelligentMemory (détection contradictions)' },
  { id: 5, title: 'Isolation des erreurs et repli', enforcedBy: 'try/finally IDLE + fallback CORE' },
  { id: 6, title: 'Priorité et ressources', enforcedBy: 'File séquentielle 1 active / 1 en attente' },
  { id: 7, title: 'Contrôle des actions externes', enforcedBy: 'Passerelle loopback + consentement recherche' },
  { id: 8, title: 'Communication et traçabilité', enforcedBy: 'Journal d’audit sans texte utilisateur' },
  { id: 9, title: 'Apprentissage contrôlé', enforcedBy: 'Mémoire expérientielle explicite' },
  { id: 10, title: 'Continuité et récupération', enforcedBy: 'Sauvegarde chiffrée ORIONBK1 + orion-recover' },
] as const;

export const ORION_FUNCTIONAL_SCENARIOS = [
  'Question simple',
  'Recherche scientifique',
  'Organisation personnelle',
  'Diagnostic Android',
  'Conception énergétique',
  'Suivi des habitudes de santé et du sommeil, sans diagnostic',
  'Incident de sécurité',
  'Création immersive et simulation',
  'Évolution des connaissances',
  'Projet entrepreneurial global',
] as const;

export const ORION_EXCEPTIONAL_CASES = [
  'Coupure Internet',
  'Mémoire centrale indisponible',
  'RAM insuffisante',
  'Domaine défaillant',
  'Qwen indisponible',
  'Informations contradictoires',
  'Permission refusée',
  'Stockage presque plein',
  'Batterie faible ou surchauffe',
  'Mission impossible',
  'Interruption brutale',
  'Incidents simultanés',
] as const;

export const ORION_PROTECTION_PILLARS = [
  'Sécurité',
  'Continuité',
  'Confidentialité',
  'Résilience',
  'Gestion des ressources',
  'Gouvernance',
] as const;

export interface OrionArchitectureManifest {
  identity: 'ORION';
  authority: 'CORE';
  counts: {
    families: 8;
    mainDomains: 32;
    specializedDomains: 10;
    transversalGroups: 12;
    functionalGroupings: 11;
    internalRoles: 11;
    capabilities: 50;
    comparativeSubCapabilities: 14;
    lifecycleStates: 14;
    interactionRules: 10;
    scenarios: 10;
    exceptionalCases: 12;
    protectionPillars: 6;
  };
  families: typeof OFFICIAL_FUNCTIONAL_FAMILIES;
  mainDomains: readonly OrionMainDomainSlot[];
  specializedDomains: readonly OrionSpecializedDomainDescriptor[];
  transversalGroups: readonly OrionTransversalGroup[];
  functionalGroupings: typeof OFFICIAL_FUNCTIONAL_GROUPINGS;
  internalRoles: typeof OFFICIAL_INTERNAL_ROLES;
  lifecycleStates: typeof OFFICIAL_LIFECYCLE_STATES;
  capabilitySections: typeof FIFTY_CAPABILITIES_SECTIONS;
  capabilities: typeof ORION_OFFICIAL_50_CAPABILITIES;
  subCapabilities: typeof OFFICIAL_14_SUB_CAPABILITIES;
  comparativeSubCapabilities: typeof ORION_COMPARATIVE_14_SUB_CAPABILITIES;
  externalResources: typeof EXTERNAL_RESOURCE_SLOTS;
  interactionRules: typeof ORION_INTERACTION_RULES;
  scenarios: typeof ORION_FUNCTIONAL_SCENARIOS;
  exceptionalCases: typeof ORION_EXCEPTIONAL_CASES;
  protectionPillars: typeof ORION_PROTECTION_PILLARS;
  mainDomainsStatus: OrionCompletenessStatus;
}

export function buildOrionArchitectureManifest(
  specializedDomains: readonly OrionSpecializedDomainDescriptor[],
  transversalGroups: readonly OrionTransversalGroup[]
): OrionArchitectureManifest {
  return {
    identity: 'ORION',
    authority: 'CORE',
    counts: {
      families: 8,
      mainDomains: 32,
      specializedDomains: 10,
      transversalGroups: 12,
      functionalGroupings: 11,
      internalRoles: 11,
      capabilities: 50,
      comparativeSubCapabilities: 14,
      lifecycleStates: 14,
      interactionRules: 10,
      scenarios: 10,
      exceptionalCases: 12,
      protectionPillars: 6,
    },
    families: OFFICIAL_FUNCTIONAL_FAMILIES,
    mainDomains: ORION_MAIN_DOMAIN_SLOTS,
    specializedDomains,
    transversalGroups,
    functionalGroupings: OFFICIAL_FUNCTIONAL_GROUPINGS,
    internalRoles: OFFICIAL_INTERNAL_ROLES,
    lifecycleStates: OFFICIAL_LIFECYCLE_STATES,
    capabilitySections: FIFTY_CAPABILITIES_SECTIONS,
    capabilities: ORION_OFFICIAL_50_CAPABILITIES,
    subCapabilities: OFFICIAL_14_SUB_CAPABILITIES,
    comparativeSubCapabilities: ORION_COMPARATIVE_14_SUB_CAPABILITIES,
    externalResources: EXTERNAL_RESOURCE_SLOTS,
    interactionRules: ORION_INTERACTION_RULES,
    scenarios: ORION_FUNCTIONAL_SCENARIOS,
    exceptionalCases: ORION_EXCEPTIONAL_CASES,
    protectionPillars: ORION_PROTECTION_PILLARS,
    mainDomainsStatus: 'RESSOURCE_ABSENTE',
  };
}

export function validateOrionArchitectureManifest(
  manifest: OrionArchitectureManifest
): string[] {
  const errors: string[] = [];
  if (manifest.families.length !== manifest.counts.families) errors.push('FAMILY_COUNT_MISMATCH');
  if (manifest.mainDomains.length !== manifest.counts.mainDomains) errors.push('MAIN_DOMAIN_SLOT_COUNT_MISMATCH');
  if (manifest.specializedDomains.length !== manifest.counts.specializedDomains) errors.push('SPECIALIZED_DOMAIN_COUNT_MISMATCH');
  if (manifest.transversalGroups.length !== manifest.counts.transversalGroups) errors.push('TRANSVERSAL_GROUP_COUNT_MISMATCH');
  if (manifest.functionalGroupings.length !== manifest.counts.functionalGroupings) errors.push('FUNCTIONAL_GROUPING_COUNT_MISMATCH');
  if (manifest.internalRoles.length !== manifest.counts.internalRoles) errors.push('INTERNAL_ROLE_COUNT_MISMATCH');
  if (manifest.lifecycleStates.length !== manifest.counts.lifecycleStates) errors.push('LIFECYCLE_STATE_COUNT_MISMATCH');
  if (manifest.capabilities.length !== manifest.counts.capabilities) errors.push('CAPABILITY_COUNT_MISMATCH');
  if (manifest.subCapabilities.length !== manifest.counts.comparativeSubCapabilities) errors.push('SUB_CAPABILITY_COUNT_MISMATCH');
  if (manifest.comparativeSubCapabilities.length !== manifest.counts.comparativeSubCapabilities) errors.push('COMPARATIVE_MATRIX_COUNT_MISMATCH');
  if (manifest.interactionRules.length !== manifest.counts.interactionRules) errors.push('INTERACTION_RULE_COUNT_MISMATCH');
  if (manifest.scenarios.length !== manifest.counts.scenarios) errors.push('SCENARIO_COUNT_MISMATCH');
  if (manifest.exceptionalCases.length !== manifest.counts.exceptionalCases) errors.push('EXCEPTIONAL_CASE_COUNT_MISMATCH');
  if (manifest.protectionPillars.length !== manifest.counts.protectionPillars) errors.push('PROTECTION_PILLAR_COUNT_MISMATCH');
  if (manifest.mainDomains.some((slot, index) =>
    slot.ordinal !== index + 1 ||
    slot.officialName !== null ||
    slot.familyId !== null ||
    slot.mission !== null ||
    slot.status !== 'RESSOURCE_ABSENTE'
  )) errors.push('MAIN_DOMAIN_SLOT_FABRICATION_OR_ORDER_ERROR');
  if (new Set(manifest.mainDomains.map((slot) => slot.id)).size !== manifest.counts.mainDomains) {
    errors.push('MAIN_DOMAIN_SLOT_ID_COLLISION');
  }
  if (manifest.capabilities.length !== new Set(manifest.capabilities).size) errors.push('DUPLICATE_CAPABILITY_LABEL');
  return errors;
}
