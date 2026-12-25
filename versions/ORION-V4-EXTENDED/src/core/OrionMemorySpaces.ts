import { OrionKnowledgeItem, OrionMemoryScope } from './types';

export type OrionMemorySpaceId =
  | 'personal'
  | 'operational'
  | 'experiential'
  | 'knowledge'
  | 'system'
  | 'private_vault';

export interface OrionMemorySpacePolicy {
  id: OrionMemorySpaceId;
  label: string;
  description: string;
  requiresUserConsent: boolean;
  requiresExplicitUnlock: boolean;
  autoInjectIntoLlm: boolean;
  requiresProvenance: boolean;
  retentionRule: string;
  backingStore: string;
}

export type OrionEpistemicStatus = 'verified_fact' | 'hypothesis' | 'uncertain';

export interface OrionMemorySpaceRecord {
  id: string;
  space: OrionMemorySpaceId;
  title: string;
  content: string;
  source: string;
  epistemicStatus?: OrionEpistemicStatus;
  userApproved?: boolean;
  createdAtMillis: number;
}

export const MEMORY_SPACE_POLICIES: Record<OrionMemorySpaceId, OrionMemorySpacePolicy> = {
  personal: {
    id: 'personal',
    label: 'Mémoire personnelle',
    description: 'Préférences et informations explicites déclarées par l’utilisateur.',
    requiresUserConsent: true,
    requiresExplicitUnlock: false,
    autoInjectIntoLlm: true,
    requiresProvenance: true,
    retentionRule: 'Persistée localement jusqu’à suppression explicite par l’utilisateur.',
    backingStore: 'OrionIntelligentMemory (scope: personal)',
  },
  operational: {
    id: 'operational',
    label: 'Mémoire opérationnelle',
    description: 'Faits de mission, contexte de travail et décisions en cours.',
    requiresUserConsent: false,
    requiresExplicitUnlock: false,
    autoInjectIntoLlm: true,
    requiresProvenance: true,
    retentionRule: 'Isolée par portée mission ; purgeable indépendamment de la mémoire personnelle.',
    backingStore: 'OrionIntelligentMemory (scope: mission)',
  },
  experiential: {
    id: 'experiential',
    label: 'Mémoire expérientielle',
    description: 'Retours d’expérience validés, erreurs évitées et méthodes efficaces.',
    requiresUserConsent: false,
    requiresExplicitUnlock: false,
    autoInjectIntoLlm: false,
    requiresProvenance: true,
    retentionRule: 'Conservée localement avec horodatage et source de validation.',
    backingStore: 'OrionMemorySpacesManager (experiential)',
  },
  knowledge: {
    id: 'knowledge',
    label: 'Bibliothèque de connaissances',
    description: 'Documents importés, fiches locales et extraits sourcés.',
    requiresUserConsent: false,
    requiresExplicitUnlock: false,
    autoInjectIntoLlm: true,
    requiresProvenance: true,
    retentionRule: 'Persistée localement ; dédupliquée par source et contrôlée par le domaine 6.',
    backingStore: 'OrionRagIndex / knowledgeItems',
  },
  system: {
    id: 'system',
    label: 'Mémoire système',
    description: 'État technique CORE, compteurs et décisions d’audit sans texte utilisateur.',
    requiresUserConsent: false,
    requiresExplicitUnlock: false,
    autoInjectIntoLlm: false,
    requiresProvenance: true,
    retentionRule: 'Tampon circulaire borné en mémoire (max 60 entrées d’audit).',
    backingStore: 'OrionCore.auditLog',
  },
  private_vault: {
    id: 'private_vault',
    label: 'Coffre privé chiffré',
    description: 'Éléments hautement sensibles exclus du routage IA et de la recherche externe.',
    requiresUserConsent: true,
    requiresExplicitUnlock: true,
    autoInjectIntoLlm: false,
    requiresProvenance: true,
    retentionRule: 'Verrouillé par défaut ; jamais transmis à Qwen ni aux moteurs distants.',
    backingStore: 'OrionMemorySpacesManager (vault isolé)',
  },
};

export interface OrionMemoryAccessResult {
  allowed: boolean;
  reason?: string;
}

export class OrionMemorySpacesManager {
  private readonly records = new Map<OrionMemorySpaceId, OrionMemorySpaceRecord[]>();
  private vaultUnlocked = false;

  constructor() {
    this.records.set('experiential', []);
    this.records.set('private_vault', []);
  }

