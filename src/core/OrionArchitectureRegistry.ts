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

export const OFFICIAL_LIFECYCLE_STATES: readonly OrionComponentLifecycleState[] = [
  'NON_INSTALLE',
  'ABSENT',
  'DISPONIBLE',
  'INSTALLE',
  'CONFIGURE',
  'PRET',
  'ACTIF',
  'OCCUPE',
  'EN_ATTENTE',
  'SUSPENDU',
  'EN_ERREUR',
  'INDISPONIBLE',
  'EN_RECUPERATION',
  'ARRETE',
] as const;

const ALLOWED_LIFECYCLE_TRANSITIONS: Record<OrionComponentLifecycleState, OrionComponentLifecycleState[]> = {
  NON_INSTALLE: ['INSTALLE', 'ABSENT', 'INDISPONIBLE'],
  ABSENT: ['INSTALLE', 'DISPONIBLE', 'NON_INSTALLE'],
  DISPONIBLE: ['CONFIGURE', 'PRET', 'ACTIF', 'SUSPENDU', 'INDISPONIBLE', 'ARRETE'],
  INSTALLE: ['CONFIGURE', 'PRET', 'EN_ERREUR', 'ARRETE'],
  CONFIGURE: ['PRET', 'ACTIF', 'SUSPENDU', 'EN_ERREUR', 'ARRETE'],
  PRET: ['ACTIF', 'EN_ATTENTE', 'SUSPENDU', 'EN_ERREUR', 'INDISPONIBLE', 'ARRETE'],
  ACTIF: ['OCCUPE', 'EN_ATTENTE', 'PRET', 'SUSPENDU', 'EN_ERREUR', 'ARRETE'],
  OCCUPE: ['ACTIF', 'PRET', 'EN_ERREUR', 'EN_ATTENTE', 'ARRETE'],
  EN_ATTENTE: ['ACTIF', 'PRET', 'SUSPENDU', 'ARRETE', 'EN_ERREUR'],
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

// 14 source-backed sub-capabilities: implementation ownership/status mapping; canonical comparison matrix is in OrionMasterArchitecture.ts
export interface OrionSubCapability {
  id: number;
  label: string;
  owner: string;
  providedBy: 'orion_native' | 'hybrid_orion_qwen' | 'qwen_required';
  status: OrionCompletenessStatus;
}

export const OFFICIAL_14_SUB_CAPABILITIES: OrionSubCapability[] = [
  { id: 1, label: 'Compréhension du langage naturel', owner: 'OrionCore + TermuxQwenModelGateway', providedBy: 'hybrid_orion_qwen', status: 'PARTIELLEMENT_OPERATIONNEL' },
  { id: 2, label: 'Compréhension contextuelle', owner: 'OrionCore.boundConversation', providedBy: 'hybrid_orion_qwen', status: 'INTEGRE_ET_CONNECTE' },
  { id: 3, label: 'Reconnaissance des intentions et formulations', owner: 'OrionMasterAgent / OrionSpecializedDomains', providedBy: 'orion_native', status: 'CONSTRUIT_ET_TESTE' },
  { id: 4, label: 'Gestion des conversations longues', owner: 'OrionCore (fenêtre bornée 24 tours / 8000 car.)', providedBy: 'hybrid_orion_qwen', status: 'PARTIELLEMENT_OPERATIONNEL' },
  { id: 5, label: 'Raisonnement et résolution de problèmes', owner: 'OrionScienceEngine + OrionSpecializedDomains', providedBy: 'hybrid_orion_qwen', status: 'CONSTRUIT_ET_TESTE' },
  { id: 6, label: 'Analyse des situations complexes', owner: 'OrionMasterAgent (DAG séquentiel)', providedBy: 'hybrid_orion_qwen', status: 'CONSTRUIT_ET_TESTE' },
  { id: 7, label: 'Comparaison de plusieurs solutions', owner: 'economic_decision (MCDA pondéré)', providedBy: 'orion_native', status: 'CONSTRUIT_ET_TESTE' },
  { id: 8, label: 'Argumentation et explication', owner: 'TermuxQwenModelGateway (avec repli structuré)', providedBy: 'hybrid_orion_qwen', status: 'PARTIELLEMENT_OPERATIONNEL' },
  { id: 9, label: 'Détection des contradictions', owner: 'OrionIntelligentMemory', providedBy: 'orion_native', status: 'CONSTRUIT_ET_TESTE' },
  { id: 10, label: 'Autocorrection', owner: 'OrionMasterAgent (retry contrôlé) + validation', providedBy: 'orion_native', status: 'PARTIELLEMENT_OPERATIONNEL' },
  { id: 11, label: 'Réflexion adaptative', owner: 'equipment_hardware + OrionModelGatewayRouter', providedBy: 'orion_native', status: 'CONSTRUIT_ET_TESTE' },
  { id: 12, label: 'Questions de clarification', owner: 'TermuxQwenModelGateway / validation entrées', providedBy: 'hybrid_orion_qwen', status: 'PARTIELLEMENT_OPERATIONNEL' },
  { id: 13, label: 'Initiatives et suggestions pertinentes', owner: 'risk_continuity / equipment_hardware / sport_performance', providedBy: 'hybrid_orion_qwen', status: 'PARTIELLEMENT_OPERATIONNEL' },
  { id: 14, label: 'Gestion de demandes multiples', owner: 'OrionMasterAgent (décomposition multi-tâches)', providedBy: 'orion_native', status: 'CONSTRUIT_ET_TESTE' },
];

// 50 capability section structure; exact labels are restored in OrionMasterArchitecture.ts from the recovered source document.
export const FIFTY_CAPABILITIES_SECTIONS = [
  { code: 'A', label: 'Langage', range: '1–11', count: 11, exactDraftAvailable: true },
  { code: 'B', label: 'Conversation', range: '12–20', count: 9, exactDraftAvailable: true },
  { code: 'C', label: 'Raisonnement et résolution de problèmes', range: '21–32', count: 12, exactDraftAvailable: true },
  { code: 'D', label: 'Construction des réponses', range: '33–42', count: 10, exactDraftAvailable: true },
  { code: 'E', label: 'Intelligence adaptative', range: '43–50', count: 8, exactDraftAvailable: true },
] as const;

// Formal gap sheets (fiches de lacune) for inaccessible historical references
export interface OrionHistoricalGapSheet {
  id: string;
  reference: string;
  expectedLocation: string;
  status: 'RESSOURCE_ABSENTE' | 'NON_IMPLEMENTE';
  reason: string;
  mitigation: string;
  fabricatedContent: false;
}

export const OFFICIAL_HISTORICAL_GAP_SHEETS: OrionHistoricalGapSheet[] = [
  {
    id: 'gap-historical-32-domain-sources',
    reference: 'Sources historiques détaillées des 32 domaines principaux',
    expectedLocation: 'Fiches historiques originales et archives de conception',
    status: 'RESSOURCE_ABSENTE',
    reason: 'Les sources historiques originales ne sont pas retrouvées ; le catalogue de conception V1 est présent séparément.',
    mitigation: 'Conserver la provenance DESIGNED_IN_THIS_CHANGE et ne pas présenter les fiches V1 comme une transcription historique.',
    fabricatedContent: false,
  },
  {
    id: 'gap-termux-runtime',
    reference: 'Suite Python historique termux-runtime/ (686 tests)',
    expectedLocation: 'Ancienne branche ORION-ULTIMATE',
    status: 'RESSOURCE_ABSENTE',
    reason: 'Dossier absent du répertoire de travail.',
    mitigation: 'Passerelle active termux-widget/server/orion_termux_bridge.py couverte par 10 tests Python unittest.',
    fabricatedContent: false,
  },
  {
    id: 'gap-android-native',
    reference: 'Application Android native Kotlin / Keystore / ML Kit OCR',
    expectedLocation: 'android-app/',
    status: 'NON_IMPLEMENTE',
    reason: 'Hors périmètre du runtime Web / PWA / Termux.',
    mitigation: 'Compagnon Termux:Widget et sauvegarde chiffrée ORIONBK1 fournis.',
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
    adapter: 'OrionKiwixLibrary + lecteur ZIM local optionnel ; aucun serveur Kiwix requis',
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
  owner: string;
  interface: string;
  protocol: string;
  dataSchema: string;
  permissions: string[];
  dependencies: string[];
  timeoutMs: number | null;
  errorPolicy: string;
  fallback: string;
  testId: string;
  status: 'OK' | 'DEGRADE' | 'ABSENT' | 'BLOQUE' | 'PREPAREE';
  validationStatus: 'PENDING' | 'PASSED' | 'FAILED';
  detail: string;
  lastCheckedAtMillis: number;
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
  hasResourceGuard?: boolean;
  hasMainDomainCatalog?: boolean;
  executableMainDomains?: number;
  hasUnifiedMemoryFacade?: boolean;
  hasMemoryAccessRouted?: boolean;
  hasPrivateVaultEncryption?: boolean;
  hasMemoryMigrationIntegrity?: boolean;
  hasVaultBackupRecovery?: boolean;
  hasArchitectureDashboard?: boolean;
  hasGlobalAccessEnforcement?: boolean;
  hasGlobalLifecycle?: boolean;
}

export function verifyConnectionRegistry(probe: OrionConnectionProbe): OrionConnectionRecord[] {
  const now = Date.now();
  const connection = (
    record: Omit<OrionConnectionRecord, 'lastCheckedAtMillis' | 'validationStatus'>
  ): OrionConnectionRecord => ({ ...record, validationStatus: 'PENDING', lastCheckedAtMillis: now });

  const mainDomainCatalogAvailable = probe.hasMainDomainCatalog === true;
  const mainDomainExecutorsComplete = (probe.executableMainDomains ?? 0) >= 32;
  const domainStatus = mainDomainCatalogAvailable
    ? probe.hasDomains && mainDomainExecutorsComplete ? 'OK' : 'DEGRADE'
    : probe.hasDomains ? 'DEGRADE' : 'ABSENT';
  const memorySecurityComplete =
    probe.hasPrivateVaultEncryption === true &&
    probe.hasMemoryMigrationIntegrity === true &&
    probe.hasVaultBackupRecovery === true;
  const memorySecurityGaps = [
    probe.hasPrivateVaultEncryption === true ? '' : 'chiffrement au repos',
    probe.hasMemoryMigrationIntegrity === true ? '' : 'intégrité de migration',
    probe.hasVaultBackupRecovery === true ? '' : 'récupération chiffrée',
  ].filter(Boolean).join(', ');
  const memoryStatus = probe.hasMemorySpaces
    ? probe.hasUnifiedMemoryFacade === true && probe.hasMemoryAccessRouted === true && memorySecurityComplete
      ? 'OK'
      : 'DEGRADE'
    : 'ABSENT';
  const modelStatus = probe.modelReachable
    ? 'OK'
    : probe.bridgeReachable
      ? 'DEGRADE'
      : 'PREPAREE';

  return [
    connection({
      id: 'core-to-families',
      origin: 'CORE',
      destination: '8 familles fonctionnelles',
      owner: 'OrionCore / OrionArchitectureRegistry',
      interface: 'getArchitectureOverview()',
      protocol: 'Appel TypeScript interne',
      dataSchema: 'OrionFunctionalFamily[]',
      permissions: ['CORE_INTERNAL'],
      dependencies: ['OrionArchitectureRegistry'],
      timeoutMs: null,
      errorPolicy: 'Conserver le dernier registre valide et journaliser l’écart.',
      fallback: 'Catalogue architectural local',
      testId: 'architecture-registry.families',
      status: 'OK',
      detail: 'Les 8 familles sont chargées depuis le registre central.',
    }),
    connection({
      id: 'core-to-domains',
      origin: 'CORE',
      destination: '32 domaines principaux et 10 domaines spécialisés',
      owner: 'OrionCore / OrionSpecializedDomainEngine',
      interface: 'getMainDomainRuntimeContract() / listSpecializedDomains() / invokeDomain() / executeDomainPipeline()',
      protocol: 'Appels TypeScript typés ; retour IDLE garanti pour les domaines spécialisés',
      dataSchema: 'OrionMainDomainRuntimeContract / OrionSpecializedDomainDescriptor / OrionDomainResult',
      permissions: ['CORE_INTERNAL', 'DOMAIN_PERMISSION_CHECK'],
      dependencies: ['OrionSpecializedDomainEngine', 'OrionArchitectureRuntime', 'OrionMasterArchitecture'],
      timeoutMs: null,
      errorPolicy: 'Isoler l’erreur du domaine et conserver CORE disponible.',
      fallback: 'Thoth déterministe et réponses CORE autonomes',
      testId: 'core.specialized-domain-routing',
      status: domainStatus,
      detail: mainDomainCatalogAvailable
        ? probe.hasDomains
          ? 'Les 10 domaines spécialisés disposent de handlers ; les 32 domaines principaux sont catalogués et contractualisés, mais aucun exécuteur principal n’est encore déclaré raccordé.'
          : 'Les 32 domaines principaux sont catalogués, mais le moteur des 10 domaines spécialisés est absent et les exécuteurs principaux restent à raccorder.'
        : probe.hasDomains
          ? 'Les 10 domaines spécialisés disposent de handlers ; la disponibilité du catalogue des 32 domaines principaux n’est pas confirmée par ce contrôle.'
          : 'Catalogue principal et moteur spécialisé non détectés.',
    }),
    connection({
      id: 'core-to-groups',
      origin: 'CORE',
      destination: '12 groupes transversaux A/B/C',
      owner: 'OrionCore / OrionTransversalGroupsManager',
      interface: 'activateTransversalGroup() / suspendTransversalGroup()',
      protocol: 'Gestionnaire d’état avec consentement explicite pour les capteurs',
      dataSchema: 'OrionTransversalGroup / OrionSensorState',
      permissions: ['CORE_INTERNAL', 'EXPLICIT_SENSOR_CONSENT'],
      dependencies: ['OrionTransversalGroupsManager', 'OrionLifecycleManager'],
      timeoutMs: null,
      errorPolicy: 'Refuser l’activation non autorisée ; préserver les groupes A.',
      fallback: 'Groupes A disponibles, B en veille, C suspendus',
      testId: 'core.transversal-group-governance',
      status: probe.hasGroups ? 'OK' : 'ABSENT',
      detail: probe.hasGroups
        ? '12 groupes raccordés ; les groupes A ne peuvent pas être suspendus et les capteurs restent OFF par défaut.'
        : 'Gestionnaire transversal absent.',
    }),
    connection({
      id: 'domains-to-groups',
      origin: 'Domaines spécialisés',
      destination: 'Groupes transversaux',
      owner: 'OrionCore.invokeDomain()',
      interface: 'Activation temporaire du groupe 9 puis suspension dans finally',
      protocol: 'Appel interne séquentiel',
      dataSchema: 'OrionDomainContext / OrionDomainResult',
      permissions: ['DOMAIN_PERMISSION_CHECK'],
      dependencies: ['OrionSpecializedDomainEngine', 'OrionTransversalGroupsManager'],
      timeoutMs: null,
      errorPolicy: 'Le groupe est remis en veille même si le domaine échoue.',
      fallback: 'Refus sûr si le groupe spécialisé est indisponible',
      testId: 'core.domain-group-lifecycle',
      status: probe.hasDomains && probe.hasGroups ? 'DEGRADE' : 'ABSENT',
      detail: 'Les invocations spécialisées activent temporairement le groupe 9 et le remettent au repos ; la sélection des groupes requis par chaque domaine n’est pas encore intégrée.',
    }),
    connection({
      id: 'domains-to-domains',
      origin: 'Domaines spécialisés',
      destination: 'Autres domaines spécialisés',
      owner: 'OrionMasterAgent / OrionCore',
      interface: 'Plan de mission DAG et résultats de dépendances',
      protocol: 'Pipeline CORE séquentiel avec dépendances explicites et mapping typé des résultats',
      dataSchema: 'OrionDomainPipelineStep / OrionDomainPipelineResult',
      permissions: ['CORE_INTERNAL', 'DOMAIN_PERMISSION_CHECK'],
      dependencies: ['OrionMasterAgent', 'OrionSpecializedDomainEngine'],
      timeoutMs: null,
      errorPolicy: 'Ne pas exécuter les étapes dépendantes après échec amont.',
      fallback: 'Exécuter uniquement les étapes indépendantes validées',
      testId: 'core.domain-pipeline-dependencies',
      status: 'DEGRADE',
      detail: 'CORE peut chaîner les domaines spécialisés séquentiellement ; le pipeline DAG n’est pas encore étendu aux 32 domaines principaux, dont les exécuteurs restent à raccorder.',
    }),
    connection({
      id: 'domains-to-tools',
      origin: 'Domaines et capacités',
      destination: 'Outils locaux et recherche documentaire',
      owner: 'OrionSpecializedDomainEngine / OrionUnifiedSearchEngine / OrionRagIndex',
      interface: 'Fonctions déterministes, recherche locale et adaptateur de recherche',
      protocol: 'Appels locaux ; HTTPS uniquement lorsque la recherche externe est autorisée',
      dataSchema: 'OrionKnowledgeItem / entrées typées des domaines',
      permissions: ['READ_FILES', 'NETWORK_CONSENT'],
      dependencies: ['OrionUnifiedSearchEngine', 'OrionRagIndex', 'OrionDocumentParser'],
      timeoutMs: 15000,
      errorPolicy: 'Ignorer l’outil indisponible et poursuivre avec les ressources locales.',
      fallback: 'Thoth et documents indexés localement',
      testId: 'search.local-and-consent-gate',
      status: probe.externalSearchEnabled ? 'OK' : 'BLOQUE',
      detail: probe.externalSearchEnabled
        ? 'Outils locaux raccordés ; recherche distante autorisée par préférence.'
        : 'Les outils locaux restent disponibles ; la recherche distante est bloquée par préférence.',
    }),
    connection({
      id: 'domains-to-engines',
      origin: 'Domaines spécialisés',
      destination: 'Moteurs Thoth et Qwen',
      owner: 'OrionCore / OrionScienceEngine / OrionModelGatewayRouter',
      interface: 'Calcul déterministe et passerelle de génération',
      protocol: 'Appel local typé ; Qwen facultatif pour analyse approfondie',
      dataSchema: 'OrionModelRequest / OrionModelResult / OrionDomainResult',
      permissions: ['CORE_INTERNAL'],
      dependencies: ['OrionScienceEngine', 'OrionModelGatewayRouter'],
      timeoutMs: 30000,
      errorPolicy: 'Repli déterministe CORE ; ne pas présenter une analyse Qwen non exécutée.',
      fallback: 'Thoth et fonctions déterministes du domaine',
      testId: 'core.engine-fallback',
      status: probe.modelReachable ? 'OK' : 'DEGRADE',
      detail: probe.modelReachable
        ? 'Moteurs déterministes et passerelle modèle disponibles.'
        : 'Thoth et fonctions déterministes disponibles ; l’analyse approfondie via Qwen est indisponible.',
    }),
    connection({
      id: 'engines-to-adapters',
      origin: 'Moteurs d’intelligence',
      destination: 'Adaptateurs locaux et services externes',
      owner: 'OrionModelGatewayRouter / TermuxQwenModelGateway',
      interface: 'OrionModelGateway.generate()',
      protocol: 'HTTP loopback avec jeton Bearer ; aucune exposition publique requise',
      dataSchema: 'OrionModelRequest / OrionModelResult',
      permissions: ['LOOPBACK_ONLY', 'BEARER_TOKEN'],
      dependencies: ['TermuxQwenModelGateway', 'llama-server'],
      timeoutMs: 30000,
      errorPolicy: 'Cooldown des passerelles défaillantes puis repli sur le CORE.',
      fallback: 'Mode CORE autonome sans LLM',
      testId: 'model-router.failover-and-cooldown',
      status: modelStatus,
      detail: probe.modelReachable
        ? 'Adaptateur et moteur Qwen joignables.'
        : probe.bridgeReachable
          ? 'Adaptateur joignable, moteur Qwen indisponible.'
          : 'Adaptateur présent dans le logiciel ; runtime Termux non détecté, connexion préparée.',
    }),
    connection({
      id: 'memory-to-core',
      origin: '6 espaces mémoire',
      destination: 'CORE',
      owner: 'OrionMemorySpacesManager / OrionIntelligentMemory',
      interface: 'listPolicies() / bindBackend() / searchSpace() / record() avec consentement',
      protocol: 'Appels locaux typés ; coffre privé isolé',
      dataSchema: 'OrionMemorySpacePolicy / OrionKnowledgeItem / OrionMemoryFact',
      permissions: ['READ_MEMORY', 'WRITE_MEMORY', 'PRIVATE_VAULT_AUTH'],
      dependencies: ['OrionMemorySpacesManager', 'OrionIntelligentMemory'],
      timeoutMs: null,
      errorPolicy: 'Mode dégradé sans mémoire ; aucune injection du coffre privé dans le LLM.',
      fallback: 'Conversation sans mémoire personnelle',
      testId: 'memory.spaces-isolation-and-consent',
      status: memoryStatus,
      detail: probe.hasMemorySpaces
        ? probe.hasUnifiedMemoryFacade && probe.hasMemoryAccessRouted
          ? memorySecurityComplete
            ? `Six espaces mémoire et chemins d'accès raccordés à CORE ; mémoire personnelle ${probe.personalMemoryEnabled ? 'autorisée' : 'en pause'} ; chiffrement, migration et récupération du coffre vérifiés.`
            : `Accès mémoire routés par CORE ; mémoire personnelle ${probe.personalMemoryEnabled ? 'autorisée' : 'en pause'} ; preuves manquantes : ${memorySecurityGaps}.`
          : probe.hasUnifiedMemoryFacade
            ? `Façade mémoire présente, mais tous les chemins d'accès ne sont pas encore centralisés ; mémoire personnelle ${probe.personalMemoryEnabled ? 'autorisée' : 'en pause'} ; coffre exclu du LLM et de la recherche externe.`
            : `Six politiques mémoire présentes, mais les backends restent répartis entre plusieurs gestionnaires ; mémoire personnelle ${probe.personalMemoryEnabled ? 'autorisée' : 'en pause'} ; coffre exclu du LLM et de la recherche externe.`
        : 'Gestionnaire mémoire absent.',
    }),
    connection({
      id: 'ui-to-core',
      origin: 'Interface Web PWA',
      destination: 'CORE',
      owner: 'App.tsx / IntelligenceView / vues fonctionnelles',
      interface: 'Callbacks React typés et snapshots de supervision',
      protocol: 'Appels locaux dans le processus UI',
      dataSchema: 'OrionAssistantReply / OrionSupervisionSnapshot / OrionDomainResult',
      permissions: ['USER_SESSION'],
      dependencies: ['OrionCore', 'OrionLifecycleManager'],
      timeoutMs: null,
      errorPolicy: 'Afficher l’état réel et notifier les erreurs sans simuler un succès.',
      fallback: 'Fonctions locales disponibles et état de diagnostic',
      testId: 'ui.core.control-plane',
      status: probe.hasArchitectureDashboard === false ? 'DEGRADE' : 'OK',
      detail: probe.hasArchitectureDashboard === false
        ? 'La messagerie et les vues fonctionnelles appellent CORE ; le tableau de bord architectural unifié et ses états détaillés restent à intégrer.'
        : 'La messagerie et le tableau d’architecture sont raccordés à CORE ; les états observés sont affichés sans simuler les exécutions manquantes.',
    }),
    connection({
      id: 'security-to-operations',
      origin: 'Sécurité et gouvernance',
      destination: 'Opérations protégées',
      owner: 'OrionCore / OrionApiAdapter / OrionDataBackup',
      interface: 'Vérification des permissions, consentements et confirmations',
      protocol: 'Validation stricte, loopback/HTTPS et sauvegarde chiffrée ORIONBK1',
      dataSchema: 'OrionCapabilityPermission / OrionActionAuthorization',
      permissions: ['EXPLICIT_CONSENT', 'AUTHENTICATION_WHEN_REQUIRED'],
      dependencies: ['OrionApiAdapter', 'OrionDataBackup', 'OrionMemorySpacesManager'],
      timeoutMs: null,
      errorPolicy: 'Refus par défaut des opérations privées ou irréversibles non autorisées.',
      fallback: 'Mode lecture seule ou refus sûr',
      testId: 'security.authorization-and-private-data',
      status: probe.hasBackupSupport && probe.hasGlobalAccessEnforcement === true ? 'OK' : 'DEGRADE',
      detail: probe.hasGlobalAccessEnforcement === true
        ? 'Contrôles d’accès globaux raccordés ; disponibilité de la sauvegarde signalée séparément.'
        : 'Contrats de permission et protections présents ; application uniforme à tous les points d’entrée non démontrée.',
    }),
    connection({
      id: 'resource-guard-to-components',
      origin: 'Gestionnaire de ressources',
      destination: 'Composants CORE, groupes et moteurs',
      owner: 'OrionResourceGuard / OrionCore',
      interface: 'evaluateCurrentResources() / applyResourcePolicy()',
      protocol: 'Évaluation locale et suspension/réactivation réversible des groupes non vitaux',
      dataSchema: 'ResourceSnapshot / ResourceEvaluation',
      permissions: ['CORE_INTERNAL'],
      dependencies: ['OrionResourceGuard', 'OrionTransversalGroupsManager', 'OrionLifecycleManager'],
      timeoutMs: null,
      errorPolicy: 'Préserver CORE et les groupes A ; ne jamais réactiver automatiquement le groupe capteur 7.',
      fallback: 'Mode dégradé sûr et fonctions locales légères',
      testId: 'resource-guard.policy-and-restoration',
      status: probe.hasResourceGuard === false ? 'ABSENT' : probe.hasGlobalLifecycle === true ? 'OK' : 'DEGRADE',
      detail: probe.hasGlobalLifecycle === true
        ? 'Le cycle de vie global est raccordé aux composants et le garde-fou applique les transitions réversibles.'
        : 'Le garde-fou de ressources existe ; son raccordement au cycle de vie de tous les domaines, mémoires, adaptateurs et vues reste incomplet.',
    }),
  ];
}
