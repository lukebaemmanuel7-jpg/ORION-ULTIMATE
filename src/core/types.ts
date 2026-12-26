export type OrionThemeId = 'JARVIS' | 'FUTURISTE' | 'MINIMALISTE' | 'PERSONNALISE';

export type OrionPageId =
  | 'ACCUEIL'
  | 'MESSAGERIE'
  | 'ATELIER'
  | 'REUNION'
  | 'VOIX'
  | 'INTELLIGENCE'
  | 'MEMOIRE'
  | 'TACHES'
  | 'MODULES'
  | 'MASTER_AGENT'
  | 'AGENTS'
  | 'PROFIL'
  | 'VAULT'
  | 'SYNC'
  | 'PARAMETRES';

export type OrionTaskPriority = 'low' | 'medium' | 'high';
export type OrionTaskStatus = 'pending' | 'in_progress' | 'completed' | 'cancelled';

export interface OrionPersonalTask {
  id: string;
  title: string;
  notes: string;
  priority: OrionTaskPriority;
  status: OrionTaskStatus;
  dueAtMillis: number | null;
  reminderLabel: string | null;
  createdAtMillis: number;
  updatedAtMillis: number;
}

export interface OrionMissionHistoryEntry {
  id: string;
  request: string;
  success: boolean;
  cancelled: boolean;
  errorCode: string | null;
  executionOrder: string[];
  timestampMillis: number;
}

export interface OrionThemeMeta {
  id: OrionThemeId;
  label: string;
  description: string;
  accent: string;
  background: string;
  panel: string;
  isLight: boolean;
}

export const ORION_THEMES: OrionThemeMeta[] = [
  {
    id: 'JARVIS',
    label: 'JARVIS',
    description: 'Obsidienne & cyan tactique',
    accent: '#00BEFF',
    background: '#050505',
    panel: '#0C1B30',
    isLight: false,
  },
  {
    id: 'FUTURISTE',
    label: 'FUTURISTE',
    description: 'Violet nocturne',
    accent: '#B45AFF',
    background: '#110C1E',
    panel: '#251739',
    isLight: false,
  },
  {
    id: 'MINIMALISTE',
    label: 'MINIMALISTE',
    description: 'Clair émeraude',
    accent: '#28B478',
    background: '#F5F7FA',
    panel: '#FFFFFF',
    isLight: true,
  },
  {
    id: 'PERSONNALISE',
    label: 'PERSONNALISE',
    description: 'Ambre sombre',
    accent: '#FF9628',
    background: '#191419',
    panel: '#30232A',
    isLight: false,
  },
];

export enum OrionTurnRole {
  USER = 'USER',
  ASSISTANT = 'ASSISTANT',
}

export interface OrionConversationTurn {
  role: OrionTurnRole;
  content: string;
}

export interface OrionKnowledgeItem {
  id?: string;
  title: string;
  content: string;
  source?: string | null;
  createdAtMillis?: number;
}

export interface OrionModelRequest {
  userMessage: string;
  conversation: OrionConversationTurn[];
  memories: OrionKnowledgeItem[];
  knowledge: OrionKnowledgeItem[];
  languageHint?: string;
  maxOutputCharacters?: number;
}

export interface OrionModelResult {
  answer: string;
  provider: string;
  model?: string | null;
}

export enum OrionReplyState {
  MODEL_ANSWER = 'MODEL_ANSWER',
  MODEL_UNAVAILABLE = 'MODEL_UNAVAILABLE',
  PROVIDER_ERROR = 'PROVIDER_ERROR',
  EMPTY_INPUT = 'EMPTY_INPUT',
}

export interface OrionAssistantReply {
  text: string;
  state: OrionReplyState;
  provider?: string | null;
  model?: string | null;
  references: OrionKnowledgeItem[];
}

export interface OrionModelGateway {
  generate(request: OrionModelRequest): Promise<OrionModelResult | null>;
}

export interface OrionSearchProvider {
  id: string;
  label: string;
  search(query: string, limit: number, signal?: AbortSignal): Promise<OrionKnowledgeItem[]>;
}

export type OrionMemoryScope = 'personal' | 'mission';

export interface OrionMemoryFact {
  id: string;
  subject: string;
  predicate: string;
  value: string;
  content: string;
  source: string;
  createdAtMillis: number;
  confidence: number;
  tags: string[];
  scope?: OrionMemoryScope;
}

export enum OrionMemoryRelation {
  NEW = 'NEW',
  DUPLICATE = 'DUPLICATE',
  CONTRADICTION = 'CONTRADICTION',
}

