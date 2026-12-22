import { describe, expect, it } from 'vitest';
import {
  ACTION_RISK_POLICIES,
  DATA_SENSITIVITY_RULES,
  EXTERNAL_RESOURCE_SLOTS,
  FIFTY_CAPABILITIES_SECTIONS,
  MISSING_MAIN_DOMAINS_REPORT,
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

describe('OrionArchitectureRegistry — Référentiel central vérifiable', () => {
  it('enregistre les 8 familles, 11 regroupements, 11 rôles (sans transfert d’autorité CORE) et 14 sous-capacités', () => {
    expect(OFFICIAL_FUNCTIONAL_FAMILIES).toHaveLength(8);
    expect(OFFICIAL_FUNCTIONAL_GROUPINGS).toHaveLength(11);
    expect(OFFICIAL_INTERNAL_ROLES).toHaveLength(11);
    expect(OFFICIAL_INTERNAL_ROLES.every((r) => r.delegationNeverTransfersCoreAuthority)).toBe(true);
    expect(OFFICIAL_14_SUB_CAPABILITIES).toHaveLength(14);
    expect(OFFICIAL_14_SUB_CAPABILITIES.map((item) => item.label)).toEqual([
      "Compréhension du langage naturel",
      "Compréhension contextuelle",
      "Reconnaissance des intentions et formulations",
      "Gestion des conversations longues",
      "Raisonnement et résolution de problèmes",
      "Analyse des situations complexes",
      "Comparaison de plusieurs solutions",
      "Argumentation et explication",
      "Détection des contradictions",
      "Autocorrection",
      "Réflexion adaptative",
      "Questions de clarification",
      "Initiatives et suggestions pertinentes",
      "Gestion de demandes multiples"
    ]);
    expect(OFFICIAL_14_SUB_CAPABILITIES.every((item) => item.validationStatus === 'PENDING')).toBe(true);
    expect(FIFTY_CAPABILITIES_SECTIONS.reduce((sum, s) => sum + s.count, 0)).toBe(50);
    expect(FIFTY_CAPABILITIES_SECTIONS.every((section) => section.exactDraftAvailable)).toBe(true);
  });

  it('ne fabrique jamais les 32 domaines principaux manquants', () => {
    expect(MISSING_MAIN_DOMAINS_REPORT.expectedCount).toBe(32);
    expect(MISSING_MAIN_DOMAINS_REPORT.recoveredCount).toBe(0);
    expect(MISSING_MAIN_DOMAINS_REPORT.status).toBe('RESSOURCE_ABSENTE');
    expect(MISSING_MAIN_DOMAINS_REPORT.slots).toHaveLength(32);
    expect(MISSING_MAIN_DOMAINS_REPORT.slots.every((slot) => slot.officialName === null && !slot.executable)).toBe(true);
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

  it('trouve un chemin de transition autorisé entre états Qwen sans sauter les préconditions', () => {
    const lm = new OrionLifecycleManager();
    lm.register('qwen', 'Qwen Local', 'adapter', 'INDISPONIBLE');
    const active = lm.transitionTo('qwen', 'ACTIF');
    expect(active.ok).toBe(true);
    expect(active.path).toEqual(['DISPONIBLE', 'ACTIF']);
    const waiting = lm.transitionTo('qwen', 'EN_ATTENTE');
    expect(waiting.ok).toBe(true);
    expect(waiting.path).toEqual(['EN_ATTENTE']);
    const offline = lm.transitionTo('qwen', 'INDISPONIBLE');
    expect(offline.ok).toBe(true);
    expect(lm.get('qwen')?.state).toBe('INDISPONIBLE');
  });

  it('vérifie les 12 connexions architecturales et reflète l’absence honnête de Qwen/Kiwix/32 domaines', () => {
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
    expect(offline.every((connection) => connection.validationStatus === 'PENDING')).toBe(true);
    expect(offline.map((connection) => connection.id)).toEqual([
      'core-to-families',
      'core-to-specialized-domains',
      'core-to-main-domains',
      'core-to-transversal-groups',
      'core-to-thoth-engine',
      'core-to-qwen-adapter',
      'memory-to-core',
      'core-to-external-search',
      'ui-to-core',
      'security-to-operations',
      'core-to-kiwix',
      'diagnostics-to-components',
    ]);
    expect(offline.every((connection) =>
      Boolean(connection.origin && connection.destination && connection.protocol &&
        connection.owner && connection.fallback && connection.detail)
    )).toBe(true);
    expect(offline.find((connection) => connection.id === 'core-to-kiwix')?.protocol)
      .not.toContain('kiwix-serve');

    expect(offline.find((c) => c.id === 'core-to-qwen-adapter')?.status).toBe('ABSENT');
    expect(offline.find((c) => c.id === 'core-to-main-domains')?.status).toBe('ABSENT');
    expect(offline.find((c) => c.id === 'core-to-external-search')?.status).toBe('BLOQUE');
    expect(offline.find((c) => c.id === 'core-to-specialized-domains')?.status).toBe('OK');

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
    expect(online.find((c) => c.id === 'core-to-qwen-adapter')?.status).toBe('OK');
    expect(EXTERNAL_RESOURCE_SLOTS.some((s) => s.id === 'qwen2.5-1.5b-q4km')).toBe(true);
  });

  it('documente honnêtement les fiches de lacune historiques sans contenu inventé', () => {
    expect(OFFICIAL_HISTORICAL_GAP_SHEETS.length).toBeGreaterThanOrEqual(6);
    expect(OFFICIAL_HISTORICAL_GAP_SHEETS.every((g) => g.fabricatedContent === false)).toBe(true);
    expect(OFFICIAL_HISTORICAL_GAP_SHEETS.find((g) => g.id === 'gap-brouillon-maitre')?.status).toBe('SOURCE_RECUPEREE');
    expect(OFFICIAL_HISTORICAL_GAP_SHEETS.find((g) => g.id === 'gap-commit-9472e02')?.status).toBe('SOURCE_RECUPEREE');
    expect(OFFICIAL_HISTORICAL_GAP_SHEETS.find((g) => g.id === 'gap-commit-6101639')?.status).toBe('SOURCE_RECUPEREE');
    expect(OFFICIAL_HISTORICAL_GAP_SHEETS.some((g) => g.id === 'gap-32-main-domains')).toBe(true);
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
