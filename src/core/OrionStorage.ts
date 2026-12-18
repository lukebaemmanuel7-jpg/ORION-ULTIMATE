import {
  AuthorityStorageStatus,
  OrionCapabilityDescriptor,
  OrionCapabilityPermission,
  OrionKnowledgeItem,
  OrionMemoryFact,
  OrionModelGateway,
  OrionModelRequest,
  OrionModelResult,
  OrionPreferences,
  OrionRuntimeProfile,
  OrionRuntimeSnapshot,
} from './types';

const KEYS = {
  preferences: 'orion.preferences.v1',
  memories: 'orion.memory.facts.v1',
  knowledge: 'orion.knowledge.items.v1',
  history: 'orion.conversations.history.v1',
};

export const DEFAULT_PREFERENCES: OrionPreferences = {
  theme: 'JARVIS',
  termuxAutoStart: false,
  personalMemoryEnabled: false,
  termuxBridgeToken: '',
  termuxRuntimeId: '',
  authorityAnchor: null,
  authorityAnchorStatus: AuthorityStorageStatus.NOT_PROVISIONED,
};

export function loadPreferences(): OrionPreferences {
  try {
    const raw = localStorage.getItem(KEYS.preferences);
    if (!raw) return { ...DEFAULT_PREFERENCES };
    const parsed = JSON.parse(raw) as Partial<OrionPreferences>;
    return {
      ...DEFAULT_PREFERENCES,
      ...parsed,
      authorityAnchorStatus: parsed.authorityAnchor
        ? AuthorityStorageStatus.VALID
        : parsed.authorityAnchorStatus ?? AuthorityStorageStatus.NOT_PROVISIONED,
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
export async function probeRuntimeProfile(): Promise<OrionRuntimeProfile> {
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

  return {
    totalRamBytes,
    availableRamBytes: totalRamBytes,
    availableStorageBytes,
    cpuCores: navigator.hardwareConcurrency || 1,
    supportedAbis: ['web'],
    batteryPercent,
    networkAvailable: navigator.onLine,
    userAgent: navigator.userAgent,
  };
}

/**
 * Probes the optional local Qwen / Termux bridge on localhost:8080.
 */
export async function inspectLocalRuntime(bridgeToken: string): Promise<OrionRuntimeSnapshot> {
  const checkedAtMillis = Date.now();
  const controller = new AbortController();
  const timer = window.setTimeout(() => controller.abort(), 1600);

  try {
    const headers: Record<string, string> = {};
    if (bridgeToken) {
      headers['Authorization'] = `Bearer ${bridgeToken}`;
    }
    const response = await fetch('http://localhost:8080/health', {
      method: 'GET',
      headers,
      signal: controller.signal,
    });
    if (response.ok) {
      return {
        bridgeReachable: true,
        modelReachable: true,
        ready: true,
        detail: 'Passerelle locale Qwen / Termux accessible sur localhost:8080.',
        checkedAtMillis,
      };
    }
    return {
      bridgeReachable: true,
      modelReachable: false,
      ready: false,
      detail: 'Passerelle détectée mais le modèle Qwen ne répond pas. CORE Web autonome.',
      checkedAtMillis,
    };
  } catch {
    return {
      bridgeReachable: false,
      modelReachable: false,
      ready: false,
      detail:
        'Passerelle locale localhost:8080 non détectée. CORE ORION autonome actif dans le navigateur.',
      checkedAtMillis,
    };
  } finally {
    window.clearTimeout(timer);
  }
}

/**
 * Real gateway adapter for an optional local Qwen / llama.cpp OpenAI-compatible server on localhost:8080.
 */
export class TermuxQwenModelGateway implements OrionModelGateway {
  private readonly bridgeTokenProvider: () => string;

  constructor(bridgeTokenProvider: () => string) {
    this.bridgeTokenProvider = bridgeTokenProvider;
  }

  async generate(request: OrionModelRequest): Promise<OrionModelResult | null> {
    const controller = new AbortController();
    const timer = window.setTimeout(() => controller.abort(), 8000);
    const token = this.bridgeTokenProvider();

    try {
      const headers: Record<string, string> = { 'Content-Type': 'application/json' };
      if (token) headers['Authorization'] = `Bearer ${token}`;

      const messages: Array<{ role: string; content: string }> = [
        {
          role: 'system',
          content:
            "Tu es ORION, un assistant personnel francophone local-first. Réponds de façon claire et concise en t'appuyant sur le contexte fourni.",
        },
        ...request.conversation.map((turn) => ({
          role: turn.role === 'USER' ? 'user' : 'assistant',
          content: turn.content,
        })),
        {
          role: 'user',
          content: request.userMessage,
        },
      ];

      const response = await fetch('http://localhost:8080/v1/chat/completions', {
        method: 'POST',
        headers,
        body: JSON.stringify({
          model: 'qwen-local',
          messages,
          max_tokens: 1024,
        }),
        signal: controller.signal,
      });

      if (!response.ok) return null;
      const data = (await response.json()) as {
        choices?: Array<{ message?: { content?: string } }>;
        model?: string;
      };
      const answer = data.choices?.[0]?.message?.content?.trim();
      if (!answer) return null;
      return {
        answer,
        provider: 'termux-qwen-local',
        model: data.model ?? 'qwen-local',
      };
    } catch {
      return null;
    } finally {
      window.clearTimeout(timer);
    }
  }
}

export function getRegisteredCapabilities(hasMicrophone: boolean): OrionCapabilityDescriptor[] {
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
      granted: navigator.onLine,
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