export interface OrionMemoryWriteResult {
  relation: OrionMemoryRelation;
  storedFact: OrionMemoryFact;
  conflictingFactIds: string[];
}

export interface OrionMemoryHit {
  fact: OrionMemoryFact;
  score: number;
  semantic: boolean;
}

export interface OrionAgentTask {
  id: string;
  agentId: string;
  instruction: string;
  dependsOn?: string[];
}

export interface OrionAgentPlan {
  tasks: OrionAgentTask[];
}

/** Context assembled and permission-filtered by CORE; specialists receive data, never repository access. */
export interface OrionAgentSharedContext {
  readonly conversation: readonly OrionConversationTurn[];
  readonly personalMemories: readonly OrionKnowledgeItem[];
  readonly operationalMemories: readonly OrionKnowledgeItem[];
  readonly knowledge: readonly OrionKnowledgeItem[];
}

export interface OrionAgentTaskContext {
  originalRequest: string;
  task: OrionAgentTask;
  dependencyResults: Record<string, OrionAgentTaskResult>;
  sharedContext?: OrionAgentSharedContext;
  signal?: AbortSignal;
}

export interface OrionAgentTaskOutcome {
  success: boolean;
  content: string;
  retryable?: boolean;
  artifacts?: OrionKnowledgeItem[];
}

export type OrionSpecialistAgent = (context: OrionAgentTaskContext) => Promise<OrionAgentTaskOutcome>;

export enum OrionAgentTaskState {
  SUCCESS = 'SUCCESS',
  FAILED = 'FAILED',
  SKIPPED = 'SKIPPED',
}

export interface OrionAgentTaskResult {
  taskId: string;
  agentId: string;
  state: OrionAgentTaskState;
  content: string;
  attempts: number;
  errorCode?: string | null;
  artifacts: OrionKnowledgeItem[];
}

export interface OrionMasterAgentResult {
  success: boolean;
  taskResults: Record<string, OrionAgentTaskResult>;
  executionOrder: string[];
  errorCode?: string | null;
}

export interface OrionRuntimeProfile {
  totalRamBytes: number | null;
  availableRamBytes: number | null;
  availableStorageBytes: number | null;
  cpuCores: number;
  supportedAbis: string[];
  batteryPercent: number | null;
  networkAvailable: boolean;
  userAgent: string;
}

export interface OrionModelRequirements {
  minimumAvailableRamBytes: number;
  minimumAvailableStorageBytes: number;
  minimumCpuCores: number;
  requiredAbi?: string | null;
  requiresNetwork: boolean;
  localOnly: boolean;
  preferred: boolean;
}

export interface OrionModelCandidateFit {
  candidateId: string;
  eligible: boolean;
  score: number;
  reasons: string[];
}

export interface OrionModelCandidateHealth {
  consecutiveFailures: number;
  coolingDown: boolean;
  retryAtMillis: number | null;
}

export enum OrionCapabilityPermission {
  READ_MEMORY = 'READ_MEMORY',
  WRITE_MEMORY = 'WRITE_MEMORY',
  READ_FILES = 'READ_FILES',
  WRITE_FILES = 'WRITE_FILES',
  NETWORK = 'NETWORK',
  MICROPHONE = 'MICROPHONE',
  CAMERA = 'CAMERA',
  DEVICE_ACTION = 'DEVICE_ACTION',
  EXTERNAL_ACCOUNT = 'EXTERNAL_ACCOUNT',
}

export interface OrionCapabilityDescriptor {
  id: string;
  title: string;
  description: string;
  requiredPermissions: OrionCapabilityPermission[];
  destructive: boolean;
  granted: boolean;
}

export interface OrionRuntimeSnapshot {
  bridgeReachable: boolean;
  modelReachable: boolean;
  ready: boolean;
  detail: string;
  checkedAtMillis: number;
}

export enum AuthorityStorageStatus {
  NOT_PROVISIONED = 'NOT_PROVISIONED',
  VALID = 'VALID',
  INVALID = 'INVALID',
}

export interface AuthorityAnchorSnapshot {
  rootFingerprintSha256: string;
  manifestVersion: number;
  manifestDigestSha256: string;
  approvedAtMillis: number;
}

export interface OrionPreferences {
  theme: OrionThemeId;
  termuxAutoStart: boolean;
  personalMemoryEnabled: boolean;
  externalSearchEnabled: boolean;
  termuxBridgeToken: string;
  termuxRuntimeId: string;
  authorityAnchor: AuthorityAnchorSnapshot | null;
  authorityAnchorStatus: AuthorityStorageStatus;
}

export type BackupConflictPolicy = 'REJECT_EXISTING' | 'KEEP_EXISTING' | 'REPLACE_EXISTING';
