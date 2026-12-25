import { OFFICIAL_FUNCTIONAL_FAMILIES } from './OrionArchitectureRegistry';
import { ORION_MAIN_DOMAIN_DEFINITIONS } from './OrionMainDomainCatalog';

export interface OrionMainDomainSourceReference {
  path: string;
  commitSha: string;
  blobSha: string;
}

export interface OrionMainDomainDefinition {
  id: string;
  ordinal: number;
  officialName: string;
  familyId: number;
  mission: string;
  objectives: readonly string[];
  responsibilities: readonly string[];
  capabilities: readonly string[];
  allowedActions: readonly string[];
  forbiddenActions: readonly string[];
  inputs: readonly string[];
  outputs: readonly string[];
  memoryAccess: readonly string[];
  tools: readonly string[];
  engines: readonly string[];
  dependencies: readonly string[];
  permissions: readonly string[];
  lifecycle: readonly string[];
  tests: readonly string[];
  source: OrionMainDomainSourceReference;
}

export interface OrionMainDomainRegistrySnapshot {
  expectedCount: 32;
  sourceScope: 'HISTORICAL_SOURCE_RECORDS_ONLY';
  catalogSpecificationsAvailable: number;
  specificationsRecovered: number;
  specificationsMissing: number;
  executableDomains: 0;
  validationStatus: 'NOT_VALIDATED';
}

export interface OrionMainDomainRegistrationResult {
  ok: boolean;
  errors: string[];
}

const REQUIRED_NON_EMPTY_ARRAYS = [
  'objectives', 'responsibilities', 'capabilities', 'permissions', 'tests',
] as const;
const ALL_ARRAY_FIELDS = [
  'objectives', 'responsibilities', 'capabilities', 'allowedActions',
  'forbiddenActions', 'inputs', 'outputs', 'memoryAccess', 'tools',
  'engines', 'dependencies', 'permissions', 'lifecycle', 'tests',
] as const;
const SHA1_HEX = /^[a-f0-9]{40}$/i;
const SAFE_REPOSITORY_PATH = /^(?!\/)(?!.*(?:^|\/)\.\.(?:\/|$))[a-zA-Z0-9._/-]+$/;

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function cloneDefinition(definition: OrionMainDomainDefinition): OrionMainDomainDefinition {
  return {
    ...definition,
    objectives: [...definition.objectives],
    responsibilities: [...definition.responsibilities],
    capabilities: [...definition.capabilities],
    allowedActions: [...definition.allowedActions],
    forbiddenActions: [...definition.forbiddenActions],
    inputs: [...definition.inputs],
    outputs: [...definition.outputs],
    memoryAccess: [...definition.memoryAccess],
    tools: [...definition.tools],
    engines: [...definition.engines],
    dependencies: [...definition.dependencies],
    permissions: [...definition.permissions],
    lifecycle: [...definition.lifecycle],
    tests: [...definition.tests],
    source: { ...definition.source },
  };
}