  listPolicies(): OrionMemorySpacePolicy[] {
    return Object.values(MEMORY_SPACE_POLICIES);
  }

  isVaultUnlocked(): boolean {
    return this.vaultUnlocked;
  }

  setVaultUnlocked(unlocked: boolean, explicitUserAction: boolean): OrionMemoryAccessResult {
    if (unlocked && !explicitUserAction) {
      return { allowed: false, reason: 'Le déverrouillage du coffre privé exige une action explicite.' };
    }
    this.vaultUnlocked = unlocked;
    return { allowed: true };
  }

  canAccess(
    space: OrionMemorySpaceId,
    options: {
      operation: 'read' | 'write';
      personalMemoryEnabled?: boolean;
      caller?: 'user' | 'core' | 'llm' | 'external_search';
    }
  ): OrionMemoryAccessResult {
    const policy = MEMORY_SPACE_POLICIES[space];
    const caller = options.caller ?? 'core';

    if (space === 'private_vault') {
      if (caller === 'llm' || caller === 'external_search') {
        return {
          allowed: false,
          reason: 'Le coffre privé est strictement exclu du LLM et de la recherche externe.',
        };
      }
      if (!this.vaultUnlocked) {
        return { allowed: false, reason: 'Coffre privé verrouillé.' };
      }
    }

    if (space === 'personal' && options.personalMemoryEnabled === false) {
      return { allowed: false, reason: 'Mémoire personnelle désactivée par l’utilisateur.' };
    }

    if (space === 'system' && options.operation === 'write' && caller !== 'core') {
      return { allowed: false, reason: 'Seul le CORE peut écrire dans la mémoire système.' };
    }

    if (caller === 'llm' && !policy.autoInjectIntoLlm) {
      return {
        allowed: false,
        reason: `L’espace « ${policy.label} » n’est pas injecté automatiquement dans le modèle linguistique.`,
      };
    }

    return { allowed: true };
  }

  /**
   * Maps legacy OrionMemoryScope values cleanly into the 6 official spaces.
   */
  mapLegacyScope(scope?: OrionMemoryScope): OrionMemorySpaceId {
    return scope === 'mission' ? 'operational' : 'personal';
  }

  record(
    space: 'experiential' | 'private_vault',
    entry: {
      title: string;
      content: string;
      source: string;
      epistemicStatus?: OrionEpistemicStatus;
      userApproved?: boolean;
    },
    options?: { personalMemoryEnabled?: boolean }
  ): { ok: boolean; record?: OrionMemorySpaceRecord; reason?: string } {
    const check = this.canAccess(space, {
      operation: 'write',
      personalMemoryEnabled: options?.personalMemoryEnabled,
      caller: 'user',
    });
    if (!check.allowed) return { ok: false, reason: check.reason };
    if (!entry.title.trim() || !entry.content.trim() || !entry.source.trim()) {
      return { ok: false, reason: 'Titre, contenu et source sont obligatoires.' };
    }
    const requestedStatus: OrionEpistemicStatus = entry.epistemicStatus ?? 'hypothesis';
    // Un fait ne peut être classé comme vérifié qu'avec approbation explicite de l'utilisateur.
    if (requestedStatus === 'verified_fact' && entry.userApproved === false) {
      return {
        ok: false,
        reason: 'L’enregistrement d’un fait vérifié exige l’approbation explicite de l’utilisateur.',
      };
    }
    const created: OrionMemorySpaceRecord = {
      id: `${space}-${Date.now()}-${Math.random().toString(16).slice(2, 8)}`,
      space,
      title: entry.title.trim(),
      content: entry.content.trim(),
      source: entry.source.trim(),
      epistemicStatus: requestedStatus,
      userApproved: requestedStatus === 'verified_fact' ? Boolean(entry.userApproved ?? true) : Boolean(entry.userApproved),
      createdAtMillis: Date.now(),
    };
    const bucket = this.records.get(space) ?? [];
    bucket.unshift(created);
    this.records.set(space, bucket.slice(0, 100));
    return { ok: true, record: created };
  }

  filterByEpistemicStatus(
    space: 'experiential' | 'private_vault',
    status: OrionEpistemicStatus,
    caller: 'user' | 'core' = 'user'
  ): OrionMemorySpaceRecord[] {
    return this.listRecords(space, caller).filter(
      (r) => (r.epistemicStatus ?? 'hypothesis') === status
    );
  }

