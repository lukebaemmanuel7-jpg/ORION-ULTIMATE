export type OrionCompletenessStatus =
  | 'CONSTRUIT_ET_TESTE'
  | 'CONSTRUIT_NON_TESTE'
  | 'INTEGRE_ET_CONNECTE'
  | 'CONNEXION_PREPAREE'
  | 'RESSOURCE_ABSENTE'
  | 'PARTIELLEMENT_OPERATIONNEL'
  | 'NON_IMPLEMENTE'
  | 'TEST_PHYSIQUE_EN_ATTENTE';

// 14 official component lifecycle states (distinct from A/B/C transversal group classification)
export type OrionComponentLifecycleState =
  | 'NON_INSTALLE'
  | 'ABSENT'
  | 'DISPONIBLE'
  | 'INSTALLE'
  | 'CONFIGURE'
  | 'PRET'
  | 'ACTIF'
  | 'OCCUPE'
  | 'EN_ATTENTE'
  | 'SUSPENDU'
  | 'EN_ERREUR'
  | 'INDISPONIBLE'
  | 'EN_RECUPERATION'
  | 'ARRETE';

const ALLOWED_LIFECYCLE_TRANSITIONS: Record<OrionComponentLifecycleState, OrionComponentLifecycleState[]> = {
  NON_INSTALLE: ['INSTALLE', 'ABSENT', 'INDISPONIBLE'],
  ABSENT: ['INSTALLE', 'DISPONIBLE', 'NON_INSTALLE'],
  DISPONIBLE: ['CONFIGURE', 'PRET', 'ACTIF', 'EN_ATTENTE', 'SUSPENDU', 'INDISPONIBLE', 'ARRETE'],
  INSTALLE: ['CONFIGURE', 'PRET', 'EN_ERREUR', 'ARRETE'],
  CONFIGURE: ['PRET', 'ACTIF', 'SUSPENDU', 'EN_ERREUR', 'ARRETE'],
  PRET: ['ACTIF', 'EN_ATTENTE', 'SUSPENDU', 'EN_ERREUR', 'INDISPONIBLE', 'ARRETE'],
  ACTIF: ['OCCUPE', 'EN_ATTENTE', 'PRET', 'SUSPENDU', 'EN_ERREUR', 'ARRETE'],
  OCCUPE: ['ACTIF', 'PRET', 'EN_ERREUR', 'EN_ATTENTE', 'ARRETE'],
  EN_ATTENTE: ['ACTIF', 'PRET', 'SUSPENDU', 'INDISPONIBLE', 'ARRETE', 'EN_ERREUR'],
  SUSPENDU: ['PRET', 'ACTIF', 'ARRETE', 'INDISPONIBLE'],
  EN_ERREUR: ['EN_RECUPERATION', 'ARRETE', 'INDISPONIBLE'],
  INDISPONIBLE: ['DISPONIBLE', 'PRET', 'EN_RECUPERATION', 'ABSENT', 'ARRETE'],
  EN_RECUPERATION: ['PRET', 'DISPONIBLE', 'EN_ERREUR', 'ARRETE'],
  ARRETE: ['DISPONIBLE', 'CONFIGURE', 'PRET', 'EN_RECUPERATION'],
};

export interface OrionLifecycleRecord {
  componentId: string;
  label: string;
  kind: 'core' | 'family' | 'domain' | 'group' | 'engine' | 'adapter' | 'memory' | 'ui' | 'supervisor';
  state: OrionComponentLifecycleState;
  updatedAtMillis: number;
  lastError: string | null;
}

export class OrionLifecycleManager {
  private readonly records = new Map<string, OrionLifecycleRecord>();

  register(
    componentId: string,
    label: string,
    kind: OrionLifecycleRecord['kind'],
    initialState: OrionComponentLifecycleState
  ): void {
    this.records.set(componentId, {
      componentId,
      label,
      kind,
      state: initialState,
      updatedAtMillis: Date.now(),
      lastError: null,
    });
  }

  get(componentId: string): OrionLifecycleRecord | null {
    const found = this.records.get(componentId);
    return found ? { ...found } : null;
  }

  list(): OrionLifecycleRecord[] {
    return Array.from(this.records.values()).map((r) => ({ ...r }));
  }

  transitionTo(
    componentId: string,
    targetState: OrionComponentLifecycleState,
  ): { ok: boolean; reason?: string; path?: OrionComponentLifecycleState[]; record?: OrionLifecycleRecord } {
    const current = this.records.get(componentId);
    if (!current) return { ok: false, reason: `Composant non enregistré : ${componentId}` };
    if (current.state === targetState) return { ok: true, path: [], record: { ...current } };

    const queue: OrionComponentLifecycleState[] = [current.state];
    const previous = new Map<OrionComponentLifecycleState, OrionComponentLifecycleState | null>([[current.state, null]]);
    while (queue.length > 0) {
      const state = queue.shift()!;
      for (const next of ALLOWED_LIFECYCLE_TRANSITIONS[state] ?? []) {
        if (previous.has(next)) continue;
        previous.set(next, state);
        if (next === targetState) {
          const path: OrionComponentLifecycleState[] = [];
          let cursor: OrionComponentLifecycleState | null = targetState;
          while (cursor !== null) {
            path.unshift(cursor);
            cursor = previous.get(cursor) ?? null;
          }
          path.shift();
          for (const step of path) {
            const result = this.transition(componentId, step);
            if (!result.ok) return { ok: false, reason: result.reason, path };
          }
          return { ok: true, path, record: this.get(componentId) ?? undefined };
        }
        queue.push(next);
      }
    }
    return {
      ok: false,
      reason: `Aucun chemin de cycle de vie autorisé : ${current.state} → ${targetState}`,
    };
  }

