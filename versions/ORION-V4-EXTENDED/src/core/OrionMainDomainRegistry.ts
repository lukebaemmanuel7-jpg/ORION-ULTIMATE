import { OFFICIAL_FUNCTIONAL_FAMILIES } from './OrionArchitectureRegistry';

export interface OrionMainDomainSource {
  path: string;
  commitSha: string;
  blobSha: string;
  contentSha256: string;
  integrityVerified: boolean;
  identityReviewed: boolean;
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
  source: OrionMainDomainSource;
}

export interface OrionMainDomainRegistrySnapshot {
  expectedDomains: 32;
  registeredDomains: number;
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
const ARRAY_FIELDS = [
  'objectives', 'responsibilities', 'capabilities', 'allowedActions',
  'forbiddenActions', 'inputs', 'outputs', 'memoryAccess', 'tools',
  'engines', 'dependencies', 'permissions', 'lifecycle', 'tests',
] as const;
const SHA1 = /^[a-f0-9]{40}$/i;
const SHA256 = /^[a-f0-9]{64}$/i;
const SAFE_PATH = /^(?!\/)(?!.*(?:^|\/)\.\.(?:\/|$))[a-zA-Z0-9._/-]+$/;

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function cloneDefinition(value: OrionMainDomainDefinition): OrionMainDomainDefinition {
  const cloned = { ...value, source: { ...value.source } };
  for (const field of ARRAY_FIELDS) {
    (cloned as unknown as Record<string, unknown>)[field] = [...value[field]];
  }
  return cloned;
}

/** Computes the SHA-256 of the exact UTF-8 source text before a domain definition can be accepted. */
export async function verifyOrionMainDomainSourceContent(
  content: string,
  expectedSha256: string,
): Promise<boolean> {
  if (!SHA256.test(expectedSha256) || !globalThis.crypto?.subtle) return false;
  const bytes = new TextEncoder().encode(content);
  const digest = await globalThis.crypto.subtle.digest('SHA-256', bytes);
  const actual = Array.from(new Uint8Array(digest))
    .map((value) => value.toString(16).padStart(2, '0'))
    .join('');
  return actual === expectedSha256.toLowerCase();
}

/** Validates a complete domain definition without relying on synthetic placeholders. */
export function validateOrionMainDomainDefinition(
  value: unknown,
  existing: readonly OrionMainDomainDefinition[] = [],
): string[] {
  if (!isRecord(value)) return ['DEFINITION_NOT_AN_OBJECT'];
  const errors: string[] = [];
  const id = value.id;
  if (typeof id !== 'string' || !/^[a-zA-Z0-9][a-zA-Z0-9._-]{0,127}$/.test(id)) {
    errors.push('INVALID_MAIN_DOMAIN_ID');
  }
  if (!Number.isInteger(value.ordinal) || Number(value.ordinal) < 1 || Number(value.ordinal) > 32) {
    errors.push('MAIN_DOMAIN_ORDINAL_OUT_OF_RANGE');
  }
  if (Number.isInteger(value.ordinal) && existing.some((item) => item.ordinal === value.ordinal)) {
    errors.push('DUPLICATE_MAIN_DOMAIN_ORDINAL');
  }
  if (typeof value.officialName !== 'string' || !value.officialName.trim()) errors.push('OFFICIAL_NAME_REQUIRED');
  if (!Number.isInteger(value.familyId) ||
      !OFFICIAL_FUNCTIONAL_FAMILIES.some((family) => family.id === value.familyId)) {
    errors.push('UNKNOWN_FUNCTIONAL_FAMILY');
  }
  if (typeof value.mission !== 'string' || !value.mission.trim()) errors.push('MISSION_REQUIRED');

  for (const field of ARRAY_FIELDS) {
    const items = value[field];
    if (!Array.isArray(items) || items.some((item) => typeof item !== 'string' || !item.trim())) {
      errors.push(`INVALID_ARRAY_FIELD:${field}`);
      continue;
    }
    if (REQUIRED_NON_EMPTY_ARRAYS.includes(field as (typeof REQUIRED_NON_EMPTY_ARRAYS)[number]) && items.length === 0) {
      errors.push(`EMPTY_REQUIRED_ARRAY:${field}`);
    }
  }

  const source = value.source;
  if (!isRecord(source)) {
    errors.push('SOURCE_REFERENCE_REQUIRED');
  } else {
    if (typeof source.path !== 'string' || !SAFE_PATH.test(source.path) || source.path.includes('//')) {
      errors.push('INVALID_SOURCE_PATH');
    }
    if (typeof source.commitSha !== 'string' || !SHA1.test(source.commitSha)) errors.push('INVALID_SOURCE_COMMIT_SHA');
    if (typeof source.blobSha !== 'string' || !SHA1.test(source.blobSha)) errors.push('INVALID_SOURCE_BLOB_SHA');
    if (typeof source.contentSha256 !== 'string' || !SHA256.test(source.contentSha256)) errors.push('INVALID_CONTENT_SHA256');
    if (source.integrityVerified !== true) errors.push('SOURCE_INTEGRITY_NOT_VERIFIED');
    if (source.identityReviewed !== true) errors.push('OFFICIAL_IDENTITY_NOT_REVIEWED');
  }

  if (typeof value.officialName === 'string' && value.officialName.trim() &&
      existing.some((item) => item.officialName.trim().toLocaleLowerCase() === value.officialName.trim().toLocaleLowerCase())) {
    errors.push('DUPLICATE_OFFICIAL_DOMAIN_NAME');
  }
  if (typeof id === 'string' && existing.some((item) => item.id === id)) errors.push('DUPLICATE_MAIN_DOMAIN_ID');
  return errors;
}

export class OrionMainDomainRegistry {
  private readonly definitions = new Map<string, OrionMainDomainDefinition>();
  private readonly sourceVerifiedIds = new Set<string>();

