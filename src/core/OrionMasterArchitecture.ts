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
import {
  ORION_ROLE_CONTRACTS,
  ORION_FAMILY_CONTRACTS,
  ORION_FUNCTIONAL_GROUPING_CONTRACTS,
  ORION_DATA_ENTITY_CATALOG,
  ORION_FAMILY_SUBDOMAIN_INDEX,
  ORION_ARCHITECTURE_GOVERNANCE_CONTRACTS,
  ORION_SCENARIO_CONTRACTS,
  ORION_EXCEPTIONAL_CASE_POLICIES,
  validateOrionArchitectureContracts,
} from './OrionArchitectureContracts';
import {
  ORION_MAIN_DOMAIN_DEFINITIONS,
  ORION_MAIN_DOMAIN_CATALOG_SUMMARY,
  type OrionMainDomainDefinition,
} from './OrionMainDomainCatalog';

export {
  ORION_MAIN_DOMAIN_DEFINITIONS,
  ORION_MAIN_DOMAIN_CATALOG_SUMMARY,
} from './OrionMainDomainCatalog';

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

export interface OrionCapabilityContract {
  readonly id: number;
  readonly label: string;
  readonly section: 'A' | 'B' | 'C' | 'D' | 'E';
  readonly ownerModule: 'ORION_INTELLIGENCE' | 'ORION_CONTEXT' | 'ORION_CORE';
  readonly inputContract: readonly string[];
  readonly outputContract: readonly string[];
  readonly dependencies: readonly string[];
  readonly permissions: readonly string[];
  readonly acceptanceCriteria: readonly string[];
  readonly enginePolicy: 'CORE_NATIVE_WITH_OPTIONAL_LOCAL_QWEN';
  readonly implementationStatus: 'CONTRACT_DEFINED';
  readonly executionStatus: 'NOT_VERIFIED';
}

export const ORION_CAPABILITY_CONTRACTS: readonly OrionCapabilityContract[] =
  ORION_OFFICIAL_50_CAPABILITIES.map((label, index) => {
    const id = index + 1;
    const section: OrionCapabilityContract['section'] =
      id <= 11 ? 'A' : id <= 20 ? 'B' : id <= 32 ? 'C' : id <= 42 ? 'D' : 'E';
    const ownerModule: OrionCapabilityContract['ownerModule'] =
      section === 'B' ? 'ORION_CONTEXT' : section === 'D' ? 'ORION_CORE' : 'ORION_INTELLIGENCE';
    const inputContract =
      section === 'A' ? ['message_courant', 'langue', 'instructions'] :
      section === 'B' ? ['message_courant', 'contexte_conversationnel_autorise', 'preferences_autorisees'] :
      section === 'C' ? ['probleme', 'donnees_fournies', 'contraintes'] :
      section === 'D' ? ['analyse_validee_par_CORE', 'format_demande', 'contraintes_de_reponse'] :
      ['objectif', 'niveau_de_detail', 'ressources_disponibles', 'corrections_autorisees'];
    const outputContract =
      section === 'A' ? ['interpretation', 'intention', 'langue_detectee', 'incertitudes'] :
      section === 'B' ? ['contexte_borne', 'references_resolues', 'besoins_de_clarification'] :
      section === 'C' ? ['raisonnement', 'resultat', 'hypotheses', 'limites'] :
      section === 'D' ? ['reponse_structuree', 'justification', 'avantages_limites'] :
      ['strategie_adaptee', 'niveau_effort', 'proposition_amelioree'];
    const dependencies =
      section === 'A' ? ['CORE', 'ORION_CONTEXT'] :
      section === 'B' ? ['CORE', 'ORION_CONTEXT', 'MEMORY_POLICY'] :
      section === 'C' ? ['CORE', 'ORION_INTELLIGENCE', 'THOTH_OPTIONAL'] :
      section === 'D' ? ['CORE', 'VALIDATION_PIPELINE'] :
      ['CORE', 'RESOURCE_GUARD', 'ORION_CONTEXT'];
    const permissions =
      section === 'B' ? ['READ_AUTHORIZED_CONTEXT_ONLY'] :
      section === 'D' ? ['USE_CORE_VALIDATED_INPUTS'] :
      ['PROCESS_CURRENT_TASK_INPUTS_ONLY'];
    return {
      id,
      label,
      section,
      ownerModule,
      inputContract,
      outputContract,
      dependencies,
      permissions,
      acceptanceCriteria: [
        'Respecter le schéma d’entrée et de sortie',
        'Ne pas inventer les données manquantes',
        'Signaler les limites et incertitudes',
        'Retourner le contrôle de validation à CORE',
      ],
      enginePolicy: 'CORE_NATIVE_WITH_OPTIONAL_LOCAL_QWEN',
      implementationStatus: 'CONTRACT_DEFINED',
      executionStatus: 'NOT_VERIFIED',
    };
  });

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