  transition(
    componentId: string,
    nextState: OrionComponentLifecycleState,
    errorMessage?: string
  ): { ok: boolean; reason?: string; record?: OrionLifecycleRecord } {
    const rec = this.records.get(componentId);
    if (!rec) {
      return { ok: false, reason: `Composant non enregistré : ${componentId}` };
    }
    if (rec.state === nextState) {
      return { ok: true, record: { ...rec } };
    }
    const allowed = ALLOWED_LIFECYCLE_TRANSITIONS[rec.state] ?? [];
    if (!allowed.includes(nextState)) {
      return {
        ok: false,
        reason: `Transition interdite pour ${componentId} : ${rec.state} → ${nextState}`,
      };
    }
    rec.state = nextState;
    rec.updatedAtMillis = Date.now();
    rec.lastError = nextState === 'EN_ERREUR' ? errorMessage ?? 'Erreur non précisée' : null;
    return { ok: true, record: { ...rec } };
  }
}

// 8 Official Functional Families
export interface OrionFunctionalFamily {
  id: number;
  code: string;
  name: string;
  status: OrionCompletenessStatus;
  realOwner: string;
  notes: string;
}

export const OFFICIAL_FUNCTIONAL_FAMILIES: OrionFunctionalFamily[] = [
  {
    id: 1,
    code: 'intelligence',
    name: 'Intelligence',
    status: 'CONSTRUIT_ET_TESTE',
    realOwner: 'OrionCore / OrionMasterAgent / OrionScienceEngine',
    notes: 'CORE opérationnel + calcul déterministe Thoth ; Qwen local raccordé via adaptateur (binaire externe requis).',
  },
  {
    id: 2,
    code: 'communication_perception',
    name: 'Communication et perception',
    status: 'PARTIELLEMENT_OPERATIONNEL',
    realOwner: 'ChatView / VoiceView / useOrionVoice',
    notes: 'Messagerie locale opérationnelle ; voix via Web Speech API ; caméra et micro strictement OFF par défaut.',
  },
  {
    id: 3,
    code: 'organisation_assistance',
    name: 'Organisation et assistance',
    status: 'CONSTRUIT_ET_TESTE',
    realOwner: 'OrionTaskManager / TasksView / MasterAgentView',
    notes: 'Tâches personnelles, priorités, échéances, historique de missions séparé.',
  },
  {
    id: 4,
    code: 'recherche_connaissances',
    name: 'Recherche et connaissances',
    status: 'PARTIELLEMENT_OPERATIONNEL',
    realOwner: 'OrionUnifiedSearchEngine / OrionRagIndex / OrionDocumentParser',
    notes: 'Import local multi-formats + Wikipédia FR avec consentement ; Kiwix/.zim préparé mais absent.',
  },
  {
    id: 5,
    code: 'technologie_infrastructure',
    name: 'Technologie et infrastructure',
    status: 'INTEGRE_ET_CONNECTE',
    realOwner: 'termux-widget/ / equipment_hardware / software_dev',
    notes: 'Scripts Termux complets testés localement ; validation physique Infinix X6725 en attente.',
  },
  {
    id: 6,
    code: 'creation_interaction_avancee',
    name: 'Création et interaction avancée',
    status: 'PARTIELLEMENT_OPERATIONNEL',
    realOwner: 'WorkbenchView / MeetingView / software_dev',
    notes: 'Atelier documentaire, Think Tank et outils dev JSON/statique opérationnels ; simulation 3D/robotique absente.',
  },
  {
    id: 7,
    code: 'vie_personnelle_environnement',
    name: 'Vie personnelle et environnement',
    status: 'PARTIELLEMENT_OPERATIONNEL',
    realOwner: 'sport_performance / agriculture_food / energy',
    notes: 'Sport/sommeil sans diagnostic médical, agriculture et solaire opérationnels ; domotique physique absente.',
  },
  {
    id: 8,
    code: 'economie_donnees_continuite',
    name: 'Économie, données et continuité',
    status: 'CONSTRUIT_ET_TESTE',
    realOwner: 'business_entrepreneurship / economic_decision / risk_continuity / OrionDataBackup',
    notes: 'Calculs financiers/MCDA, matrice de risques et sauvegardes chiffrées ORIONBK1 vérifiés.',
  },
];

// 11 Official Functional Groupings (from audit)
export interface OrionFunctionalGrouping {
  id: number;
  name: string;
  primaryOwner: string;
  status: OrionCompletenessStatus;
}