  constructor(initial: readonly OrionMainDomainDefinition[] = []) {
    const result = this.registerMany(initial);
    if (!result.ok) throw new Error(`Invalid initial main-domain definitions: ${result.errors.join(', ')}`);
  }

  async registerVerified(
    definition: OrionMainDomainDefinition,
    sourceContent: string,
    identityReviewed: boolean,
  ): Promise<OrionMainDomainRegistrationResult> {
    if (identityReviewed !== true) return { ok: false, errors: ['OFFICIAL_IDENTITY_NOT_REVIEWED'] };
    const integrityVerified = await verifyOrionMainDomainSourceContent(
      sourceContent,
      definition.source.contentSha256,
    );
    if (!integrityVerified) return { ok: false, errors: ['SOURCE_INTEGRITY_NOT_VERIFIED'] };
    const result = this.register({
      ...definition,
      source: { ...definition.source, integrityVerified: true, identityReviewed: true },
    });
    if (result.ok) this.sourceVerifiedIds.add(definition.id);
    return result;
  }

  register(definition: OrionMainDomainDefinition): OrionMainDomainRegistrationResult {
    return this.registerMany([definition]);
  }

  /** True only when this process verified the exact source bytes with SHA-256. */
  isSourceVerified(id: string): boolean {
    return this.sourceVerifiedIds.has(id);
  }

  /** Atomic: one invalid domain definition rejects the whole batch without partial writes. */
  registerMany(definitions: readonly OrionMainDomainDefinition[]): OrionMainDomainRegistrationResult {
    const candidate = Array.from(this.definitions.values());
    const errors: string[] = [];
    for (const definition of definitions) {
      const found = validateOrionMainDomainDefinition(definition, candidate);
      errors.push(...found);
      if (found.length === 0) candidate.push(definition);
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
    const registeredDomains = this.definitions.size;
    return {
      expectedDomains: 32,
      registeredDomains,
      executableDomains: 0,
      validationStatus: 'NOT_VALIDATED',
    };
  }
}