export const ORION_PHASE2_COMPARISON_CONTRACTS = ORION_COMPARATIVE_14_SUB_CAPABILITIES.map((item) => ({
  id: item.id,
  label: item.label,
  comparisonReference: item.label,
  independentCapability: false as const,
  relationship: 'COMPARATIVE_MATRIX_FOR_PHASE1_CAPABILITIES' as const,
  implementationStatus: 'COMPARATIVE_REFERENCE_ONLY' as const,
}));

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
  familySubdomains: typeof ORION_FAMILY_SUBDOMAIN_INDEX;
  roleContracts: typeof ORION_ROLE_CONTRACTS;
  familyContracts: typeof ORION_FAMILY_CONTRACTS;
  functionalGroupingContracts: typeof ORION_FUNCTIONAL_GROUPING_CONTRACTS;
  dataEntities: typeof ORION_DATA_ENTITY_CATALOG;
  governanceContracts: typeof ORION_ARCHITECTURE_GOVERNANCE_CONTRACTS;
  scenarioContracts: typeof ORION_SCENARIO_CONTRACTS;
  exceptionalCasePolicies: typeof ORION_EXCEPTIONAL_CASE_POLICIES;
  mainDomains: readonly OrionMainDomainDefinition[];
  specializedDomains: readonly OrionSpecializedDomainDescriptor[];
  transversalGroups: readonly OrionTransversalGroup[];
  functionalGroupings: typeof OFFICIAL_FUNCTIONAL_GROUPINGS;
  internalRoles: typeof OFFICIAL_INTERNAL_ROLES;
  lifecycleStates: typeof OFFICIAL_LIFECYCLE_STATES;
  capabilitySections: typeof FIFTY_CAPABILITIES_SECTIONS;
  capabilities: typeof ORION_OFFICIAL_50_CAPABILITIES;
  capabilityContracts: typeof ORION_CAPABILITY_CONTRACTS;
  subCapabilities: typeof OFFICIAL_14_SUB_CAPABILITIES;
  phase2ComparisonContracts: typeof ORION_PHASE2_COMPARISON_CONTRACTS;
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
    familySubdomains: ORION_FAMILY_SUBDOMAIN_INDEX,
    roleContracts: ORION_ROLE_CONTRACTS,
    familyContracts: ORION_FAMILY_CONTRACTS,
    functionalGroupingContracts: ORION_FUNCTIONAL_GROUPING_CONTRACTS,
    dataEntities: ORION_DATA_ENTITY_CATALOG,
    governanceContracts: ORION_ARCHITECTURE_GOVERNANCE_CONTRACTS,
    scenarioContracts: ORION_SCENARIO_CONTRACTS,
    exceptionalCasePolicies: ORION_EXCEPTIONAL_CASE_POLICIES,
    mainDomains: ORION_MAIN_DOMAIN_DEFINITIONS,
    specializedDomains,
    transversalGroups,
    functionalGroupings: OFFICIAL_FUNCTIONAL_GROUPINGS,
    internalRoles: OFFICIAL_INTERNAL_ROLES,
    lifecycleStates: OFFICIAL_LIFECYCLE_STATES,
    capabilitySections: FIFTY_CAPABILITIES_SECTIONS,
    capabilities: ORION_OFFICIAL_50_CAPABILITIES,
    capabilityContracts: ORION_CAPABILITY_CONTRACTS,
    subCapabilities: OFFICIAL_14_SUB_CAPABILITIES,
    phase2ComparisonContracts: ORION_PHASE2_COMPARISON_CONTRACTS,
    comparativeSubCapabilities: ORION_COMPARATIVE_14_SUB_CAPABILITIES,
    externalResources: EXTERNAL_RESOURCE_SLOTS,
    interactionRules: ORION_INTERACTION_RULES,
    scenarios: ORION_FUNCTIONAL_SCENARIOS,
    exceptionalCases: ORION_EXCEPTIONAL_CASES,
    protectionPillars: ORION_PROTECTION_PILLARS,
    mainDomainsStatus: 'NON_IMPLEMENTE',
  };
}