export const OFFICIAL_FUNCTIONAL_GROUPINGS: OrionFunctionalGrouping[] = [
  { id: 1, name: 'Connaissances et pédagogie', primaryOwner: 'OrionRagIndex / collective_knowledge', status: 'CONSTRUIT_ET_TESTE' },
  { id: 2, name: 'Recherche documentaire et scientifique', primaryOwner: 'OrionUnifiedSearchEngine / OrionScienceEngine', status: 'PARTIELLEMENT_OPERATIONNEL' },
  { id: 3, name: 'Sécurité, cybersécurité et risques', primaryOwner: 'OrionCore / risk_continuity / OrionApiAdapter', status: 'CONSTRUIT_ET_TESTE' },
  { id: 4, name: 'Maintenance, infrastructure et équipements', primaryOwner: 'equipment_hardware / termux-widget/', status: 'INTEGRE_ET_CONNECTE' },
  { id: 5, name: 'Ressources, économie, intelligence décisionnelle et énergie', primaryOwner: 'business_entrepreneurship / economic_decision / energy', status: 'CONSTRUIT_ET_TESTE' },
  { id: 6, name: 'Communication, relations et collaboration', primaryOwner: 'ChatView / MeetingView / groupe 10', status: 'PARTIELLEMENT_OPERATIONNEL' },
  { id: 7, name: 'Organisation et assistance quotidienne', primaryOwner: 'OrionTaskManager / groupe 3', status: 'CONSTRUIT_ET_TESTE' },
  { id: 8, name: 'Santé, sport et alimentation', primaryOwner: 'sport_performance (sans diagnostic médical) / agriculture_food', status: 'CONSTRUIT_ET_TESTE' },
  { id: 9, name: 'Création, robotique et simulation', primaryOwner: 'software_dev / WorkbenchView / groupe 11', status: 'PARTIELLEMENT_OPERATIONNEL' },
  { id: 10, name: 'Environnement, domotique et mobilité', primaryOwner: 'groupe 7 (suspendu par défaut)', status: 'CONNEXION_PREPAREE' },
  { id: 11, name: 'Autonomie et anticipation', primaryOwner: 'OrionCore / OrionMasterAgent / groupe 3', status: 'CONSTRUIT_ET_TESTE' },
];

// 11 Explicit Internal Roles (delegation NEVER transfers CORE or user authority)
export interface OrionInternalRole {
  id: string;
  label: string;
  authority: string;
  delegationNeverTransfersCoreAuthority: true;
}

export const OFFICIAL_INTERNAL_ROLES: OrionInternalRole[] = [
  { id: 'core', label: 'CORE', authority: 'Autorité centrale unique, identité ORION et orchestration', delegationNeverTransfersCoreAuthority: true },
  { id: 'family_lead', label: 'Responsable de famille', authority: 'Coordination des 8 familles fonctionnelles', delegationNeverTransfersCoreAuthority: true },
  { id: 'domain_owner', label: 'Responsable de domaine', authority: 'Propriété des missions spécialisées (10 domaines construits)', delegationNeverTransfersCoreAuthority: true },
  { id: 'transversal_group', label: 'Groupe transversal', authority: 'Fourniture de services partagés (classes A/B/C)', delegationNeverTransfersCoreAuthority: true },
  { id: 'specialist_agent', label: 'Agent spécialisé', authority: 'Exécution bornée d’une tâche DAG déléguée', delegationNeverTransfersCoreAuthority: true },
  { id: 'engine', label: 'Moteur', authority: 'Calcul déterministe (Thoth) ou génération linguistique (Qwen)', delegationNeverTransfersCoreAuthority: true },
  { id: 'tool', label: 'Outil', authority: 'Opération technique précise sans décision autonome', delegationNeverTransfersCoreAuthority: true },
  { id: 'adapter', label: 'Adaptateur', authority: 'Raccordement borné aux ressources externes/loopback', delegationNeverTransfersCoreAuthority: true },
  { id: 'manager', label: 'Gestionnaire', authority: 'Mémoire, ressources, tâches, sécurité et continuité', delegationNeverTransfersCoreAuthority: true },
  { id: 'ui', label: 'Interface', authority: 'Présentation véridique de l’état et recueil des commandes', delegationNeverTransfersCoreAuthority: true },
  { id: 'supervisor', label: 'Superviseur', authority: 'Contrôle, diagnostics, audit sans texte personnel', delegationNeverTransfersCoreAuthority: true },
];

// 8 Action Risk Levels
export type OrionActionRiskLevel =
  | 'consultation'
  | 'analyse'
  | 'production'
  | 'modification_interne'
  | 'acces_donnees_privees'
  | 'operation_appareil'
  | 'communication_externe'
  | 'action_sensible_irreversible';

export interface OrionActionRiskPolicy {
  level: OrionActionRiskLevel;
  label: string;
  requiresExplicitConsent: boolean;
  requiresConfirmation: boolean;
  requiresAudit: boolean;
}