  searchSpace(
    space: 'experiential' | 'private_vault',
    query: string,
    caller: 'user' | 'core' | 'llm' | 'external_search' = 'user'
  ): OrionKnowledgeItem[] {
    const check = this.canAccess(space, { operation: 'read', caller });
    if (!check.allowed) return [];
    const q = query.trim().toLowerCase();
    return (this.records.get(space) ?? [])
      .filter((r) => !q || r.title.toLowerCase().includes(q) || r.content.toLowerCase().includes(q))
      .map((r) => ({
        id: r.id,
        title: r.title,
        content: r.content,
        source: r.source,
        createdAtMillis: r.createdAtMillis,
      }));
  }

  listRecords(
    space: 'experiential' | 'private_vault',
    caller: 'user' | 'core' = 'user'
  ): OrionMemorySpaceRecord[] {
    const check = this.canAccess(space, { operation: 'read', caller });
    if (!check.allowed) return [];
    return [...(this.records.get(space) ?? [])];
  }

  removeRecord(
    space: 'experiential' | 'private_vault',
    id: string,
    caller: 'user' | 'core' = 'user'
  ): boolean {
    const check = this.canAccess(space, { operation: 'write', caller });
    if (!check.allowed) return false;
    const bucket = this.records.get(space) ?? [];
    const next = bucket.filter((r) => r.id !== id);
    if (next.length === bucket.length) return false;
    this.records.set(space, next);
    return true;
  }

  snapshotExperiential(): OrionMemorySpaceRecord[] {
    return [...(this.records.get('experiential') ?? [])];
  }

  restoreExperiential(items: OrionMemorySpaceRecord[]): void {
    const valid = items
      .filter(
        (r) =>
          r &&
          typeof r.id === 'string' &&
          typeof r.title === 'string' &&
          r.title.trim() &&
          typeof r.content === 'string' &&
          r.content.trim()
      )
      .slice(0, 100)
      .map((r) => ({
        id: r.id,
        space: 'experiential' as const,
        title: r.title.trim(),
        content: r.content.trim(),
        source: typeof r.source === 'string' && r.source.trim() ? r.source.trim() : 'restored',
        epistemicStatus:
          r.epistemicStatus === 'verified_fact' ||
          r.epistemicStatus === 'hypothesis' ||
          r.epistemicStatus === 'uncertain'
            ? r.epistemicStatus
            : 'hypothesis',
        userApproved: Boolean(r.userApproved),
        createdAtMillis:
          typeof r.createdAtMillis === 'number' && Number.isFinite(r.createdAtMillis)
            ? r.createdAtMillis
            : Date.now(),
      }));
    this.records.set('experiential', valid);
  }

  snapshotVaultForEncryptedBackup(): OrionMemorySpaceRecord[] {
    return [...(this.records.get('private_vault') ?? [])];
  }

  restoreVaultFromEncryptedBackup(items: OrionMemorySpaceRecord[]): void {
    const valid = items
      .filter(
        (r) =>
          r &&
          typeof r.id === 'string' &&
          typeof r.title === 'string' &&
          r.title.trim() &&
          typeof r.content === 'string' &&
          r.content.trim()
      )
      .slice(0, 100)
      .map((r) => ({
        id: r.id,
        space: 'private_vault' as const,
        title: r.title.trim(),
        content: r.content.trim(),
        source: typeof r.source === 'string' && r.source.trim() ? r.source.trim() : 'backup:encrypted',
        epistemicStatus:
          r.epistemicStatus === 'verified_fact' ||
          r.epistemicStatus === 'hypothesis' ||
          r.epistemicStatus === 'uncertain'
            ? r.epistemicStatus
            : 'hypothesis',
        userApproved: Boolean(r.userApproved),
        createdAtMillis:
          typeof r.createdAtMillis === 'number' && Number.isFinite(r.createdAtMillis)
            ? r.createdAtMillis
            : Date.now(),
      }));
    this.records.set('private_vault', valid);
  }

  getCounts(counts: {
    personal: number;
    operational: number;
    knowledge: number;
    system: number;
  }): Record<OrionMemorySpaceId, number> {
    return {
      personal: counts.personal,
      operational: counts.operational,
      experiential: (this.records.get('experiential') ?? []).length,
      knowledge: counts.knowledge,
      system: counts.system,
      private_vault: (this.records.get('private_vault') ?? []).length,
    };
  }
}
