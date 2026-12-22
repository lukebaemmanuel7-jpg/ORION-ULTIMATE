import { OrionApiAdapter } from './OrionApiAdapter';
import {
  AuthorityStorageStatus,
  OrionCapabilityDescriptor,
  OrionCapabilityPermission,
  OrionKnowledgeItem,
  OrionMemoryFact,
  OrionMissionHistoryEntry,
  OrionModelGateway,
  OrionModelRequest,
  OrionModelResult,
  OrionPersonalTask,
  OrionPreferences,
  OrionRuntimeProfile,
  OrionRuntimeSnapshot,
} from './types';

const KEYS = {
  preferences: 'orion.preferences.v1',
  memories: 'orion.memory.facts.v1',
  knowledge: 'orion.knowledge.items.v1',
  history: 'orion.conversations.history.v1',
  tasks: 'orion.tasks.v1',
  missions: 'orion.missions.history.v1',
};

export const DEFAULT_PREFERENCES: OrionPreferences = {
  theme: 'JARVIS',
  termuxAutoStart: false,
  personalMemoryEnabled: true,
  externalSearchEnabled: true,
  termuxBridgeToken: '',
  termuxRuntimeId: '',
  authorityAnchor: null,
  authorityAnchorStatus: AuthorityStorageStatus.NOT_PROVISIONED,
};

const VALID_THEMES = new Set(['JARVIS', 'FUTURISTE', 'MINIMALISTE', 'PERSONNALISE']);

export function loadPreferences(): OrionPreferences {
  try {
    const raw = localStorage.getItem(KEYS.preferences);
    if (!raw) return { ...DEFAULT_PREFERENCES };
    const parsed: unknown = JSON.parse(raw);
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
      return { ...DEFAULT_PREFERENCES };
    }
    const obj = parsed as Record<string, unknown>;
    const theme =
      typeof obj.theme === 'string' && VALID_THEMES.has(obj.theme)
        ? (obj.theme as OrionPreferences['theme'])
        : DEFAULT_PREFERENCES.theme;
    const rawAnchor = obj.authorityAnchor;
    let authorityAnchor: OrionPreferences['authorityAnchor'] = null;
    if (rawAnchor && typeof rawAnchor === 'object' && !Array.isArray(rawAnchor)) {
      const a = rawAnchor as Record<string, unknown>;
      if (
        typeof a.rootFingerprintSha256 === 'string' &&
        isValidSha256Hex(a.rootFingerprintSha256)
      ) {
        authorityAnchor = {
          rootFingerprintSha256: a.rootFingerprintSha256.trim().toLowerCase(),
          manifestVersion:
            typeof a.manifestVersion === 'number' && Number.isFinite(a.manifestVersion)
              ? a.manifestVersion
              : 0,
          manifestDigestSha256:
            typeof a.manifestDigestSha256 === 'string' ? a.manifestDigestSha256 : '',
          approvedAtMillis:
            typeof a.approvedAtMillis === 'number' && Number.isFinite(a.approvedAtMillis)
              ? a.approvedAtMillis
              : Date.now(),
        };
      }
    }
    return {
      theme,
      termuxAutoStart:
        typeof obj.termuxAutoStart === 'boolean'
          ? obj.termuxAutoStart
          : DEFAULT_PREFERENCES.termuxAutoStart,
      externalSearchEnabled:
        typeof obj.externalSearchEnabled === 'boolean'
          ? obj.externalSearchEnabled
          : DEFAULT_PREFERENCES.externalSearchEnabled,
      personalMemoryEnabled:
        typeof obj.personalMemoryEnabled === 'boolean'
          ? obj.personalMemoryEnabled
          : DEFAULT_PREFERENCES.personalMemoryEnabled,
      termuxBridgeToken:
        typeof obj.termuxBridgeToken === 'string' ? obj.termuxBridgeToken.trim() : '',
      termuxRuntimeId:
        typeof obj.termuxRuntimeId === 'string' ? obj.termuxRuntimeId.trim() : '',
      authorityAnchor,
      authorityAnchorStatus: authorityAnchor
        ? AuthorityStorageStatus.VALID
        : AuthorityStorageStatus.NOT_PROVISIONED,
    };
  } catch {
    return { ...DEFAULT_PREFERENCES };
  }
}

export function savePreferences(prefs: OrionPreferences): void {
  localStorage.setItem(KEYS.preferences, JSON.stringify(prefs));
}

