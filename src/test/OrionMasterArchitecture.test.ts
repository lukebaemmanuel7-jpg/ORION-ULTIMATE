import { describe, expect, it } from 'vitest';
import { OrionSpecializedDomainEngine } from '../core/OrionSpecializedDomains';
import { OrionTransversalGroupsManager } from '../core/OrionTransversalGroups';
import {
  ORION_ROLE_CONTRACTS,
  ORION_FAMILY_CONTRACTS,
  ORION_FUNCTIONAL_GROUPING_CONTRACTS,
  ORION_DATA_ENTITY_CATALOG,
  ORION_FAMILY_SUBDOMAIN_INDEX,
  ORION_ARCHITECTURE_GOVERNANCE_CONTRACTS,
  ORION_SCENARIO_CONTRACTS,
  ORION_EXCEPTIONAL_CASE_POLICIES,
  resolveOrionExceptionalCase,
  validateOrionArchitectureContracts,
  evaluateOrionDataAccess,
} from '../core/OrionArchitectureContracts';
import {
  buildOrionArchitectureManifest,
  ORION_COMPARATIVE_14_SUB_CAPABILITIES,
  ORION_MAIN_DOMAIN_DEFINITIONS,
  ORION_MAIN_DOMAIN_CATALOG_SUMMARY,
  ORION_OFFICIAL_50_CAPABILITIES,
  ORION_CAPABILITY_CONTRACTS,
  ORION_PHASE2_COMPARISON_CONTRACTS,
  ORION_EXCEPTIONAL_CASES,
  ORION_FUNCTIONAL_SCENARIOS,
  ORION_PROTECTION_PILLARS,
  validateOrionArchitectureManifest,
} from '../core/OrionMasterArchitecture';