/** Syntax-checks a source pointer; it does not claim the referenced Git object was fetched. */
export function validateOrionMainDomainDefinition(
  value: unknown,
  existing: readonly OrionMainDomainDefinition[] = [],
): string[] {
  const errors: string[] = [];
  if (!isRecord(value)) return ['DEFINITION_NOT_AN_OBJECT'];

  const id = value.id;
  const ordinal = value.ordinal;
  const domain = Number.isInteger(ordinal)
    ? ORION_MAIN_DOMAIN_DEFINITIONS.find((candidate) => candidate.ordinal === ordinal)
    : undefined;
  const expectedSlotId = domain
    ? 'main-domain-slot-' + String(domain.ordinal).padStart(2, '0')
    : null;

  if (!domain) errors.push('UNKNOWN_MAIN_DOMAIN');
  if (!Number.isInteger(ordinal) || ordinal !== domain?.ordinal || id !== expectedSlotId) {
    errors.push('MAIN_DOMAIN_ORDINAL_MISMATCH');
  }
  if (typeof value.officialName !== 'string' || !value.officialName.trim()) errors.push('OFFICIAL_NAME_REQUIRED');
  if (!Number.isInteger(value.familyId) ||
      !OFFICIAL_FUNCTIONAL_FAMILIES.some((family) => family.id === value.familyId)) {
    errors.push('UNKNOWN_FUNCTIONAL_FAMILY');
  }
  if (typeof value.mission !== 'string' || !value.mission.trim()) errors.push('MISSION_REQUIRED');

  for (const field of ALL_ARRAY_FIELDS) {
    const candidate = value[field];
    if (!Array.isArray(candidate) || candidate.some((item) => typeof item !== 'string' || !item.trim())) {
      errors.push(`INVALID_ARRAY_FIELD:${field}`);
      continue;
    }
    if (REQUIRED_NON_EMPTY_ARRAYS.includes(field as (typeof REQUIRED_NON_EMPTY_ARRAYS)[number]) &&
        candidate.length === 0) errors.push(`EMPTY_REQUIRED_ARRAY:${field}`);
  }

  const source = value.source;
  if (!isRecord(source)) {
    errors.push('SOURCE_REFERENCE_REQUIRED');
  } else {
    if (typeof source.path !== 'string' || !SAFE_REPOSITORY_PATH.test(source.path) ||
        source.path.includes('//')) errors.push('INVALID_SOURCE_PATH');
    if (typeof source.commitSha !== 'string' || !SHA1_HEX.test(source.commitSha)) {
      errors.push('INVALID_SOURCE_COMMIT_SHA');
    }
    if (typeof source.blobSha !== 'string' || !SHA1_HEX.test(source.blobSha)) {
      errors.push('INVALID_SOURCE_BLOB_SHA');
    }
  }

  const normalizedOfficialName = typeof value.officialName === 'string'
    ? value.officialName.trim().toLocaleLowerCase()
    : '';
  if (normalizedOfficialName &&
      existing.some((item) => item.officialName.trim().toLocaleLowerCase() === normalizedOfficialName)) {
    errors.push('DUPLICATE_OFFICIAL_DOMAIN_NAME');
  }
  if (typeof id === 'string' && existing.some((item) => item.id === id)) {
    errors.push('DUPLICATE_MAIN_DOMAIN_SLOT');
  }
  return errors;
}

export class OrionMainDomainRegistry {
  private readonly definitions = new Map<string, OrionMainDomainDefinition>();

  constructor(initialDefinitions: readonly OrionMainDomainDefinition[] = []) {
    const result = this.registerMany(initialDefinitions);
    if (!result.ok) throw new Error(`Invalid initial main-domain definitions: ${result.errors.join(', ')}`);
  }

  register(definition: OrionMainDomainDefinition): OrionMainDomainRegistrationResult {
    return this.registerMany([definition]);
  }

  /** Atomic batch registration: an invalid fiche leaves the registry unchanged. */
  registerMany(definitions: readonly OrionMainDomainDefinition[]): OrionMainDomainRegistrationResult {
    const candidate = Array.from(this.definitions.values());
    const errors: string[] = [];
    for (const definition of definitions) {
      const definitionErrors = validateOrionMainDomainDefinition(definition, candidate);
      errors.push(...definitionErrors);
      if (definitionErrors.length === 0) candidate.push(definition);
    }
    if (errors.length > 0) return { ok: false, errors };
    for (const definition of definitions) this.definitions.set(definition.id, cloneDefinition(definition));
    return { ok: true, errors: [] };
  }

  get(id: string): OrionMainDomainDefinition | null {
    const definition = this.definitions.get(id);
    return definition ? cloneDefinition(definition) : null;
  }

  list(): OrionMainDomainDefinition[] {
    return Array.from(this.definitions.values(), cloneDefinition).sort((a, b) => a.ordinal - b.ordinal);
  }

  getSnapshot(): OrionMainDomainRegistrySnapshot {
    const specificationsRecovered = this.definitions.size;
    return {
      expectedCount: 32,
      sourceScope: 'HISTORICAL_SOURCE_RECORDS_ONLY',
      catalogSpecificationsAvailable: ORION_MAIN_DOMAIN_DEFINITIONS.length,
      specificationsRecovered,
      specificationsMissing: 32 - specificationsRecovered,
      executableDomains: 0,
      validationStatus: 'NOT_VALIDATED',
    };
  }
}