export const ACTION_RISK_POLICIES: Record<OrionActionRiskLevel, OrionActionRiskPolicy> = {
  consultation: { level: 'consultation', label: 'Consultation', requiresExplicitConsent: false, requiresConfirmation: false, requiresAudit: false },
  analyse: { level: 'analyse', label: 'Analyse', requiresExplicitConsent: false, requiresConfirmation: false, requiresAudit: true },
  production: { level: 'production', label: 'Production', requiresExplicitConsent: false, requiresConfirmation: false, requiresAudit: true },
  modification_interne: { level: 'modification_interne', label: 'Modification interne', requiresExplicitConsent: false, requiresConfirmation: false, requiresAudit: true },
  acces_donnees_privees: { level: 'acces_donnees_privees', label: 'Accès à des données privées', requiresExplicitConsent: true, requiresConfirmation: false, requiresAudit: true },
  operation_appareil: { level: 'operation_appareil', label: 'Opération sur appareil', requiresExplicitConsent: true, requiresConfirmation: true, requiresAudit: true },
  communication_externe: { level: 'communication_externe', label: 'Communication externe', requiresExplicitConsent: true, requiresConfirmation: true, requiresAudit: true },
  action_sensible_irreversible: { level: 'action_sensible_irreversible', label: 'Action sensible ou irréversible', requiresExplicitConsent: true, requiresConfirmation: true, requiresAudit: true },
};

export function evaluateActionAuthorization(
  level: OrionActionRiskLevel,
  flags: { explicitConsent?: boolean; confirmed?: boolean }
): { allowed: boolean; reason?: string } {
  const policy = ACTION_RISK_POLICIES[level];
  if (policy.requiresExplicitConsent && !flags.explicitConsent) {
    return { allowed: false, reason: `Action « ${policy.label} » refusée : consentement explicite requis.` };
  }
  if (policy.requiresConfirmation && !flags.confirmed) {
    return { allowed: false, reason: `Action « ${policy.label} » refusée : confirmation utilisateur requise.` };
  }
  return { allowed: true };
}

// 6 Data Sensitivity Levels
export type OrionDataSensitivity =
  | 'publique'
  | 'interne'
  | 'personnelle'
  | 'confidentielle'
  | 'sensible'
  | 'privee_protegee';

export const DATA_SENSITIVITY_RULES: Record<
  OrionDataSensitivity,
  { label: string; encryptAtRest: boolean; allowLlmAutoInject: boolean; allowExternalSearch: boolean }
> = {
  publique: { label: 'Publique', encryptAtRest: false, allowLlmAutoInject: true, allowExternalSearch: true },
  interne: { label: 'Interne', encryptAtRest: false, allowLlmAutoInject: true, allowExternalSearch: false },
  personnelle: { label: 'Personnelle', encryptAtRest: false, allowLlmAutoInject: true, allowExternalSearch: false },
  confidentielle: { label: 'Confidentielle', encryptAtRest: true, allowLlmAutoInject: false, allowExternalSearch: false },
  sensible: { label: 'Sensible', encryptAtRest: true, allowLlmAutoInject: false, allowExternalSearch: false },
  privee_protegee: { label: 'Privée et protégée', encryptAtRest: true, allowLlmAutoInject: false, allowExternalSearch: false },
};

// 14 Sub-Capabilities (official categories from prompt; commit 6101639 exact matrix absent)
export interface OrionSubCapability {
  id: number;
  label: string;
  owner: string;
  providedBy: 'orion_native' | 'hybrid_orion_qwen' | 'qwen_required';
  status: OrionCompletenessStatus;
  referenceChatgpt: boolean;
  orionSpecific: boolean;
  communicatedStatus: 'CONFIRMED' | 'PARTIAL' | 'TO_AUDIT';
  validationStatus: 'PENDING' | 'VALIDATED';
}

