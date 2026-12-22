import { describe, expect, it } from 'vitest';
import { OrionMainDomainRegistry, validateOrionMainDomainDefinition, verifyOrionMainDomainSourceContent, type OrionMainDomainDefinition } from '../core/OrionMainDomainRegistry';
import { OrionCore } from '../core/OrionCore';
import { OrionMasterAgent, createBuiltInSpecialists } from '../core/OrionMasterAgent';

const SHA1 = 'a'.repeat(40);
const SHA256 = 'b'.repeat(64);

function fiche(overrides: Partial<OrionMainDomainDefinition> = {}): OrionMainDomainDefinition {
  return {
    id: 'main-domain-slot-01',
    ordinal: 1,
    officialName: 'Fiche de test — ne constitue pas un domaine officiel',
    familyId: 1,
    mission: 'Mission de fixture réservée aux tests.',
    objectives: ['objectif de test'],
    responsibilities: ['responsabilité de test'],
    capabilities: ['capacité de test'],
    allowedActions: [],
    forbiddenActions: [],
    inputs: [],
    outputs: [],
    memoryAccess: [],
    tools: [],
    engines: [],
    dependencies: [],
    permissions: ['CORE_INTERNAL'],
    lifecycle: ['ON_DEMAND'],
    tests: ['fixture.contract'],
    source: {
      path: 'tests/fixtures/main-domain-slot-01.md',
      commitSha: SHA1,
      blobSha: SHA1,
      contentSha256: SHA256,
      integrityVerified: true,
      identityReviewed: true,
    },
    ...overrides,
  };
}

describe('OrionMainDomainRegistry — registre strict des 32 fiches officielles', () => {
  it('starts with 32 unresolved slots and no executable domains', () => {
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

  it('verifies source bytes against the supplied SHA-256 rather than trusting a filename', async () => {
    const digest = 'ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad';
    expect(await verifyOrionMainDomainSourceContent('abc', digest)).toBe(true);
    expect(await verifyOrionMainDomainSourceContent('abd', digest)).toBe(false);
    expect(await verifyOrionMainDomainSourceContent('abc', 'not-a-hash')).toBe(false);
  });

  it('accepts only a complete fiche with verified source integrity and reviewed identity', () => {
    const registry = new OrionMainDomainRegistry();
    expect(registry.register(fiche())).toEqual({ ok: true, errors: [] });
    expect(registry.getSnapshot().specificationsRecovered).toBe(1);
    expect(registry.getSnapshot().executableDomains).toBe(0);
  });

  it('registers a fiche only after exact source bytes and official identity are verified', async () => {
    const digest = 'ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad';
    const registry = new OrionMainDomainRegistry();
    const candidate = fiche({
      source: { ...fiche().source, contentSha256: digest, integrityVerified: false, identityReviewed: false },
    });
    expect(await registry.registerVerified(candidate, 'abc', false)).toEqual({
      ok: false, errors: ['OFFICIAL_IDENTITY_NOT_REVIEWED'],
    });
    expect(await registry.registerVerified(candidate, 'abd', true)).toEqual({
      ok: false, errors: ['SOURCE_INTEGRITY_NOT_VERIFIED'],
    });
    expect(await registry.registerVerified(candidate, 'abc', true)).toEqual({ ok: true, errors: [] });
    expect(registry.getSnapshot().specificationsRecovered).toBe(1);
    expect(registry.getSnapshot().executableDomains).toBe(0);
  });

  it('rejects absent content integrity or unreviewed official identity', () => {
    const errors = validateOrionMainDomainDefinition(fiche({
      source: { ...fiche().source, integrityVerified: false, identityReviewed: false },
    }));
    expect(errors).toContain('SOURCE_INTEGRITY_NOT_VERIFIED');
    expect(errors).toContain('OFFICIAL_IDENTITY_NOT_REVIEWED');
  });

  it('rejects missing mission, required sections, invalid family and unsafe source pointers', () => {
    const errors = validateOrionMainDomainDefinition(fiche({
      mission: ' ',
      familyId: 99,
      objectives: [],
      source: { ...fiche().source, path: '../outside.md', commitSha: 'bad', blobSha: 'bad' },
    }));
    expect(errors).toContain('MISSION_REQUIRED');
    expect(errors).toContain('UNKNOWN_FUNCTIONAL_FAMILY');
    expect(errors).toContain('EMPTY_REQUIRED_ARRAY:objectives');
    expect(errors).toContain('INVALID_SOURCE_PATH');
    expect(errors).toContain('INVALID_SOURCE_COMMIT_SHA');
    expect(errors).toContain('INVALID_SOURCE_BLOB_SHA');
  });

  it('rejects unknown slots and duplicate official names', () => {
    const registry = new OrionMainDomainRegistry([fiche()]);
    expect(registry.register(fiche({ id: 'unknown-slot', ordinal: 2, officialName: 'Autre fiche' })).errors)
      .toContain('UNKNOWN_MAIN_DOMAIN_SLOT');
    expect(registry.register(fiche({ id: 'main-domain-slot-02', ordinal: 2 })).errors)
      .toContain('DUPLICATE_OFFICIAL_DOMAIN_NAME');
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

  it('exposes all 32 stable slots and the 64 source-backed capabilities through CORE', () => {
    const modelGateway = { generate: async () => null };
    const searchProvider = { id: 'test-search', label: 'Test Search', search: async () => [] };
    const masterAgent = new OrionMasterAgent(createBuiltInSpecialists({
      modelGateway,
      searchMemory: () => [],
      searchProvider,
    }));
    const registry = new OrionMainDomainRegistry();
    const core = new OrionCore({
      modelGateway,
      searchMemory: () => [],
      searchLocalKnowledge: () => [],
      saveKnowledge: () => true,
      searchProvider,
      masterAgent,
      mainDomainRegistry: registry,
    });
    const overview = core.getArchitectureOverview();
    expect(overview.mainDomainSlots32).toHaveLength(32);
    expect(overview.mainDomainSlots32.every((slot) => slot.officialName === null && !slot.executable)).toBe(true);
    expect(overview.mainDomainDefinitionStatus.specificationsMissing).toBe(32);
    expect(overview.capabilityTraceability.summary).toEqual({
      phase1: 50, phase2: 14, total: 64, validationPending: 64,
    });
    expect(overview.scenarioCoverageSummary).toMatchObject({ scenarios: 10, exceptionIds: 12, totalMappedTestCases: 19, validationPending: 19 });
  });

  it('returns defensive copies so external callers cannot mutate stored fiches', () => {
    const registry = new OrionMainDomainRegistry([fiche()]);
    (registry.get('main-domain-slot-01')?.objectives as string[] | undefined)?.push('mutation');
    expect(registry.get('main-domain-slot-01')?.objectives).toEqual(['objectif de test']);
  });
});