export function validateOrionArchitectureManifest(
  manifest: OrionArchitectureManifest
): string[] {
  const errors: string[] = [];
  const contracts = validateOrionArchitectureContracts();
  if (!contracts.valid) errors.push(...contracts.errors);
  if (manifest.families.length !== manifest.counts.families) errors.push('FAMILY_COUNT_MISMATCH');
  if (manifest.mainDomains.length !== manifest.counts.mainDomains) errors.push('MAIN_DOMAIN_COUNT_MISMATCH');
  if (manifest.mainDomains.some((domain, index) =>
    domain.ordinal !== index + 1 ||
    domain.id !== `main-domain-${String(index + 1).padStart(2, '0')}` ||
    domain.implementationStatus !== 'SPECIFICATION_ONLY'
  )) errors.push('MAIN_DOMAIN_CATALOG_ORDER_OR_STATUS_ERROR');
  if (manifest.specializedDomains.length !== manifest.counts.specializedDomains) errors.push('SPECIALIZED_DOMAIN_COUNT_MISMATCH');
  if (manifest.transversalGroups.length !== manifest.counts.transversalGroups) errors.push('TRANSVERSAL_GROUP_COUNT_MISMATCH');
  if (manifest.functionalGroupings.length !== manifest.counts.functionalGroupings) errors.push('FUNCTIONAL_GROUPING_COUNT_MISMATCH');
  if (manifest.internalRoles.length !== manifest.counts.internalRoles) errors.push('INTERNAL_ROLE_COUNT_MISMATCH');
  if (manifest.lifecycleStates.length !== manifest.counts.lifecycleStates) errors.push('LIFECYCLE_STATE_COUNT_MISMATCH');
  if (manifest.capabilities.length !== manifest.counts.capabilities) errors.push('CAPABILITY_COUNT_MISMATCH');
  if (manifest.capabilityContracts.length !== manifest.counts.capabilities) errors.push('CAPABILITY_CONTRACT_COUNT_MISMATCH');
  if (manifest.capabilityContracts.some((contract, index) =>
    contract.id !== index + 1 || contract.label !== manifest.capabilities[index] ||
    contract.implementationStatus !== 'CONTRACT_DEFINED' || contract.executionStatus !== 'NOT_VERIFIED'
  )) errors.push('CAPABILITY_CONTRACT_ORDER_OR_STATUS_ERROR');
  if (manifest.subCapabilities.length !== manifest.counts.comparativeSubCapabilities) errors.push('SUB_CAPABILITY_COUNT_MISMATCH');
  if (manifest.comparativeSubCapabilities.length !== manifest.counts.comparativeSubCapabilities) errors.push('COMPARATIVE_MATRIX_COUNT_MISMATCH');
  if (manifest.phase2ComparisonContracts.length !== manifest.counts.comparativeSubCapabilities ||
      manifest.phase2ComparisonContracts.some((contract) => contract.independentCapability !== false)) {
    errors.push('PHASE2_COMPARISON_SEMANTICS_ERROR');
  }
  if (manifest.interactionRules.length !== manifest.counts.interactionRules) errors.push('INTERACTION_RULE_COUNT_MISMATCH');
  if (manifest.scenarios.length !== manifest.counts.scenarios) errors.push('SCENARIO_COUNT_MISMATCH');
  if (manifest.exceptionalCases.length !== manifest.counts.exceptionalCases) errors.push('EXCEPTIONAL_CASE_COUNT_MISMATCH');
  if (manifest.protectionPillars.length !== manifest.counts.protectionPillars) errors.push('PROTECTION_PILLAR_COUNT_MISMATCH');
  if (new Set(manifest.mainDomains.map((domain) => domain.id)).size !== manifest.counts.mainDomains) {
    errors.push('MAIN_DOMAIN_ID_COLLISION');
  }
  if (manifest.capabilities.length !== new Set(manifest.capabilities).size) errors.push('DUPLICATE_CAPABILITY_LABEL');
  return errors;
}
