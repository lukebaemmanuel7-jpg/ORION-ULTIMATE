import { describe, expect, it } from 'vitest';
import {
  OrionMainDomainRegistry,
  validateOrionMainDomainDefinition,
  type OrionMainDomainDefinition,
} from '../core/OrionMainDomainRegistry';

const SHA = 'a'.repeat(40);

function fiche(overrides: Partial<OrionMainDomainDefinition> = {}): OrionMainDomainDefinition {
  return {
    id: 'main-domain-slot-01',
    ordinal: 1,
    officialName: 'Domaine historique récupéré',
    familyId: 1,
    mission: 'Mission issue de la fiche officielle source.',
    objectives: ['Objectif documenté'],
    responsibilities: ['Responsabilité documentée'],
    capabilities: ['Capacité documentée'],
    allowedActions: [],
    forbiddenActions: ['Action explicitement interdite'],
    inputs: [],
    outputs: [],
    memoryAccess: [],
    tools: [],
    engines: [],
    dependencies: [],
    permissions: ['CORE_INTERNAL'],
    lifecycle: ['ON_DEMAND'],
    tests: ['main-domain-01.contract'],
    source: { path: 'docs/historical/main-domain-01.md', commitSha: SHA, blobSha: SHA },
    ...overrides,
  };
}

describe('OrionMainDomainRegistry — récupération stricte des 32 fiches', () => {
  it('starts with 32 unresolved slots and no invented definitions', () => {
    const registry = new OrionMainDomainRegistry();
    expect(registry.list()).toEqual([]);
    expect(registry.getSnapshot()).toEqual({
      expectedCount: 32,
      specificationsRecovered: 0,
      specificationsMissing: 32,
      executableDomains: 0,
      validationStatus: 'NOT_VALIDATED',
    });
  });

  it('accepts a complete fiche only for a stable slot and with a source pointer', () => {
    const registry = new OrionMainDomainRegistry();
    expect(registry.register(fiche())).toEqual({ ok: true, errors: [] });
    expect(registry.get('main-domain-slot-01')?.officialName).toBe('Domaine historique récupéré');
    expect(registry.getSnapshot().specificationsRecovered).toBe(1);
    expect(registry.getSnapshot().executableDomains).toBe(0);
  });

  it('rejects missing mission, required sections, invalid family and invalid source pointers', () => {
    const errors = validateOrionMainDomainDefinition(fiche({
      mission: ' ',
      familyId: 99,
      objectives: [],
      source: { path: '../outside.md', commitSha: 'bad', blobSha: 'bad' },
    }));
    expect(errors).toContain('MISSION_REQUIRED');
    expect(errors).toContain('UNKNOWN_FUNCTIONAL_FAMILY');
    expect(errors).toContain('EMPTY_REQUIRED_ARRAY:objectives');
    expect(errors).toContain('INVALID_SOURCE_PATH');
    expect(errors).toContain('INVALID_SOURCE_COMMIT_SHA');
    expect(errors).toContain('INVALID_SOURCE_BLOB_SHA');
  });

  it('rejects slot/ordinal mismatches and duplicate official names', () => {
    const registry = new OrionMainDomainRegistry([fiche()]);
    expect(registry.register(fiche({
      id: 'main-domain-slot-02', ordinal: 1, officialName: 'Second domain',
    })).errors).toContain('MAIN_DOMAIN_ORDINAL_MISMATCH');
    expect(registry.register(fiche({
      id: 'main-domain-slot-02', ordinal: 2,
    })).errors).toContain('DUPLICATE_OFFICIAL_DOMAIN_NAME');
  });

  it('registers batches atomically when one fiche is invalid', () => {
    const registry = new OrionMainDomainRegistry();
    const result = registry.registerMany([
      fiche(),
      fiche({ id: 'main-domain-slot-02', ordinal: 2, mission: '' }),
    ]);
    expect(result.ok).toBe(false);
    expect(registry.list()).toEqual([]);
  });

  it('returns defensive copies so callers cannot mutate stored fiches', () => {
    const registry = new OrionMainDomainRegistry([fiche()]);
    registry.get('main-domain-slot-01')?.objectives.push('Mutation externe');
    expect(registry.get('main-domain-slot-01')?.objectives).toEqual(['Objectif documenté']);
  });
});
