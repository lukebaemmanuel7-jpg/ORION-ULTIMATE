import { describe, expect, it } from 'vitest';
import {
  ACTION_RISK_POLICIES,
  DATA_SENSITIVITY_RULES,
  EXTERNAL_RESOURCE_SLOTS,
  FIFTY_CAPABILITIES_SECTIONS,
  OFFICIAL_14_SUB_CAPABILITIES,
  OFFICIAL_FUNCTIONAL_FAMILIES,
  OFFICIAL_FUNCTIONAL_GROUPINGS,
  OFFICIAL_HISTORICAL_GAP_SHEETS,
  OFFICIAL_INTERNAL_ROLES,
  OrionLifecycleManager,
  evaluateActionAuthorization,
  verifyConnectionRegistry,
} from '../core/OrionArchitectureRegistry';
import { OrionMemorySpacesManager } from '../core/OrionMemorySpaces';
import { ORION_COMPARATIVE_14_SUB_CAPABILITIES } from '../core/OrionMasterArchitecture';

describe('OrionArchitectureRegistry — Référentiel central vérifiable', () => {
  it('enregistre les 8 familles, 11 regroupements, 11 rôles (sans transfert d’autorité CORE) et 14 sous-capacités', () => {
    expect(OFFICIAL_FUNCTIONAL_FAMILIES).toHaveLength(8);
    expect(OFFICIAL_FUNCTIONAL_GROUPINGS).toHaveLength(11);
    expect(OFFICIAL_INTERNAL_ROLES).toHaveLength(11);
    expect(OFFICIAL_INTERNAL_ROLES.every((r) => r.delegationNeverTransfersCoreAuthority)).toBe(true);
    expect(OFFICIAL_14_SUB_CAPABILITIES).toHaveLength(14);
    expect(OFFICIAL_14_SUB_CAPABILITIES.map((item) => item.label)).toEqual(
      ORION_COMPARATIVE_14_SUB_CAPABILITIES.map((item) => item.label)
    );
    expect(OFFICIAL_14_SUB_CAPABILITIES.map((item) => item.label)).toEqual([
      'Compréhension du langage naturel',
      'Compréhension contextuelle',
      'Reconnaissance des intentions et formulations',
      'Gestion des conversations longues',
      'Raisonnement et résolution de problèmes',
      'Analyse des situations complexes',
      'Comparaison de plusieurs solutions',
      'Argumentation et explication',
      'Détection des contradictions',
      'Autocorrection',
      'Réflexion adaptative',
      'Questions de clarification',
      'Initiatives et suggestions pertinentes',
      'Gestion de demandes multiples',
    ]);
    expect(FIFTY_CAPABILITIES_SECTIONS.reduce((sum, s) => sum + s.count, 0)).toBe(50);
  });

  it('distingue le catalogue de conception V1 des sources historiques originales', () => {
    const historical = OFFICIAL_HISTORICAL_GAP_SHEETS.find(
      (sheet) => sheet.id === 'gap-historical-32-domain-sources'
    );
    expect(historical).toBeDefined();
    expect(historical?.fabricatedContent).toBe(false);
    expect(historical?.reason).toContain('catalogue de conception V1');
  });

  it('applique les 8 niveaux de risque d’action et les 6 niveaux de sensibilité des données', () => {
    expect(Object.keys(ACTION_RISK_POLICIES)).toHaveLength(8);
    expect(Object.keys(DATA_SENSITIVITY_RULES)).toHaveLength(6);
    expect(evaluateActionAuthorization('consultation', {}).allowed).toBe(true);
    expect(evaluateActionAuthorization('acces_donnees_privees', {}).allowed).toBe(false);
    expect(evaluateActionAuthorization('acces_donnees_privees', { explicitConsent: true }).allowed).toBe(true);
    expect(
      evaluateActionAuthorization('action_sensible_irreversible', { explicitConsent: true }).allowed
    ).toBe(false);
    expect(
      evaluateActionAuthorization('action_sensible_irreversible', {
        explicitConsent: true,
        confirmed: true,
      }).allowed
    ).toBe(true);
    expect(DATA_SENSITIVITY_RULES.privee_protegee.encryptAtRest).toBe(true);
    expect(DATA_SENSITIVITY_RULES.privee_protegee.allowLlmAutoInject).toBe(false);
  });

  it('gère les 14 états officiels du cycle de vie et bloque les transitions invalides', () => {
    const lm = new OrionLifecycleManager();
    lm.register('qwen', 'Qwen Local', 'adapter', 'NON_INSTALLE');
    expect(lm.transition('qwen', 'ACTIF').ok).toBe(false);
    expect(lm.transition('qwen', 'INSTALLE').ok).toBe(true);
    expect(lm.transition('qwen', 'CONFIGURE').ok).toBe(true);
    expect(lm.transition('qwen', 'PRET').ok).toBe(true);
    expect(lm.transition('qwen', 'ACTIF').ok).toBe(true);
    expect(lm.transition('qwen', 'EN_ERREUR', 'OOM').ok).toBe(true);
    expect(lm.get('qwen')?.lastError).toBe('OOM');
    expect(lm.transition('qwen', 'EN_RECUPERATION').ok).toBe(true);
    expect(lm.transition('qwen', 'PRET').ok).toBe(true);
  });

  it('vérifie les 12 relations exactes du brouillon avec leurs contrats et états honnêtes', () => {
    const offline = verifyConnectionRegistry({
      bridgeReachable: false,
      modelReachable: false,
      externalSearchEnabled: false,
      personalMemoryEnabled: true,
      hasDomains: true,
      hasGroups: true,
      hasMemorySpaces: true,
      hasBackupSupport: true,
    });
    expect(offline).toHaveLength(12);
    expect(offline.map((connection) => connection.id)).toEqual([
      'core-to-families',
      'core-to-domains',
      'core-to-groups',
      'domains-to-groups',
      'domains-to-domains',
      'domains-to-tools',
      'domains-to-engines',
      'engines-to-adapters',
      'memory-to-core',
      'ui-to-core',
      'security-to-operations',
      'resource-guard-to-components',
    ]);
    expect(offline.find((c) => c.id === 'engines-to-adapters')?.status).toBe('PREPAREE');
    expect(offline.find((c) => c.id === 'core-to-domains')?.status).toBe('DEGRADE');
    expect(offline.find((c) => c.id === 'domains-to-tools')?.status).toBe('BLOQUE');
    expect(offline.find((c) => c.id === 'domains-to-domains')?.status).toBe('DEGRADE');
    expect(offline.find((c) => c.id === 'core-to-groups')?.status).toBe('OK');
    expect(offline.every((c) => c.interface && c.protocol && c.dataSchema && c.testId && c.errorPolicy)).toBe(true);
    expect(offline.every((c) => Array.isArray(c.permissions) && Array.isArray(c.dependencies))).toBe(true);
    expect(offline.every((c) => c.validationStatus === 'PENDING')).toBe(true);

    const online = verifyConnectionRegistry({
      bridgeReachable: true,
      modelReachable: true,
      externalSearchEnabled: true,
      personalMemoryEnabled: true,
      hasDomains: true,
      hasGroups: true,
      hasMemorySpaces: true,
      hasBackupSupport: true,
    });
    expect(online.find((c) => c.id === 'engines-to-adapters')?.status).toBe('OK');
    expect(online.find((c) => c.id === 'domains-to-engines')?.status).toBe('OK');
    expect(EXTERNAL_RESOURCE_SLOTS.some((s) => s.id === 'qwen2.5-1.5b-q4km')).toBe(true);
  });

  it('documente honnêtement les fiches de lacune historiques sans contenu inventé', () => {
    expect(OFFICIAL_HISTORICAL_GAP_SHEETS.length).toBeGreaterThanOrEqual(3);
    expect(OFFICIAL_HISTORICAL_GAP_SHEETS.every((g) => g.fabricatedContent === false)).toBe(true);
    expect(OFFICIAL_HISTORICAL_GAP_SHEETS.some((g) => g.id === 'gap-brouillon-maitre')).toBe(false);
    expect(OFFICIAL_HISTORICAL_GAP_SHEETS.some((g) => g.id === 'gap-commit-9472e02')).toBe(false);
    expect(OFFICIAL_HISTORICAL_GAP_SHEETS.some((g) => g.id === 'gap-commit-6101639')).toBe(false);
    expect(OFFICIAL_HISTORICAL_GAP_SHEETS.some((g) => g.id === 'gap-historical-32-domain-sources')).toBe(true);
  });

  it('distingue faits vérifiés, hypothèses et informations incertaines dans la mémoire expérientielle', () => {
    const spaces = new OrionMemorySpacesManager();
    const denied = spaces.record('experiential', {
      title: 'Test non approuvé',
      content: 'Affirmation non validée',
      source: 'test',
      epistemicStatus: 'verified_fact',
      userApproved: false,
    });
    expect(denied.ok).toBe(false);

    const missingApproval = spaces.record('experiential', {
      title: 'Fait sans approbation',
      content: 'Ne doit pas être classé comme vérifié.',
      source: 'test',
      epistemicStatus: 'verified_fact',
    });
    expect(missingApproval.ok).toBe(false);

    const verified = spaces.record('experiential', {
      title: 'Règle validée',
      content: 'Vérifier SHA-256 avant indexation ZIM.',
      source: 'user:validation',
      epistemicStatus: 'verified_fact',
      userApproved: true,
    });
    const hyp = spaces.record('experiential', {
      title: 'Piste',
      content: 'Qwen 0.5B pourrait suffire hors ligne.',
      source: 'observation',
    });
    const unc = spaces.record('experiential', {
      title: 'Donnée incertaine',
      content: 'Autonomie exacte batterie Infinix non mesurée.',
      source: 'estimation',
      epistemicStatus: 'uncertain',
    });

    expect(verified.ok && hyp.ok && unc.ok).toBe(true);
    expect(spaces.filterByEpistemicStatus('experiential', 'verified_fact')).toHaveLength(1);
    expect(spaces.filterByEpistemicStatus('experiential', 'hypothesis')).toHaveLength(1);
    expect(spaces.filterByEpistemicStatus('experiential', 'uncertain')).toHaveLength(1);

    const snapshot = spaces.snapshotExperiential();
    const restored = new OrionMemorySpacesManager();
    restored.restoreExperiential(snapshot);
    expect(restored.filterByEpistemicStatus('experiential', 'verified_fact')).toHaveLength(1);
    expect(restored.filterByEpistemicStatus('experiential', 'uncertain')).toHaveLength(1);
  });
});