describe('ORION master architecture manifest', () => {
  it('reconciles all declared architecture counts with executable registries', () => {
    const manifest = buildOrionArchitectureManifest(
      new OrionSpecializedDomainEngine().listDomains(),
      new OrionTransversalGroupsManager().listGroups()
    );

    expect(manifest.counts).toEqual({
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
    });
    expect(manifest.lifecycleStates).toHaveLength(14);
    expect(validateOrionArchitectureManifest(manifest)).toEqual([]);
  });

  it('retains all 50 exact capability requirements from the recovered source', () => {
    expect(ORION_OFFICIAL_50_CAPABILITIES).toHaveLength(50);
    expect(ORION_CAPABILITY_CONTRACTS).toHaveLength(50);
    expect(ORION_CAPABILITY_CONTRACTS.every((contract, index) =>
      contract.id === index + 1 &&
      contract.label === ORION_OFFICIAL_50_CAPABILITIES[index] &&
      contract.inputContract.length > 0 &&
      contract.outputContract.length > 0 &&
      contract.acceptanceCriteria.length > 0 &&
      contract.executionStatus === 'NOT_VERIFIED'
    )).toBe(true);
    expect(ORION_OFFICIAL_50_CAPABILITIES[0]).toBe('Compréhension du langage naturel');
    expect(ORION_OFFICIAL_50_CAPABILITIES[49]).toBe('Amélioration d’une réponse à partir des corrections reçues');
    expect(new Set(ORION_OFFICIAL_50_CAPABILITIES).size).toBe(50);
  });

  it('keeps the separate 14-row comparison matrix intact', () => {
    expect(ORION_COMPARATIVE_14_SUB_CAPABILITIES).toHaveLength(14);
    expect(ORION_PHASE2_COMPARISON_CONTRACTS).toHaveLength(14);
    expect(ORION_PHASE2_COMPARISON_CONTRACTS.every((contract) =>
      contract.independentCapability === false &&
      contract.relationship === 'COMPARATIVE_MATRIX_FOR_PHASE1_CAPABILITIES'
    )).toBe(true);
    expect(ORION_COMPARATIVE_14_SUB_CAPABILITIES.filter((item) => item.orionNative)).toHaveLength(3);
    expect(ORION_COMPARATIVE_14_SUB_CAPABILITIES.every((item) => item.chatgptReference)).toBe(true);
  });

  it('retains the complete scenario, exceptional-case and protection catalogs', () => {
    expect(ORION_FUNCTIONAL_SCENARIOS).toHaveLength(10);
    expect(ORION_EXCEPTIONAL_CASES).toHaveLength(12);
    expect(ORION_PROTECTION_PILLARS).toHaveLength(6);
  });

  it('defines complete contracts for all internal roles and data entities', () => {
    const validation = validateOrionArchitectureContracts();
    expect(validation.valid).toBe(true);
    expect(validation.errors).toEqual([]);
    expect(ORION_ROLE_CONTRACTS).toHaveLength(11);
    expect(ORION_FAMILY_CONTRACTS).toHaveLength(8);
    expect(ORION_FAMILY_CONTRACTS.every((family) => family.domainIds.length === 4)).toBe(true);
    expect(ORION_FUNCTIONAL_GROUPING_CONTRACTS).toHaveLength(11);
    expect(ORION_FUNCTIONAL_GROUPING_CONTRACTS.every((grouping) =>
      grouping.responsibilities.length > 0 && grouping.constraints.length > 0
    )).toBe(true);
    expect(ORION_DATA_ENTITY_CATALOG).toHaveLength(35);
    expect(ORION_FAMILY_SUBDOMAIN_INDEX).toHaveLength(32);
    expect(ORION_ARCHITECTURE_GOVERNANCE_CONTRACTS).toHaveLength(12);
    expect(ORION_SCENARIO_CONTRACTS).toHaveLength(10);
    expect(ORION_EXCEPTIONAL_CASE_POLICIES).toHaveLength(12);
    expect(ORION_ROLE_CONTRACTS.find((role) => role.id === 'core')?.mayDelegate).toBe(true);
    expect(ORION_ROLE_CONTRACTS.filter((role) => role.id !== 'core')
      .every((role) => !role.authority.includes('Autorité centrale unique'))).toBe(true);
  });

  it('enforces private and sensitive data boundaries', () => {
    expect(evaluateOrionDataAccess('memory', 'privee_protegee', {
      callerRole: 'engine', purpose: 'llm', unlockedPrivateVault: true, explicitConsent: true,
    }).allowed).toBe(false);
    expect(evaluateOrionDataAccess('permission', 'confidentielle', {
      callerRole: 'specialist_agent', purpose: 'read',
    }).allowed).toBe(false);
    expect(evaluateOrionDataAccess('memory', 'personnelle', {
      callerRole: 'core', purpose: 'llm', personalMemoryEnabled: false, explicitConsent: true,
    }).allowed).toBe(false);
    expect(evaluateOrionDataAccess('document', 'interne', {
      callerRole: 'engine', purpose: 'llm', approvedExcerpt: false,
    }).allowed).toBe(false);
    expect(evaluateOrionDataAccess('connector', 'confidentielle', {
      callerRole: 'adapter', purpose: 'external_search', explicitConsent: true,
      externalSearchAuthorized: false,
    }).allowed).toBe(false);
    expect(evaluateOrionDataAccess('source', 'publique', {
      callerRole: 'engine', purpose: 'llm',
    }).allowed).toBe(true);
    expect(evaluateOrionDataAccess('diagnostic', 'interne', {
      callerRole: 'supervisor', purpose: 'write',
    }).allowed).toBe(false);
    expect(evaluateOrionDataAccess('user', 'personnelle', {
      callerRole: 'tool', purpose: 'read',
    }).allowed).toBe(false);
    expect(evaluateOrionDataAccess('diagnostic', 'interne', {
      callerRole: 'supervisor', purpose: 'read',
    }).allowed).toBe(true);
  });

  it('resolves all twelve exceptional cases to explicit safe recovery policies', () => {
    expect(ORION_EXCEPTIONAL_CASE_POLICIES.every((policy) =>
      policy.coreDecision.length > 0 &&
      policy.immediateActions.length > 0 &&
      policy.preserve.length > 0 &&
      policy.fallback.length > 0 &&
      policy.recoveryCondition.length > 0
    )).toBe(true);
    expect(resolveOrionExceptionalCase('qwen-unavailable')?.fallback)
      .toContain('Thoth');
    expect(resolveOrionExceptionalCase('permission-denied')?.requiresUserDecision).toBe(true);
    expect(resolveOrionExceptionalCase('simultaneous-incidents')?.immediateActions.length).toBeGreaterThan(0);
    expect(resolveOrionExceptionalCase('unknown' as never)).toBeNull();
  });

  it('keeps scenario contracts tied to the eight declared families', () => {
    expect(ORION_SCENARIO_CONTRACTS.every((scenario) =>
      scenario.familyIds.length > 0 &&
      scenario.familyIds.every((familyId) => familyId >= 1 && familyId <= 8) &&
      scenario.coreStages.length >= 3 &&
      scenario.implementationStatus === 'CONTRACT_DEFINED'
    )).toBe(true);
  });

  it('exposes 32 designed main-domain specifications without claiming execution', () => {
    expect(ORION_MAIN_DOMAIN_DEFINITIONS).toHaveLength(32);
    expect(ORION_MAIN_DOMAIN_DEFINITIONS.map((domain) => domain.ordinal)).toEqual(
      Array.from({ length: 32 }, (_, index) => index + 1)
    );
    expect(new Set(ORION_MAIN_DOMAIN_DEFINITIONS.map((domain) => domain.id)).size).toBe(32);
    expect(new Set(ORION_MAIN_DOMAIN_DEFINITIONS.map((domain) => domain.familyId))).toEqual(
      new Set([1, 2, 3, 4, 5, 6, 7, 8])
    );
    expect(ORION_MAIN_DOMAIN_DEFINITIONS.every((domain) =>
      domain.implementationStatus === 'SPECIFICATION_ONLY' &&
      domain.origin === 'DESIGNED_IN_THIS_CHANGE' &&
      domain.validationStatus === 'PENDING_USER_REVIEW'
    )).toBe(true);
    expect(ORION_MAIN_DOMAIN_CATALOG_SUMMARY.actualCount).toBe(32);
    expect(ORION_MAIN_DOMAIN_CATALOG_SUMMARY.historicalSourceClaimed).toBe(false);
  });
});