export const OFFICIAL_14_SUB_CAPABILITIES: OrionSubCapability[] = [
  { id: 1, label: "Compréhension du langage naturel", owner: "OrionCore + TermuxQwenModelGateway", providedBy: 'hybrid_orion_qwen', status: 'PARTIELLEMENT_OPERATIONNEL', referenceChatgpt: true, orionSpecific: false, communicatedStatus: 'PARTIAL', validationStatus: 'PENDING' },
  { id: 2, label: "Compréhension contextuelle", owner: "OrionCore.boundConversation", providedBy: 'hybrid_orion_qwen', status: 'INTEGRE_ET_CONNECTE', referenceChatgpt: true, orionSpecific: false, communicatedStatus: 'PARTIAL', validationStatus: 'PENDING' },
  { id: 3, label: "Reconnaissance des intentions et formulations", owner: "OrionMasterAgent / OrionSpecializedDomains", providedBy: 'orion_native', status: 'CONSTRUIT_ET_TESTE', referenceChatgpt: true, orionSpecific: false, communicatedStatus: 'TO_AUDIT', validationStatus: 'PENDING' },
  { id: 4, label: "Gestion des conversations longues", owner: "OrionCore (fenêtre bornée 24 tours / 8000 car.)", providedBy: 'hybrid_orion_qwen', status: 'PARTIELLEMENT_OPERATIONNEL', referenceChatgpt: true, orionSpecific: false, communicatedStatus: 'PARTIAL', validationStatus: 'PENDING' },
  { id: 5, label: "Raisonnement et résolution de problèmes", owner: "OrionScienceEngine + OrionSpecializedDomains", providedBy: 'hybrid_orion_qwen', status: 'CONSTRUIT_ET_TESTE', referenceChatgpt: true, orionSpecific: false, communicatedStatus: 'TO_AUDIT', validationStatus: 'PENDING' },
  { id: 6, label: "Analyse des situations complexes", owner: "OrionMasterAgent (DAG séquentiel)", providedBy: 'hybrid_orion_qwen', status: 'CONSTRUIT_ET_TESTE', referenceChatgpt: true, orionSpecific: false, communicatedStatus: 'TO_AUDIT', validationStatus: 'PENDING' },
  { id: 7, label: "Comparaison de plusieurs solutions", owner: "economic_decision (MCDA pondéré)", providedBy: 'orion_native', status: 'CONSTRUIT_ET_TESTE', referenceChatgpt: true, orionSpecific: false, communicatedStatus: 'TO_AUDIT', validationStatus: 'PENDING' },
  { id: 8, label: "Argumentation et explication", owner: "TermuxQwenModelGateway (avec repli structuré)", providedBy: 'hybrid_orion_qwen', status: 'PARTIELLEMENT_OPERATIONNEL', referenceChatgpt: true, orionSpecific: false, communicatedStatus: 'TO_AUDIT', validationStatus: 'PENDING' },
  { id: 9, label: "Détection des contradictions", owner: "OrionIntelligentMemory", providedBy: 'orion_native', status: 'CONSTRUIT_ET_TESTE', referenceChatgpt: true, orionSpecific: false, communicatedStatus: 'TO_AUDIT', validationStatus: 'PENDING' },
  { id: 10, label: "Autocorrection", owner: "OrionMasterAgent (retry contrôlé) + validation", providedBy: 'orion_native', status: 'PARTIELLEMENT_OPERATIONNEL', referenceChatgpt: true, orionSpecific: false, communicatedStatus: 'TO_AUDIT', validationStatus: 'PENDING' },
  { id: 11, label: "Réflexion adaptative", owner: "equipment_hardware + OrionModelGatewayRouter", providedBy: 'orion_native', status: 'CONSTRUIT_ET_TESTE', referenceChatgpt: true, orionSpecific: true, communicatedStatus: 'PARTIAL', validationStatus: 'PENDING' },
  { id: 12, label: "Questions de clarification", owner: "TermuxQwenModelGateway / validation entrées", providedBy: 'hybrid_orion_qwen', status: 'PARTIELLEMENT_OPERATIONNEL', referenceChatgpt: true, orionSpecific: false, communicatedStatus: 'TO_AUDIT', validationStatus: 'PENDING' },
  { id: 13, label: "Initiatives et suggestions pertinentes", owner: "risk_continuity / equipment_hardware / sport_performance", providedBy: 'hybrid_orion_qwen', status: 'PARTIELLEMENT_OPERATIONNEL', referenceChatgpt: true, orionSpecific: true, communicatedStatus: 'TO_AUDIT', validationStatus: 'PENDING' },
  { id: 14, label: "Gestion de demandes multiples", owner: "OrionMasterAgent (décomposition multi-tâches)", providedBy: 'orion_native', status: 'CONSTRUIT_ET_TESTE', referenceChatgpt: true, orionSpecific: true, communicatedStatus: 'PARTIAL', validationStatus: 'PENDING' },
];

// 50 Capabilities Structural Reference — exact labels are restored from the master source document.
// 50 Capabilities Structural Reference (commit 9472e02 unavailable — sections faithfully tracked without inventing missing exact texts)
export const FIFTY_CAPABILITIES_SECTIONS = [
  { code: 'A', label: 'Langage', range: '1–11', count: 11, exactDraftAvailable: true },
  { code: 'B', label: 'Conversation', range: '12–20', count: 9, exactDraftAvailable: false },
  { code: 'C', label: 'Raisonnement et résolution de problèmes', range: '21–32', count: 12, exactDraftAvailable: false },
  { code: 'D', label: 'Construction des réponses', range: '33–42', count: 10, exactDraftAvailable: false },
  { code: 'E', label: 'Intelligence adaptative', range: '43–50', count: 8, exactDraftAvailable: false },
] as const;

// Explicit tracker for the 32 missing main domain sheets (ZERO fabricated names)
export const MISSING_MAIN_DOMAINS_REPORT = {
  expectedCount: 32,
  recoveredCount: 0,
  slots: Array.from({ length: 32 }, (_, index) => ({
    id: `main-domain-slot-${String(index + 1).padStart(2, '0')}`,
    ordinal: index + 1,
    officialName: null as string | null,
    status: 'RESSOURCE_ABSENTE' as const,
    executable: false as const,
  })),
  status: 'RESSOURCE_ABSENTE' as OrionCompletenessStatus,
  requiredFields: [
    'id', 'nom_officiel', 'famille', 'mission', 'objectifs', 'responsabilites', 'capacites',
    'actions_autorisees', 'actions_interdites', 'entrees', 'sorties', 'memoire_accessible',
    'outils', 'moteurs', 'dependances', 'permissions', 'cycle_de_vie', 'tests',
  ],
  note: 'Le brouillon maître est récupéré ; les 32 fiches officielles détaillées restent absentes. Les 32 emplacements sont suivis individuellement sans nom ni mission fictifs.',
};