export function loadMemoryFacts(): OrionMemoryFact[] {
  try {
    const raw = localStorage.getItem(KEYS.memories);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

export function saveMemoryFacts(facts: OrionMemoryFact[]): void {
  localStorage.setItem(KEYS.memories, JSON.stringify(facts));
}

export function loadKnowledgeItems(): OrionKnowledgeItem[] {
  try {
    const raw = localStorage.getItem(KEYS.knowledge);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

export function saveKnowledgeItems(items: OrionKnowledgeItem[]): void {
  localStorage.setItem(KEYS.knowledge, JSON.stringify(items));
}

export function loadConversationHistory(maxItems = 200): string[] {
  try {
    const raw = localStorage.getItem(KEYS.history);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed.slice(-maxItems) : [];
  } catch {
    return [];
  }
}

export function saveConversationHistory(history: string[], maxItems = 200): void {
  localStorage.setItem(KEYS.history, JSON.stringify(history.slice(-maxItems)));
}

export function loadPersonalTasks(): OrionPersonalTask[] {
  try {
    const raw = localStorage.getItem(KEYS.tasks);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

export function savePersonalTasks(tasks: OrionPersonalTask[]): void {
  localStorage.setItem(KEYS.tasks, JSON.stringify(tasks));
}

export function loadMissionHistory(maxItems = 30): OrionMissionHistoryEntry[] {
  try {
    const raw = localStorage.getItem(KEYS.missions);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed.slice(-maxItems) : [];
  } catch {
    return [];
  }
}

export function saveMissionHistory(entries: OrionMissionHistoryEntry[], maxItems = 30): void {
  localStorage.setItem(KEYS.missions, JSON.stringify(entries.slice(-maxItems)));
}

export function isValidTermuxBridgeToken(token: string): boolean {
  if (!/^[A-Za-z0-9_-]{43}$/.test(token)) return false;
  try {
    const base64 = token.replace(/-/g, '+').replace(/_/g, '/') + '=';
    const decoded = atob(base64);
    if (decoded.length !== 32) return false;
    const reencoded = btoa(decoded).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
    return reencoded === token;
  } catch {
    return false;
  }
}

export function isValidSha256Hex(value: string): boolean {
  return /^[0-9a-f]{64}$/.test(value.trim().toLowerCase());
}

/**
 * Measures real browser environment resources without inventing metrics.
 */
export async function probeRuntimeProfile(bridgeToken = ''): Promise<OrionRuntimeProfile> {
  const nav = navigator as Navigator & { deviceMemory?: number };
  const totalRamBytes =
    typeof nav.deviceMemory === 'number' ? nav.deviceMemory * 1024 * 1024 * 1024 : null;

  let availableStorageBytes: number | null = null;
  if (navigator.storage && typeof navigator.storage.estimate === 'function') {
    try {
      const est = await navigator.storage.estimate();
      if (typeof est.quota === 'number' && typeof est.usage === 'number') {
        availableStorageBytes = Math.max(0, est.quota - est.usage);
      }
    } catch {
      availableStorageBytes = null;
    }
  }

  let batteryPercent: number | null = null;
  const navWithBattery = navigator as Navigator & {
    getBattery?: () => Promise<{ level: number }>;
  };
  if (typeof navWithBattery.getBattery === 'function') {
    try {
      const battery = await navWithBattery.getBattery();
      batteryPercent = Math.round(battery.level * 100);
    } catch {
      batteryPercent = null;
    }
  }

  let termuxTelemetry: Awaited<ReturnType<OrionApiAdapter['getDeviceTelemetry']>> | null = null;
  if (bridgeToken.trim()) {
    const adapter = new OrionApiAdapter({ tokenProvider: () => bridgeToken });
    termuxTelemetry = await adapter.getDeviceTelemetry(7000);
  }
  const device = termuxTelemetry?.ok ? termuxTelemetry.data : null;
  const termuxTotalRam = device?.memory.totalMb != null ? device.memory.totalMb * 1024 * 1024 : null;
  const termuxAvailableRam = device?.memory.availableMb != null ? device.memory.availableMb * 1024 * 1024 : null;
  const termuxStorageFree = device?.storage.freeMb != null ? device.storage.freeMb * 1024 * 1024 : null;

  return {
    totalRamBytes: termuxTotalRam ?? totalRamBytes,
    availableRamBytes: termuxAvailableRam,
    availableStorageBytes,
    cpuCores: device?.cpuCores ?? navigator.hardwareConcurrency ?? 1,
    supportedAbis: device?.android.abi ? [device.android.abi] : ['web'],
    batteryPercent: device?.battery.available && device.battery.percentage != null
      ? device.battery.percentage
      : batteryPercent,
    networkAvailable: navigator.onLine,
    userAgent: navigator.userAgent,
    androidModel: device?.android.model ?? null,
    androidVersion: device?.android.androidVersion ?? null,
    batteryTemperatureCelsius: device?.battery.temperatureCelsius ?? null,
    thermalZones: device?.thermal.zones ?? [],
    termuxStorageFreeBytes: termuxStorageFree,
    termuxTelemetryAvailable: device !== null,
  };
}

/**
 * Probes the optional local Qwen / Termux bridge on localhost:8080 through the typed OrionApiAdapter.
 */
export async function inspectLocalRuntime(bridgeToken: string): Promise<OrionRuntimeSnapshot> {
  const checkedAtMillis = Date.now();
  const adapter = new OrionApiAdapter({ tokenProvider: () => bridgeToken });
  const result = await adapter.checkHealth(1600);

  if (result.ok) {
    return {
      bridgeReachable: true,
      modelReachable: result.data.modelReady,
      ready: result.data.modelReady,
      detail: result.data.modelReady
        ? 'Passerelle locale Qwen / Termux accessible sur localhost:8080.'
        : 'Passerelle détectée mais le modèle Qwen ne répond pas. CORE Web autonome.',
      checkedAtMillis,
    };
  }

  if (
    result.errorCode === 'HTTP_ERROR' ||
    result.errorCode === 'UNAUTHORIZED' ||
    result.errorCode === 'FORBIDDEN'
  ) {
    return {
      bridgeReachable: true,
      modelReachable: false,
      ready: false,
      detail: `${result.message} CORE Web autonome.`,
      checkedAtMillis,
    };
  }

  return {
    bridgeReachable: false,
    modelReachable: false,
    ready: false,
    detail:
      'Passerelle locale localhost:8080 non détectée. CORE ORION autonome actif dans le navigateur.',
    checkedAtMillis,
  };
}

/**
 * Real gateway adapter for an optional local Qwen / llama.cpp OpenAI-compatible server on localhost:8080.
 */
export class TermuxQwenModelGateway implements OrionModelGateway {
  private readonly adapter: OrionApiAdapter;

  constructor(bridgeTokenProvider: () => string) {
    this.adapter = new OrionApiAdapter({ tokenProvider: bridgeTokenProvider });
  }

  async generate(request: OrionModelRequest): Promise<OrionModelResult | null> {
    const result = await this.adapter.generateChat(request, 180000);
    return result.ok ? result.data : null;
  }
}

export function getRegisteredCapabilities(
  hasMicrophone: boolean,
  externalSearchEnabled = true
): OrionCapabilityDescriptor[] {
  return [
    {
      id: 'runtime.profile',
      title: 'Profil système',
      description: 'Expose les ressources mesurées du navigateur (CPU, mémoire, stockage, réseau).',
      requiredPermissions: [],
      destructive: false,
      granted: true,
    },
    {
      id: 'model.router.diagnostics',
      title: 'Diagnostic du routeur IA',
      description: "Consulte l'état de santé et les périodes de refroidissement des passerelles modèle.",
      requiredPermissions: [],
      destructive: false,
      granted: true,
    },
    {
      id: 'knowledge.read',
      title: 'Lecture des connaissances',
      description: 'Recherche et liste les documents importés et résultats Web conservés localement.',
      requiredPermissions: [OrionCapabilityPermission.READ_FILES],
      destructive: false,
      granted: true,
    },
    {
      id: 'knowledge.write',
      title: 'Import de documents',
      description: 'Ajoute des documents texte, Markdown, CSV, JSON, XML, DOCX, XLSX ou PPTX.',
      requiredPermissions: [OrionCapabilityPermission.WRITE_FILES],
      destructive: false,
      granted: true,
    },
    {
      id: 'memory.read',
      title: 'Lecture de la mémoire structurée',
      description: 'Recherche dans les faits utilisateur mémorisés et détecte les contradictions.',
      requiredPermissions: [OrionCapabilityPermission.READ_MEMORY],
      destructive: false,
      granted: true,
    },
    {
      id: 'memory.write',
      title: 'Écriture en mémoire structurée',
      description: 'Enregistre des informations explicites avec horodatage et source.',
      requiredPermissions: [OrionCapabilityPermission.WRITE_MEMORY],
      destructive: false,
      granted: true,
    },
    {
      id: 'search.web',
      title: 'Recherche distante Wikipédia FR',
      description: "Interroge l'API publique de Wikipédia en français avec mise en cache locale.",
      requiredPermissions: [OrionCapabilityPermission.NETWORK],
      destructive: false,
      granted: navigator.onLine && externalSearchEnabled,
    },
    {
      id: 'tasks.manage',
      title: 'Tâches personnelles et échéances',
      description: 'Gère les tâches locales avec priorités, rappels et statistiques séparées des missions.',
      requiredPermissions: [OrionCapabilityPermission.WRITE_MEMORY],
      destructive: false,
      granted: true,
    },
    {
      id: 'science.deterministic',
      title: 'Calcul scientifique déterministe (Thoth)',
      description: 'Arithmétique sûre, statistiques descriptives et conversions sans LLM ni réseau.',
      requiredPermissions: [],
      destructive: false,
      granted: true,
    },
    {
      id: 'voice.speech',
      title: 'Reconnaissance et synthèse vocale',
      description: 'Commandes vocales françaises via Web Speech API.',
      requiredPermissions: [OrionCapabilityPermission.MICROPHONE],
      destructive: false,
      granted: hasMicrophone,
    },
  ];
}

export function formatBytes(bytes: number | null): string {
  if (bytes === null || Number.isNaN(bytes)) return 'Non disponible';
  if (bytes < 1024) return `${bytes} o`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} Kio`;
  if (bytes < 1024 * 1024 * 1024) return `${(bytes / (1024 * 1024)).toFixed(1)} Mio`;
  return `${(bytes / (1024 * 1024 * 1024)).toFixed(2)} Gio`;
}
