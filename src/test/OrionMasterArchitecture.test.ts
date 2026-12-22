import { describe, expect, it } from 'vitest';
import { OrionSpecializedDomainEngine } from '../core/OrionSpecializedDomains';
import { OrionTransversalGroupsManager } from '../core/OrionTransversalGroups';
import {
  buildOrionArchitectureManifest,
  ORION_COMPARATIVE_14_SUB_CAPABILITIES,
  ORION_MAIN_DOMAIN_SLOTS,
  ORION_OFFICIAL_50_CAPABILITIES,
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
    expect(ORION_OFFICIAL_50_CAPABILITIES[0]).toBe('Compréhension du langage naturel');
    expect(ORION_OFFICIAL_50_CAPABILITIES[49]).toBe('Amélioration d’une réponse à partir des corrections reçues');
    expect(new Set(ORION_OFFICIAL_50_CAPABILITIES).size).toBe(50);
  });

  it('keeps the separate 14-row comparison matrix intact', () => {
    expect(ORION_COMPARATIVE_14_SUB_CAPABILITIES).toHaveLength(14);
    expect(ORION_COMPARATIVE_14_SUB_CAPABILITIES.filter((item) => item.orionNative)).toHaveLength(3);
    expect(ORION_COMPARATIVE_14_SUB_CAPABILITIES.every((item) => item.chatgptReference)).toBe(true);
  });

  it('retains the complete scenario, exceptional-case and protection catalogs', () => {
    expect(ORION_FUNCTIONAL_SCENARIOS).toHaveLength(10);
    expect(ORION_EXCEPTIONAL_CASES).toHaveLength(12);
    expect(ORION_PROTECTION_PILLARS).toHaveLength(6);
  });

  it('creates 32 stable integration slots without inventing official domain definitions', () => {
    expect(ORION_MAIN_DOMAIN_SLOTS).toHaveLength(32);
    expect(ORION_MAIN_DOMAIN_SLOTS.map((slot) => slot.ordinal)).toEqual(
      Array.from({ length: 32 }, (_, index) => index + 1)
    );
    expect(ORION_MAIN_DOMAIN_SLOTS.every((slot) =>
      slot.officialName === null &&
      slot.familyId === null &&
      slot.mission === null &&
      slot.status === 'RESSOURCE_ABSENTE'
    )).toBe(true);
    expect(new Set(ORION_MAIN_DOMAIN_SLOTS.map((slot) => slot.id)).size).toBe(32);
  });
});