// Formal gap sheets (fiches de lacune) for inaccessible historical references
export interface OrionHistoricalGapSheet {
  id: string;
  reference: string;
  expectedLocation: string;
  status: 'RESSOURCE_ABSENTE' | 'NON_IMPLEMENTE' | 'SOURCE_RECUPEREE';
  recoveredPath?: string;
  sourceCommit?: string;
  reason: string;
  mitigation: string;
  fabricatedContent: false;
}

export const OFFICIAL_HISTORICAL_GAP_SHEETS: OrionHistoricalGapSheet[] = [
  {
    id: 'gap-brouillon-maitre',
    reference: 'ORION_BROUILLON_MAITRE.md',
    expectedLocation: 'versions/ORION-V4-EXTENDED/docs/ORION_BROUILLON_MAITRE/',
    status: 'SOURCE_RECUPEREE',
    recoveredPath: 'versions/ORION-V4-EXTENDED/docs/ORION_BROUILLON_MAITRE/ORION_BROUILLON_MAITRE.md',
    reason: 'Le document maître a été retrouvé dans la branche integration/orion-v4-extended.',
    mitigation: 'Utiliser les 28 sections comme référence normative ; ne pas remplacer les 32 fiches officielles absentes.',
    fabricatedContent: false,
  },
  {
    id: 'gap-commit-9472e02',
    reference: 'Commit 9472e02 (50 capacités fondamentales)',
    expectedLocation: 'Historique Git ORION-ULTIMATE',
    status: 'SOURCE_RECUPEREE',
    recoveredPath: 'versions/ORION-V4-EXTENDED/docs/specifications/intelligence/point-2-1-comprehension-et-raisonnement.md',
    sourceCommit: '9472e0290f623f1db65f1f254e759fb4fdd4829d',
    reason: 'Le référentiel exact des 50 capacités est présent dans le document source restauré.',
    mitigation: 'Les 50 libellés sont désormais conservés dans le registre de traçabilité ; leur implémentation reste à auditer.',
    fabricatedContent: false,
  },
  {
    id: 'gap-commit-6101639',
    reference: 'Commit 6101639 (matrice historique des 14 sous-capacités)',
    expectedLocation: 'Historique Git ORION-ULTIMATE',
    status: 'SOURCE_RECUPEREE',
    recoveredPath: 'versions/ORION-V4-EXTENDED/docs/specifications/intelligence/point-2-1-comprehension-et-raisonnement.md',
    sourceCommit: '6101639c772de0c449caf8291dc6ab39b989e44e',
    reason: 'La matrice comparative exacte des 14 sous-capacités est présente dans le document source restauré.',
    mitigation: 'Les 14 libellés et les cases de comparaison sont conservés ; validation technique encore PENDING.',
    fabricatedContent: false,
  },
  {
    id: 'gap-32-main-domains',
    reference: '32 fiches officielles des domaines principaux',
    expectedLocation: 'Sources historiques ORION / archives originales',
    status: 'RESSOURCE_ABSENTE',
    reason: 'Aucune des 32 fiches détaillées originales n’a été retrouvée dans les branches et documents examinés.',
    mitigation: '32 emplacements stables sont suivis individuellement ; aucun nom, famille ou mission n’est inventé.',
    fabricatedContent: false,
  },
  {
    id: 'gap-termux-runtime',
    reference: 'Suite Python historique termux-runtime/ (686 tests)',
    expectedLocation: 'Ancienne branche ORION-ULTIMATE',
    status: 'RESSOURCE_ABSENTE',
    reason: 'La suite historique complète n’est pas présente dans cette copie V4.',
    mitigation: 'La passerelle V4 conserve ses propres tests et son dossier de passation ; aucun résultat n’est présumé.',
    fabricatedContent: false,
  },
  {
    id: 'gap-android-native',
    reference: 'Application Android native Kotlin / Keystore / ML Kit OCR',
    expectedLocation: 'android-app/',
    status: 'NON_IMPLEMENTE',
    reason: 'Une application compagnon minimale ne constitue pas une intégration Android native complète.',
    mitigation: 'Maintenir le périmètre Web/PWA/Termux explicite et isoler les travaux natifs ultérieurs.',
    fabricatedContent: false,
  },
];

// External Model / Resource Manifest Slots (ready to drop real files in on Infinix)
export interface OrionExternalResourceSlot {
  id: string;
  category: 'llm' | 'embeddings' | 'vision' | 'audio' | 'knowledge_zim' | 'ocr';
  name: string;
  format: string;
  quantization?: string;
  approxSizeMb?: number;
  minRamMb?: number;
  targetPath: string;
  adapter: string;
  status: OrionCompletenessStatus;
  recommendedForInfinix: boolean;
}

export const EXTERNAL_RESOURCE_SLOTS: OrionExternalResourceSlot[] = [
  {
    id: 'qwen2.5-0.5b-q4km',
    category: 'llm',
    name: 'Qwen2.5-0.5B-Instruct',
    format: 'GGUF',
    quantization: 'Q4_K_M',
    approxSizeMb: 400,
    minRamMb: 1000,
    targetPath: '~/.orion/models/llm/qwen2.5-0.5b-instruct-q4_k_m.gguf',
    adapter: 'TermuxQwenModelGateway + llama-server',
    status: 'RESSOURCE_ABSENTE',
    recommendedForInfinix: true,
  },
  {
    id: 'qwen2.5-1.5b-q4km',
    category: 'llm',
    name: 'Qwen2.5-1.5B-Instruct',
    format: 'GGUF',
    quantization: 'Q4_K_M',
    approxSizeMb: 1100,
    minRamMb: 2000,
    targetPath: '~/.orion/models/llm/qwen2.5-1.5b-instruct-q4_k_m.gguf',
    adapter: 'TermuxQwenModelGateway + llama-server',
    status: 'RESSOURCE_ABSENTE',
    recommendedForInfinix: true,
  },
  {
    id: 'qwen2.5-3b-q4km',
    category: 'llm',
    name: 'Qwen2.5-3B-Instruct',
    format: 'GGUF',
    quantization: 'Q4_K_M',
    approxSizeMb: 2050,
    minRamMb: 3500,
    targetPath: '~/.orion/models/llm/qwen2.5-3b-instruct-q4_k_m.gguf',
    adapter: 'TermuxQwenModelGateway + llama-server',
    status: 'RESSOURCE_ABSENTE',
    recommendedForInfinix: false,
  },
  {
    id: 'embeddings-gguf',
    category: 'embeddings',
    name: 'Modèle embeddings local (emplacement)',
    format: 'GGUF',
    targetPath: '~/.orion/models/embeddings/',
    adapter: 'OrionRagIndex (lexical actif / vectoriel préparé)',
    status: 'CONNEXION_PREPAREE',
    recommendedForInfinix: false,
  },
  {
    id: 'vision-gguf',
    category: 'vision',
    name: 'Modèle vision local (emplacement)',
    format: 'GGUF',
    targetPath: '~/.orion/models/vision/',
    adapter: 'Caméra OFF par défaut — adaptateur futur',
    status: 'CONNEXION_PREPAREE',
    recommendedForInfinix: false,
  },
  {
    id: 'audio-gguf',
    category: 'audio',
    name: 'Modèle audio/STT local (emplacement)',
    format: 'GGUF/ONNX',
    targetPath: '~/.orion/models/audio/',
    adapter: 'Micro OFF par défaut — Web Speech API actif',
    status: 'CONNEXION_PREPAREE',
    recommendedForInfinix: false,
  },
  {
    id: 'kiwix-zim',
    category: 'knowledge_zim',
    name: 'Archives Wikipédia / documentation hors ligne Kiwix',
    format: 'ZIM',
    targetPath: '~/.orion/knowledge/zim/',
    adapter: 'OrionKiwixLibrary + lecteur python-libzim facultatif ; aucun serveur requis',
    status: 'RESSOURCE_ABSENTE',
    recommendedForInfinix: true,
  },
  {
    id: 'android-ocr',
    category: 'ocr',
    name: 'OCR natif Android (ML Kit)',
    format: 'APK natif',
    targetPath: 'android-app/ (hors périmètre Web/Termux)',
    adapter: 'Non disponible dans le runtime Web/Termux',
    status: 'NON_IMPLEMENTE',
    recommendedForInfinix: false,
  },
];

// Testable Connection Registry
export interface OrionConnectionRecord {
  id: string;
  origin: string;
  destination: string;
  protocol: string;
  owner: string;
  fallback: string;
  status: 'OK' | 'DEGRADE' | 'ABSENT' | 'BLOQUE';
  validationStatus: 'PENDING';
  detail: string;
}

export interface OrionConnectionProbe {
  bridgeReachable: boolean;
  modelReachable: boolean;
  externalSearchEnabled: boolean;
  personalMemoryEnabled: boolean;
  hasDomains: boolean;
  hasGroups: boolean;
  hasMemorySpaces: boolean;
  hasBackupSupport: boolean;
}

export function verifyConnectionRegistry(probe: OrionConnectionProbe): OrionConnectionRecord[] {
  return [
    {
      id: 'core-to-families',
      origin: 'ORION-CORE',
      destination: '8 familles fonctionnelles',
      protocol: 'Appel TypeScript interne',
      owner: 'OrionCore',
      fallback: 'Journal d’audit',
      status: 'OK',
      validationStatus: 'PENDING',
      detail: '8 familles enregistrées avec propriétaires réels.',
    },
    {
      id: 'core-to-specialized-domains',
      origin: 'ORION-CORE',
      destination: '10 domaines spécialisés',
      protocol: 'invokeDomain (try/finally IDLE)',
      owner: 'OrionSpecializedDomainEngine',
      fallback: 'Isolation d’erreur + retour IDLE',
      status: probe.hasDomains ? 'OK' : 'ABSENT',
      validationStatus: 'PENDING',
      detail: probe.hasDomains ? '10/10 domaines connectés et testables.' : 'Moteur de domaines absent.',
    },
    {
      id: 'core-to-main-domains',
      origin: 'ORION-CORE',
      destination: '32 domaines principaux',
      protocol: 'Schéma prêt',
      owner: 'ORION-CORE',
      fallback: 'Domaines spécialisés + Thoth',
      status: 'ABSENT',
      validationStatus: 'PENDING',
      detail: 'Fiches officielles des 32 domaines absentes (non inventées).',
    },
    {
      id: 'core-to-transversal-groups',
      origin: 'ORION-CORE',
      destination: '12 groupes transversaux (A/B/C)',
      protocol: 'OrionTransversalGroupsManager',
      owner: 'OrionCore',
      fallback: 'Classe A maintenue active',
      status: probe.hasGroups ? 'OK' : 'ABSENT',
      validationStatus: 'PENDING',
      detail: '4 A permanents, 5 B à la demande, 3 C suspendus ; capteurs OFF.',
    },
    {
      id: 'core-to-thoth-engine',
      origin: 'ORION-CORE',
      destination: 'Moteur scientifique Thoth',
      protocol: 'Appel déterministe sans LLM',
      owner: 'OrionScienceEngine',
      fallback: 'Rejet sûr si syntaxe invalide',
      status: 'OK',
      validationStatus: 'PENDING',
      detail: 'Arithmétique, statistiques, conversions physiques et loi d’Ohm actifs.',
    },
    {
      id: 'core-to-qwen-adapter',
      origin: 'ORION-CORE',
      destination: 'Passerelle Qwen / Termux (localhost:8080)',
      protocol: 'HTTP loopback + Bearer 0600',
      owner: 'TermuxQwenModelGateway',
      fallback: 'Mode CORE autonome sans LLM',
      status: probe.modelReachable ? 'OK' : probe.bridgeReachable ? 'DEGRADE' : 'ABSENT',
      validationStatus: 'PENDING',
      detail: probe.modelReachable
        ? 'Passerelle et modèle Qwen joignables.'
        : probe.bridgeReachable
          ? 'Passerelle joignable mais modèle Qwen hors ligne.'
          : 'Passerelle Termux non détectée (mode autonome actif).',
    },
    {
      id: 'memory-to-core',
      origin: '6 espaces mémoire',
      destination: 'ORION-CORE',
      protocol: 'OrionIntelligentMemory + OrionMemorySpacesManager',
      owner: 'OrionCore',
      fallback: 'Mode dégradé sans mémoire',
      status: probe.hasMemorySpaces ? 'OK' : 'ABSENT',
      validationStatus: 'PENDING',
      detail: `Personnelle : ${probe.personalMemoryEnabled ? 'autorisée' : 'en pause'} ; coffre privé isolé du LLM.`,
    },
    {
      id: 'core-to-external-search',
      origin: 'ORION-CORE',
      destination: 'Wikipédia FR',
      protocol: 'HTTPS avec consentement',
      owner: 'OrionUnifiedSearchEngine',
      fallback: 'Connaissances locales',
      status: probe.externalSearchEnabled ? 'OK' : 'BLOQUE',
      validationStatus: 'PENDING',
      detail: probe.externalSearchEnabled ? 'Recherche externe autorisée.' : 'Coupée par consentement utilisateur.',
    },
    {
      id: 'ui-to-core',
      origin: 'Interface Web PWA',
      destination: 'ORION-CORE',
      protocol: 'Callbacks React typés',
      owner: 'App.tsx / IntelligenceView / MemoryView',
      fallback: 'État réel affiché',
      status: 'OK',
      validationStatus: 'PENDING',
      detail: 'Lanceurs domaines, groupes, capteurs, audit et coffre raccordés.',
    },
    {
      id: 'security-to-operations',
      origin: '6 piliers / sécurité',
      destination: 'Toutes opérations',
      protocol: 'CORS strict + anti-injection + ORIONBK1',
      owner: 'OrionCore / OrionApiAdapter / OrionDataBackup',
      fallback: 'Refus sûr par défaut',
      status: probe.hasBackupSupport ? 'OK' : 'DEGRADE',
      validationStatus: 'PENDING',
      detail: 'Balise <donnees_non_fiables>, validation entrées et chiffrement ORIONBK1 actifs.',
    },
    {
      id: 'core-to-kiwix',
      origin: 'ORION-CORE',
      destination: 'Kiwix / archives .zim',
      protocol: 'OrionKiwixLibrary + passerelle Termux / lecteur python-libzim facultatif',
      owner: 'src/core/OrionKiwixLibrary.ts',
      fallback: 'Documents importés locaux',
      status: 'ABSENT',
      validationStatus: 'PENDING',
      detail: 'Acquisition et intégrité SHA-256 préparées ; lecture locale facultative via python-libzim ; aucun kiwix-serve requis ; aucune archive .zim installée.',
    },
    {
      id: 'diagnostics-to-components',
      origin: 'Diagnostic / Supervision',
      destination: 'Matériel & Passerelle Termux',
      protocol: 'orion-diagnose + GET /v1/status',
      owner: 'OrionCore / equipment_hardware',
      fallback: 'Profil navigateur mesuré',
      status: probe.bridgeReachable ? 'OK' : 'DEGRADE',
      validationStatus: 'PENDING',
      detail: probe.bridgeReachable
        ? 'Télémétrie Termux active.'
        : 'Mesure navigateur active (Termux hors ligne).',
    },
  ];
}
