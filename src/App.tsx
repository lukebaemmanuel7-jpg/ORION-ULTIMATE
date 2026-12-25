import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Menu, Settings, WifiOff } from 'lucide-react';
import {
  AuthorityStorageStatus,
  BackupConflictPolicy,
  ORION_THEMES,
  OrionConversationTurn,
  OrionKnowledgeItem,
  OrionMemoryFact,
  OrionMemoryRelation,
  OrionMemoryScope,
  OrionMissionHistoryEntry,
  OrionPageId,
  OrionPersonalTask,
  OrionPreferences,
  OrionRuntimeProfile,
  OrionRuntimeSnapshot,
  OrionSearchProvider,
  OrionThemeId,
  OrionTurnRole,
} from './core/types';
import {
  OrionCore,
  OrionModelCandidate,
  OrionModelGatewayRouter,
  extractExplicitMemoryText,
} from './core/OrionCore';
import { OrionIntelligentMemory } from './core/OrionIntelligentMemory';
import { OrionMasterAgent, createBuiltInSpecialists } from './core/OrionMasterAgent';
import { OrionTaskManager } from './core/OrionTaskManager';
import {
  OrionUnifiedSearchEngine,
  WikipediaSearchProvider,
} from './core/OrionUnifiedSearchEngine';
import {
  exportEncryptedDataArchive,
  importEncryptedDataArchive,
} from './core/OrionDataBackup';
import { parseImportedDocument } from './core/OrionDocumentParser';
import {
  createOrionBrowserHardwareAdapter,
  createOrionBrowserNetworkAdapter,
  createOrionBrowserVisualAdapter,
  createOrionBrowserResilienceAdapter,
  createOrionBrowserSystemAdapter,
  createOrionOpenStreetMapMobilityAdapter,
  createOrionHomeAssistantAdapter,
} from './core/OrionBrowserRuntimeAdapters';
import { searchDocumentPassages } from './core/OrionRagIndex';
import { BridgeStatusPayload } from './core/OrionApiAdapter';
import {
  TermuxQwenModelGateway,
  getRegisteredCapabilities,
  inspectBridgeStatus,
  inspectLocalRuntime,
  loadConversationHistory,
  loadExperientialRecords,
  loadKnowledgeItems,
  loadMemoryFacts,
  loadMissionHistory,
  loadPersonalTasks,
  loadPreferences,
  probeRuntimeProfile,
  saveConversationHistory,
  saveExperientialRecords,
  saveKnowledgeItems,
  saveMemoryFacts,
  saveMissionHistory,
  savePersonalTasks,
  savePreferences,
} from './core/OrionStorage';
import { OrionSidebar } from './components/OrionSidebar';
import { OrionModal, OrionToast } from './components/OrionModal';
import { useOrionVoice } from './hooks/useOrionVoice';
import { useOnlineStatus } from './hooks/useOnlineStatus';
import { HomeView } from './views/HomeView';
import { ChatView } from './views/ChatView';
import { VoiceView } from './views/VoiceView';
import { IntelligenceView } from './views/IntelligenceView';
import { MemoryView } from './views/MemoryView';
import { ModulesView } from './views/ModulesView';
import { MasterAgentView } from './views/MasterAgentView';
import { SettingsView } from './views/SettingsView';
import { WorkbenchView } from './views/WorkbenchView';
import { MeetingView } from './views/MeetingView';
import { ProfileView } from './views/ProfileView';
import { VaultView } from './views/VaultView';
import { AgentsView } from './views/AgentsView';
import { SyncView } from './views/SyncView';
import { TasksView } from './views/TasksView';

const PAGE_TITLES: Record<OrionPageId, string> = {
  ACCUEIL: 'CENTRE DE COMMANDE',
  MESSAGERIE: 'MESSAGERIE',
  ATELIER: 'ATELIER',
  REUNION: 'THINK TANK',
  VOIX: 'ASSISTANT VOCAL',
  INTELLIGENCE: 'INTELLIGENCE',
  MEMOIRE: 'MÉMOIRE',
  TACHES: 'TÂCHES PERSONNELLES',
  MODULES: 'MODULES',
  MASTER_AGENT: 'MASTER AGENT',
  AGENTS: 'ÉQUIPE AGENTS',
  PROFIL: 'PROFIL',
  VAULT: 'VAULT',
  SYNC: 'SYNCHRONISATION',
  PARAMETRES: 'PARAMÈTRES',
};

function normalizeKnowledgeKey(item: OrionKnowledgeItem): string {
  const source = item.source?.trim().toLowerCase() ?? '';
  if (source) return `source:${source}`;
  return `content:${item.title.trim().toLowerCase()}|${item.content.trim().toLowerCase()}`;
}

export const App: React.FC = () => {
  const [preferences, setPreferences] = useState<OrionPreferences>(() => loadPreferences());
  const [page, setPage] = useState<OrionPageId>('ACCUEIL');
  const [mobileNavOpen, setMobileNavOpen] = useState(false);
  const isOnline = useOnlineStatus();

  const memoryStoreRef = useRef<OrionIntelligentMemory | null>(null);
  if (!memoryStoreRef.current) {
    memoryStoreRef.current = new OrionIntelligentMemory(loadMemoryFacts());
  }

  const taskManagerRef = useRef<OrionTaskManager | null>(null);
  if (!taskManagerRef.current) {
    taskManagerRef.current = new OrionTaskManager(loadPersonalTasks());
  }

  const [memories, setMemories] = useState<OrionMemoryFact[]>(() =>
    memoryStoreRef.current!.snapshot()
  );
  const [tasks, setTasks] = useState<OrionPersonalTask[]>(() =>
    taskManagerRef.current!.snapshot()
  );
  const [missionHistory, setMissionHistory] = useState<OrionMissionHistoryEntry[]>(() =>
    loadMissionHistory(30)
  );
  const [knowledge, setKnowledge] = useState<OrionKnowledgeItem[]>(() => loadKnowledgeItems());
  const [history, setHistory] = useState<string[]>(() => loadConversationHistory(200));
  const [bridgeStatus, setBridgeStatus] = useState<BridgeStatusPayload | null>(null);

  const knowledgeRef = useRef(knowledge);
  knowledgeRef.current = knowledge;
  const historyRef = useRef(history);
  historyRef.current = history;
  const missionHistoryRef = useRef(missionHistory);
  missionHistoryRef.current = missionHistory;
  const prefsRef = useRef(preferences);
  prefsRef.current = preferences;
  const pageRef = useRef(page);
  pageRef.current = page;
  const bridgeStatusRef = useRef<BridgeStatusPayload | null>(null);
  bridgeStatusRef.current = bridgeStatus;
  const [hasExportedBackup, setHasExportedBackup] = useState(false);
  const hasExportedBackupRef = useRef(false);
  hasExportedBackupRef.current = hasExportedBackup;
  const [, setCoreUiTick] = useState(0);
  const bumpCoreUi = useCallback(() => setCoreUiTick((t) => t + 1), []);
  const experientialHydratedRef = useRef(false);

  const [runtimeProfile, setRuntimeProfile] = useState<OrionRuntimeProfile | null>(null);
  const runtimeProfileRef = useRef<OrionRuntimeProfile | null>(null);
  runtimeProfileRef.current = runtimeProfile;

  const [runtimeSnapshot, setRuntimeSnapshot] = useState<OrionRuntimeSnapshot>({
    bridgeReachable: false,
    modelReachable: false,
    ready: false,
    detail: 'Vérification en cours…',
    checkedAtMillis: Date.now(),
  });
  const [checkingRuntime, setCheckingRuntime] = useState(false);
  const [runtimeModalOpen, setRuntimeModalOpen] = useState(false);

  const [sending, setSending] = useState(false);
  const [pendingMessage, setPendingMessage] = useState<string | null>(null);
  const [importingDocument, setImportingDocument] = useState(false);
  const [toast, setToast] = useState<string | null>(null);
  const speakNextAssistantTurnRef = useRef(false);

  // Apply theme attribute to document root
  useEffect(() => {
    document.documentElement.setAttribute('data-orion-theme', preferences.theme);
  }, [preferences.theme]);

  const notify = useCallback((message: string) => {
    setToast(message);
  }, []);

  const persistKnowledgeItem = useCallback((item: OrionKnowledgeItem): boolean => {
    const key = normalizeKnowledgeKey(item);
    const exists = knowledgeRef.current.some((k) => normalizeKnowledgeKey(k) === key);
    if (exists) return false;
    const next = [{ ...item, createdAtMillis: item.createdAtMillis ?? Date.now() }, ...knowledgeRef.current];
    knowledgeRef.current = next;
    saveKnowledgeItems(next);
    setKnowledge(next);
    return true;
  }, []);

  const searchLocalKnowledge = useCallback((query: string, limit: number): OrionKnowledgeItem[] => {
    return searchDocumentPassages(knowledgeRef.current, query, limit);
  }, []);

  const searchMemoryItems = useCallback((query: string, limit: number): OrionKnowledgeItem[] => {
    const allowedScopes: OrionMemoryScope[] = prefsRef.current.personalMemoryEnabled
      ? ['personal', 'mission']
      : ['mission'];
    return memoryStoreRef.current!.search(query, limit, { scopes: allowedScopes }).map((hit) => ({
      title: `${hit.fact.subject} — ${hit.fact.predicate}`,
      content: hit.fact.content,
      source: hit.fact.source,
    }));
  }, []);

  const engine = useMemo(() => {
    const searchEngine = new OrionUnifiedSearchEngine([new WikipediaSearchProvider()]);
    const consentGatedSearchProvider: OrionSearchProvider = {
      id: searchEngine.id,
      label: searchEngine.label,
      search: (query, limit, signal) => {
        if (!prefsRef.current.externalSearchEnabled) return Promise.resolve([]);
        return searchEngine.search(query, limit, signal);
      },
    };
    const localGateway = new TermuxQwenModelGateway(() => prefsRef.current.termuxBridgeToken);
    const candidates: OrionModelCandidate[] = [
      {
        id: 'termux-qwen-local',
        label: 'Passerelle Qwen / Termux',
        gateway: localGateway,
        requirements: {
          minimumAvailableRamBytes: 0,
          minimumAvailableStorageBytes: 0,
          minimumCpuCores: 1,
          requiredAbi: null,
          requiresNetwork: false,
          localOnly: true,
          preferred: true,
        },
      },
    ];
    const router = new OrionModelGatewayRouter(candidates, {
      runtimeProfileProvider: () => runtimeProfileRef.current,
    });
    const specialists = createBuiltInSpecialists({
      modelGateway: router,
      searchMemory: searchMemoryItems,
      searchProvider: consentGatedSearchProvider,
    });
    const masterAgent = new OrionMasterAgent(specialists);
    let coreInstance: OrionCore | null = null;
    const runtimeSnapshotProvider = {
      profile: () => runtimeProfileRef.current,
      bridge: () => bridgeStatusRef.current,
    };
    const systemRuntimeAdapter = createOrionBrowserSystemAdapter(runtimeSnapshotProvider);
    const networkRuntimeAdapter = createOrionBrowserNetworkAdapter(() => prefsRef.current.externalSearchEnabled);
    const homeRuntimeAdapter = createOrionHomeAssistantAdapter(() => {
      try {
        const raw = sessionStorage.getItem('orion.homeAssistant.session');
        if (!raw) return null;
        const value = JSON.parse(raw) as { baseUrl?: unknown; accessToken?: unknown };
        return typeof value.baseUrl === 'string' && typeof value.accessToken === 'string'
          ? { baseUrl: value.baseUrl, accessToken: value.accessToken } : null;
      } catch { return null; }
    });
    const hardwareRuntimeAdapter = createOrionBrowserHardwareAdapter(
      runtimeSnapshotProvider,
      () => coreInstance?.getSensors() ?? { camera: false, microphone: false },
      homeRuntimeAdapter,
    );
    const mobilityRuntimeAdapter = createOrionOpenStreetMapMobilityAdapter(
      () => prefsRef.current.externalSearchEnabled,
    );
    const resilienceRuntimeAdapter = createOrionBrowserResilienceAdapter({
      hasExportedBackup: () => hasExportedBackupRef.current,
      getStorageEstimate: async () => {
        if (!navigator.storage?.estimate) return null;
        try { return await navigator.storage.estimate(); } catch { return null; }
      },
      getCounts: () => ({
        memories: memoryStoreRef.current!.snapshot().length,
        knowledge: knowledgeRef.current.length,
        tasks: taskManagerRef.current!.snapshot().length,
      }),
    });
    const core = new OrionCore({
      modelGateway: router,
      searchMemory: searchMemoryItems,
      searchLocalKnowledge,
      saveKnowledge: persistKnowledgeItem,
      searchProvider: consentGatedSearchProvider,
      masterAgent,
      personalTaskManager: taskManagerRef.current!,
      intelligentMemory: memoryStoreRef.current!,
      documentRuntimeAdapter: { parseFile: (file) => parseImportedDocument(file) },
      visualRuntimeAdapter: createOrionBrowserVisualAdapter((active) => setToast(active ? 'CAMÉRA ACTIVE — capture unique en cours' : null)),
      systemRuntimeAdapter,
      networkRuntimeAdapter,
      hardwareRuntimeAdapter,
      mobilityRuntimeAdapter,
      homeRuntimeAdapter,
      resilienceRuntimeAdapter,
      externalSearchEnabled: () => prefsRef.current.externalSearchEnabled,
      domainContextProvider: () => ({
        hasBackup: hasExportedBackupRef.current,
        availableRamMb:
          bridgeStatusRef.current?.memory.availableMb ??
          (runtimeProfileRef.current?.availableRamBytes != null
            ? Math.round(runtimeProfileRef.current.availableRamBytes / (1024 * 1024))
            : null),
        availableStorageMb:
          bridgeStatusRef.current?.storage.freeMb ??
          (runtimeProfileRef.current?.availableStorageBytes != null
            ? Math.round(runtimeProfileRef.current.availableStorageBytes / (1024 * 1024))
            : null),
        cpuCores:
          bridgeStatusRef.current?.cpuCores ?? runtimeProfileRef.current?.cpuCores ?? 1,
        batteryPercent: runtimeProfileRef.current?.batteryPercent ?? null,
        knowledgeItems: knowledgeRef.current,
        personalMemoryEnabled: prefsRef.current.personalMemoryEnabled,
        externalSearchEnabled: prefsRef.current.externalSearchEnabled,
        permissionGranted: (permission) => {
          switch (permission) {
            case 'READ_FILES':
            case 'READ_MEMORY':
              return true;
            case 'NETWORK':
              return prefsRef.current.externalSearchEnabled && (typeof navigator !== 'undefined' ? navigator.onLine : false);
            case 'WRITE_MEMORY':
              return prefsRef.current.personalMemoryEnabled;
            case 'WRITE_FILES':
              return true;
            default:
              return false;
          }
        },
      }),
    });

    coreInstance = core;

    return { searchEngine, router, core, candidates };
  }, [persistKnowledgeItem, searchLocalKnowledge, searchMemoryItems]);

  const refreshRuntime = useCallback(async () => {
    setCheckingRuntime(true);
    try {
      const [profile, snapshot, status] = await Promise.all([
        probeRuntimeProfile(),
        inspectLocalRuntime(prefsRef.current.termuxBridgeToken),
        inspectBridgeStatus(prefsRef.current.termuxBridgeToken),
      ]);
      setRuntimeProfile(profile);
      setRuntimeSnapshot(snapshot);
      setBridgeStatus(status);
    } finally {
      setCheckingRuntime(false);
    }
  }, []);

  useEffect(() => {
    void refreshRuntime();
  }, [refreshRuntime]);

  useEffect(() => {
    engine.core.verifyConnections(
      {
        bridgeReachable: runtimeSnapshot.bridgeReachable,
        modelReachable: runtimeSnapshot.modelReachable,
        externalSearchEnabled: preferences.externalSearchEnabled,
        personalMemoryEnabled: preferences.personalMemoryEnabled,
        hasBackupSupport: true,
      },
      { syncLifecycle: true }
    );
  }, [
    engine.core,
    runtimeSnapshot.bridgeReachable,
    runtimeSnapshot.modelReachable,
    preferences.externalSearchEnabled,
    preferences.personalMemoryEnabled,
  ]);

  useEffect(() => {
    if (!experientialHydratedRef.current) {
      experientialHydratedRef.current = true;
      engine.core.getMemorySpacesManager().restoreExperiential(loadExperientialRecords());
      bumpCoreUi();
    }
  }, [bumpCoreUi, engine.core]);

  const updatePreferences = useCallback((patch: Partial<OrionPreferences>) => {
    setPreferences((prev) => {
      const next = { ...prev, ...patch };
      savePreferences(next);
      return next;
    });
  }, []);

  const appendHistory = useCallback((line: string) => {
    const next = [...historyRef.current, line].slice(-200);
    historyRef.current = next;
    saveConversationHistory(next, 200);
    setHistory(next);
  }, []);

  const processMessageRef = useRef<(message: string) => void>(() => undefined);

  const voice = useOrionVoice((transcript) => {
    const lower = transcript.toLowerCase();
    if (pageRef.current === 'MESSAGERIE') {
      processMessageRef.current(transcript);
      return;
    }
    if (lower.includes('paramètre')) {
      setPage('PARAMETRES');
    } else if (lower.includes('module')) {
      setPage('MODULES');
    } else if (lower.includes('message')) {
      setPage('MESSAGERIE');
    } else if (lower.includes('mémoire')) {
      setPage('MEMOIRE');
    } else if (lower.includes('arrête')) {
      void engine.core.executeMainDomainCapability(
        'main-domain-06', 'Contrôle de session', { command: 'stop' },
        { taskId: 'voice-command-stop-' + Date.now(), requestedBy: 'core' }
      );
      voice.markStopped();
    } else {
      speakNextAssistantTurnRef.current = true;
      setPage('MESSAGERIE');
      processMessageRef.current(transcript);
    }
  });

  const handleSpeakText = useCallback(async (text: string) => {
    const outcome = await engine.core.executeMainDomainCapability(
      'main-domain-06',
      'Synthèse vocale',
      { text, language: 'fr-FR' },
      { taskId: 'voice-synthesis-' + Date.now(), requestedBy: 'core' }
    );
    if (!outcome.ok) notify(outcome.summary);
  }, [engine.core, notify]);

  const handleTestVision = useCallback(async (file: File) => {
    if (file.size > 8 * 1024 * 1024) {
      notify('Test vision limité à 8 Mio par image pour maîtriser la mémoire du téléphone.');
      return;
    }
    try {
      const imageDataUrl = await new Promise<string>((resolve, reject) => {
        const reader = new FileReader();
        reader.onerror = () => reject(new Error('IMAGE_READ_FAILED'));
        reader.onload = () => typeof reader.result === 'string' ? resolve(reader.result) : reject(new Error('IMAGE_DATA_URL_INVALID'));
        reader.readAsDataURL(file);
      });
      const outcome = await engine.core.executeMainDomainCapability(
        'main-domain-07',
        'Analyse d’image',
        { imageDataUrl, prompt: 'Détecte les objets visibles, indique les scores et signale les limites. Ne déduis pas d’identité personnelle.' },
        { taskId: 'vision-image-test-' + Date.now(), requestedBy: 'core' }
      );
      if (!outcome.ok) throw new Error(outcome.summary);
      const result = outcome.output as { summary?: unknown; relevantElements?: unknown[]; uncertainties?: unknown[] } | undefined;
      notify('Vision locale : ' + String(result?.summary ?? 'Analyse terminée.') +
        (Array.isArray(result?.relevantElements) && result.relevantElements.length
          ? ' Éléments : ' + result.relevantElements.slice(0, 6).join(', ') : '') +
        (Array.isArray(result?.uncertainties) && result.uncertainties.length
          ? ' Incertitudes : ' + result.uncertainties.slice(0, 3).join('; ') : ''));
    } catch (error) {
      notify(error instanceof Error ? 'Test vision : ' + error.message : 'Échec du test vision.');
    }
  }, [engine.core, notify]);

  const handleTestMedia = useCallback(async (mediaType: 'audio-tone' | 'video-title') => {
    try {
      const outcome = await engine.core.executeMainDomainCapability(
        'main-domain-22',
        'Production média',
        mediaType === 'audio-tone'
          ? { mediaType, frequency: 440, durationSeconds: 2 }
          : { mediaType, title: 'ORION — Test média', subtitle: 'Génération locale validée par CORE', durationSeconds: 3 },
        { taskId: 'media-test-' + Date.now(), requestedBy: 'core' }
      );
      if (!outcome.ok) throw new Error(outcome.summary);
      const output = outcome.output as { artifact?: { dataUrl?: unknown; filename?: unknown } } | undefined;
      if (typeof output?.artifact?.dataUrl !== 'string') throw new Error('MEDIA_ARTIFACT_MISSING');
      const anchor = document.createElement('a');
      anchor.href = output.artifact.dataUrl;
      anchor.download = typeof output.artifact.filename === 'string' ? output.artifact.filename : (mediaType === 'audio-tone' ? 'orion-test.wav' : 'orion-test.webm');
      document.body.appendChild(anchor);
      anchor.click();
      anchor.remove();
      notify(mediaType === 'audio-tone'
        ? 'Signal WAV généré localement et téléchargé.'
        : 'Vidéo WebM générée localement et téléchargée.');
    } catch (error) {
      notify(error instanceof Error ? 'Test média : ' + error.message : 'Échec du test média.');
    }
  }, [engine.core, notify]);

  const handleTestHomeAssistant = useCallback(async () => {
    const outcome = await engine.core.executeMainDomainCapability(
      'main-domain-27',
      'Supervision domotique',
      { operation: 'read-only-connection-check' },
      { taskId: 'home-assistant-check-' + Date.now(), requestedBy: 'core' }
    );
    if (!outcome.ok) {
      notify('Home Assistant : ' + outcome.summary);
      return;
    }
    const output = outcome.output as { state?: { entities?: unknown[] } } | undefined;
    const count = Array.isArray(output?.state?.entities) ? output.state.entities.length : 0;
    notify('Home Assistant connecté en lecture seule : ' + count + ' entité(s) reçue(s). Aucun appareil commandé.');
  }, [engine.core, notify]);

  const finishAssistantTurn = useCallback(
    (answer: string) => {
      setPendingMessage(null);
      setSending(false);
      appendHistory(`ORION: ${answer}`);
      if (speakNextAssistantTurnRef.current) {
        speakNextAssistantTurnRef.current = false;
        void handleSpeakText(answer);
      }
    },
    [appendHistory, handleSpeakText]
  );

  const handleAddMemory = useCallback(
    (
      subject: string,
      predicate: string,
      value: string,
      content: string,
      source = 'manual:user',
      scope: OrionMemoryScope = 'personal'
    ) => {
      if (scope === 'personal' && !prefsRef.current.personalMemoryEnabled) {
        notify(
          'La mémoire personnelle est désactivée. Utilisez la portée Mission ou réactivez le consentement dans les paramètres.'
        );
        return null;
      }
      const result = engine.core.rememberMemory({
        subject,
        predicate,
        value,
        content,
        source,
        scope,
        confidence: 0.95,
        tags: scope === 'mission' ? ['mission', 'explicite'] : ['utilisateur', 'explicite'],
      });
      if (!result) {
        notify('CORE a refusé l’écriture mémoire : gestionnaire indisponible ou autorisation absente.');
        return null;
      }
      const snapshot = engine.core.getMemoryFacts();
      saveMemoryFacts(snapshot);
      setMemories(snapshot);

      if (result.relation === OrionMemoryRelation.DUPLICATE) {
        notify('Cette information est déjà présente dans la mémoire locale.');
      } else if (result.relation === OrionMemoryRelation.CONTRADICTION) {
        notify('Mémoire enregistrée — une contradiction avec un fait existant a été détectée.');
      } else {
        notify(
          scope === 'mission'
            ? 'Information enregistrée dans la mémoire de mission.'
            : 'Information enregistrée dans la mémoire personnelle ORION.'
        );
      }
      return result;
    },
    [engine.core, notify]
  );

  const processMessage = useCallback(
    async (rawMessage: string) => {
      const trimmed = rawMessage.trim();
      if (!trimmed) return;

      appendHistory(`MOI: ${trimmed}`);

      // Explicit memory capture matching MainActivity.kt
      const explicitMemoryText = extractExplicitMemoryText(trimmed);
      if (explicitMemoryText) {
        const result = handleAddMemory(
          'Utilisateur',
          'information déclarée',
          explicitMemoryText,
          explicitMemoryText,
          'conversation:user-explicit',
          'personal'
        );
        if (result === null) {
          finishAssistantTurn(
            'La mémoire personnelle est actuellement désactivée dans les paramètres. Réactivez-la pour mémoriser cette information.'
          );
          return;
        }
        const saved = result.relation !== OrionMemoryRelation.DUPLICATE;
        finishAssistantTurn(
          saved
            ? "C'est enregistré dans la mémoire locale ORION."
            : 'Cette information est vide ou déjà présente dans la mémoire locale.'
        );
        return;
      }

      const normalizedCmd = trimmed
        .toLowerCase()
        .replace(/[.!?]+$/g, '')
        .trim();
      if (/^(ouvre|ouvrir|affiche|va dans|aller dans)?\s*(les |le |la )?param[eè]tres?$/.test(normalizedCmd)) {
        finishAssistantTurn('Ouverture des paramètres.');
        setPage('PARAMETRES');
        return;
      }
      if (/^(ouvre|ouvrir|affiche|va dans|aller dans)?\s*(les |le )?modules?$/.test(normalizedCmd)) {
        finishAssistantTurn('Ouverture des modules.');
        setPage('MODULES');
        return;
      }
      if (/^(ouvre|ouvrir|affiche|va dans|aller dans)?\s*(la )?m[eé]moire$/.test(normalizedCmd)) {
        finishAssistantTurn('Ouverture de la mémoire locale.');
        setPage('MEMOIRE');
        return;
      }

      setSending(true);
      setPendingMessage('Je consulte mes connaissances et prépare une réponse.');

      const previousTurns: OrionConversationTurn[] = historyRef.current
        .slice(0, -1)
        .map((entry) => {
          if (entry.startsWith('MOI:')) {
            return { role: OrionTurnRole.USER, content: entry.slice(4).trim() };
          }
          if (entry.startsWith('ORION:')) {
            return { role: OrionTurnRole.ASSISTANT, content: entry.slice(6).trim() };
          }
          return null;
        })
        .filter((turn): turn is OrionConversationTurn => turn !== null);

      const reply = await engine.core.respond(trimmed, previousTurns);
      const httpsSources = Array.from(
        new Set(
          reply.references
            .filter((item) => item.source?.startsWith('https://'))
            .map((item) => `• ${item.title}: ${item.source}`)
        )
      ).slice(0, 3);

      const citedAnswer =
        httpsSources.length === 0
          ? reply.text
          : `${reply.text}\n\nSources consultées :\n${httpsSources.join('\n')}`;

      finishAssistantTurn(citedAnswer);
    },
    [appendHistory, engine.core, finishAssistantTurn, handleAddMemory]
  );

  processMessageRef.current = processMessage;

  const handleImportDocument = useCallback(
    async (file: File) => {
      const startedAtMillis = Date.now();
      setImportingDocument(true);
      notify('Import du document en cours…');
      try {
        const outcome = await engine.core.executeMainDomainCapability(
          'main-domain-15',
          'Lecture documentaire',
          { file },
          { taskId: 'document-import-' + Date.now(), requestedBy: 'core' }
        );
        if (!outcome.ok) throw new Error(outcome.summary);
        const parsed = outcome.output as { title?: unknown; content?: unknown; source?: unknown } | undefined;
        if (!parsed || typeof parsed.title !== 'string' || typeof parsed.content !== 'string' || typeof parsed.source !== 'string') {
          throw new Error('CORE_DOCUMENT_RESULT_INVALID');
        }
        const saved = persistKnowledgeItem({
          title: parsed.title,
          content: parsed.content,
          source: parsed.source,
          createdAtMillis: Date.now(),
        });
        const elapsedMillis = Date.now() - startedAtMillis;
        if (!saved) notify('Document déjà présent dans la base de connaissances. Analyse : ' + elapsedMillis + ' ms.');
        else notify('Domaine 15 + CORE : document indexé (' + parsed.content.length + ' caractères) en ' + elapsedMillis + ' ms.');
      } catch (err) {
        notify(err instanceof Error ? err.message : "Échec de l'importation du document.");
      } finally {
        setImportingDocument(false);
      }
    },
    [engine.core, notify, persistKnowledgeItem]
  );

  const handleRunBackupSelfTest = useCallback(async () => {
    try {
      const passphrase = 'ORION-SELF-TEST-' + Date.now() + '-local';
      const sample = {
        memories: [],
        knowledge: [{ title: 'ORION self-test', content: 'Contenu temporaire de validation du cycle chiffré.', source: 'self-test:temporary' }],
        history: ['MOI: test local', 'ORION: cycle de test'],
        tasks: [],
        experiential: [{ id: 'self-test-experiential', space: 'experiential' as const, title: 'Test expérientiel', content: 'Donnée temporaire', source: 'self-test', createdAtMillis: 1 }],
        privateVault: [{ id: 'self-test-vault', space: 'private_vault' as const, title: 'Test coffre', content: 'Donnée temporaire', source: 'self-test', createdAtMillis: 1 }],
        preferences: {
          theme: preferences.theme,
          personalMemoryEnabled: preferences.personalMemoryEnabled,
          externalSearchEnabled: preferences.externalSearchEnabled,
        },
      };
      const encrypted = await exportEncryptedDataArchive(sample, passphrase);
      const empty = { memories: [], knowledge: [], history: [], tasks: [], experiential: [], privateVault: [], preferences: {} };
      const restored = await importEncryptedDataArchive(encrypted, passphrase, empty, 'REJECT_EXISTING');
      const validRoundTrip =
        restored.payload.knowledge[0]?.content === sample.knowledge[0].content &&
        restored.payload.history.length === 2 &&
        restored.payload.experiential?.[0]?.id === 'self-test-experiential' &&
        restored.payload.privateVault?.[0]?.id === 'self-test-vault' &&
        restored.payload.preferences?.theme === preferences.theme;

      let wrongPassphraseRejected = false;
      try {
        await importEncryptedDataArchive(encrypted, passphrase + '-wrong', empty, 'REJECT_EXISTING');
      } catch { wrongPassphraseRejected = true; }

      const tampered = encrypted.slice();
      tampered[tampered.length - 1] ^= 1;
      let tamperedArchiveRejected = false;
      try {
        await importEncryptedDataArchive(tampered, passphrase, empty, 'REJECT_EXISTING');
      } catch { tamperedArchiveRejected = true; }

      const existing = { ...empty, knowledge: [{ title: 'Déjà présent', content: 'Conserver', source: 'self-test' }] };
      let rejectConflictWorked = false;
      try {
        await importEncryptedDataArchive(encrypted, passphrase, existing, 'REJECT_EXISTING');
      } catch (error) {
        rejectConflictWorked = error instanceof Error && error.message.includes('Conflit détecté');
      }
      const kept = await importEncryptedDataArchive(encrypted, passphrase, existing, 'KEEP_EXISTING');
      const replaced = await importEncryptedDataArchive(encrypted, passphrase, existing, 'REPLACE_EXISTING');
      const conflictPoliciesValid =
        rejectConflictWorked &&
        kept.payload.knowledge[0]?.title === 'Déjà présent' &&
        replaced.payload.knowledge[0]?.title === 'ORION self-test';

      if (!validRoundTrip || !wrongPassphraseRejected || !tamperedArchiveRejected || !conflictPoliciesValid) {
        throw new Error('BACKUP_SELF_TEST_ASSERTION_FAILED');
      }
      notify('Auto-test sauvegarde/restauration réussi : chiffrement, déchiffrement et import en staging, mot de passe erroné, archive altérée et 3 politiques de conflit. Le coffre privé reste non restauré. Aucune donnée personnelle modifiée.');
    } catch (error) {
      notify(error instanceof Error ? 'Auto-test sauvegarde/restauration : ' + error.message : 'Échec de l’auto-test de sauvegarde.');
    }
  }, [notify, preferences.externalSearchEnabled, preferences.personalMemoryEnabled, preferences.theme]);

  const handleExportBackup = useCallback(
    async (passphrase: string) => {
      try {
        const encrypted = await exportEncryptedDataArchive(
          {
            memories: engine.core.getMemoryFacts(),
            knowledge: knowledgeRef.current,
            history: historyRef.current,
            tasks: engine.core.getPersonalTasks(),
            experiential: engine.core.getMemorySpacesManager().snapshotExperiential(),
            privateVault: engine.core.getMemorySpacesManager().snapshotVaultForEncryptedBackup(),
            preferences,
          },
          passphrase
        );
        const copy = new Uint8Array(encrypted.byteLength);
        copy.set(encrypted);
        const blob = new Blob([copy.buffer], { type: 'application/octet-stream' });
        const url = URL.createObjectURL(blob);
        const anchor = document.createElement('a');
        anchor.href = url;
        anchor.download = 'ORION_DATA.orionbackup';
        document.body.appendChild(anchor);
        anchor.click();
        anchor.remove();
        globalThis.setTimeout(() => URL.revokeObjectURL(url), 1000);
        setHasExportedBackup(true);
        notify('Sauvegarde ORION DATA chiffrée créée et téléchargée. Attention : le coffre privé est exclu, aucun backend durable chiffré n’est raccordé.');
      } catch (err) {
        notify(err instanceof Error ? err.message : 'Échec de la sauvegarde.');
      }
    },
    [engine.core, notify, preferences]
  );

  const handleImportBackup = useCallback(
    async (file: File, passphrase: string, policy: BackupConflictPolicy) => {
      try {
        const bytes = new Uint8Array(await file.arrayBuffer());
        const result = await importEncryptedDataArchive(
          bytes,
          passphrase,
          {
            memories: engine.core.getMemoryFacts(),
            knowledge: knowledgeRef.current,
            history: historyRef.current,
            tasks: engine.core.getPersonalTasks(),
            experiential: engine.core.getMemorySpacesManager().snapshotExperiential(),
            privateVault: engine.core.getMemorySpacesManager().snapshotVaultForEncryptedBackup(),
            preferences,
          },
          policy
        );

        engine.core.restoreMemoryFacts(result.payload.memories);
        const nextMemories = engine.core.getMemoryFacts();
        saveMemoryFacts(nextMemories);
        setMemories(nextMemories);

        knowledgeRef.current = result.payload.knowledge;
        saveKnowledgeItems(result.payload.knowledge);
        setKnowledge(result.payload.knowledge);

        historyRef.current = result.payload.history;
        saveConversationHistory(result.payload.history, 200);
        setHistory(result.payload.history);

        if (result.payload.tasks) {
          const nextTasks = engine.core.restorePersonalTasks(result.payload.tasks);
          savePersonalTasks(nextTasks);
          setTasks(nextTasks);
        }

        if (result.payload.experiential) {
          engine.core.getMemorySpacesManager().restoreExperiential(result.payload.experiential);
          saveExperientialRecords(engine.core.getMemorySpacesManager().snapshotExperiential());
        }
        let privateVaultWarning = '';
        if (result.payload.privateVault && result.payload.privateVault.length > 0) {
          const vaultRestore = engine.core.getMemorySpacesManager().restoreVaultFromEncryptedBackup(result.payload.privateVault);
          if (!vaultRestore.allowed) {
            privateVaultWarning = ' Le coffre privé n’a pas été restauré : ' + (vaultRestore.reason ?? 'backend durable chiffré indisponible.');
          }
        }
        bumpCoreUi();

        const restoredPrefs = result.payload.preferences;
        if (restoredPrefs) {
          const patch: Partial<OrionPreferences> = {};
          if (restoredPrefs.theme && ORION_THEMES.some((t) => t.id === restoredPrefs.theme)) {
            patch.theme = restoredPrefs.theme;
          }
          if (typeof restoredPrefs.termuxAutoStart === 'boolean') {
            patch.termuxAutoStart = restoredPrefs.termuxAutoStart;
          }
          if (typeof restoredPrefs.personalMemoryEnabled === 'boolean') {
            patch.personalMemoryEnabled = restoredPrefs.personalMemoryEnabled;
          }
          if (typeof restoredPrefs.externalSearchEnabled === 'boolean') {
            patch.externalSearchEnabled = restoredPrefs.externalSearchEnabled;
          }
          if (Object.keys(patch).length > 0) {
            updatePreferences(patch);
          }
        }

        notify(`Import terminé : ${result.importedFiles} fichier(s) traité(s).${privateVaultWarning}`);
      } catch (err) {
        notify(err instanceof Error ? err.message : 'Échec de la restauration.');
      }
    },
    [engine.core, notify, preferences, updatePreferences]
  );

  const conflicts = useMemo(() => engine.core.getMemoryConflicts(), [memories, engine.core]);
  const taskStats = useMemo(() => engine.core.getPersonalTaskStats(), [tasks, engine.core]);
  const capabilities = useMemo(
    () => getRegisteredCapabilities(voice.recognitionSupported, preferences.externalSearchEnabled),
    [voice.recognitionSupported, preferences.externalSearchEnabled, isOnline]
  );

  const runOrchestratedMission = useCallback(
    async (request: string, options?: { signal?: AbortSignal }) => {
      const outcome = await engine.core.orchestrateRequest(request, options);
      const entry: OrionMissionHistoryEntry = {
        id:
          typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
            ? crypto.randomUUID()
            : `mission-${Date.now()}`,
        request: request.trim().slice(0, 200),
        success: outcome.success,
        cancelled: outcome.errorCode === 'cancelled',
        errorCode: outcome.errorCode ?? null,
        executionOrder: outcome.executionOrder,
        timestampMillis: Date.now(),
      };
      const next = [...missionHistoryRef.current, entry].slice(-30);
      missionHistoryRef.current = next;
      saveMissionHistory(next, 30);
      setMissionHistory(next);
      return outcome;
    },
    [engine.core]
  );

  const handleChangeTheme = useCallback(
    (theme: OrionThemeId) => {
      updatePreferences({ theme });
      notify(`Interface ${theme} activée.`);
    },
    [notify, updatePreferences]
  );

  const handleStartVoiceListening = useCallback(async () => {
    const perceptionGroup = engine.core.listTransversalGroups().find((group) => group.id === 7);
    const microphoneEnabled = engine.core.getSensors().microphone;
    if (perceptionGroup?.state !== 'ACTIVE' || !microphoneEnabled) {
      notify('Activez explicitement le groupe de perception 7 et le microphone avant de lancer la reconnaissance vocale.');
      return;
    }
    voice.markListening();
    const outcome = await engine.core.executeMainDomainCapability(
      'main-domain-06',
      'Reconnaissance vocale',
      { explicitUserConsent: true, language: 'fr-FR' },
      { taskId: 'voice-recognition-' + Date.now(), requestedBy: 'core' }
    );
    if (!outcome.ok) {
      voice.markStopped();
      notify(outcome.summary);
      return;
    }
    const output = outcome.output as { transcript?: unknown } | undefined;
    if (typeof output?.transcript === 'string' && output.transcript.trim()) {
      voice.deliverTranscript(output.transcript);
    } else {
      voice.markStopped();
      notify('La reconnaissance vocale n’a fourni aucune transcription exploitable.');
    }
  }, [engine.core, notify, voice]);

  const handleStopVoice = useCallback(async () => {
    await engine.core.executeMainDomainCapability(
      'main-domain-06',
      'Contrôle de session',
      { command: 'stop' },
      { taskId: 'voice-stop-' + Date.now(), requestedBy: 'core' }
    );
    voice.markStopped();
  }, [engine.core, voice]);

  const handleSpeakGreeting = useCallback(() => {
    void handleSpeakText('ORION est opérationnel. En attente de vos instructions.');
  }, [handleSpeakText]);

  const supervision = engine.core.getSupervisionSnapshot({
    syncLifecycle: false,
    probe: {
      bridgeReachable: runtimeSnapshot.bridgeReachable,
      modelReachable: runtimeSnapshot.modelReachable,
      externalSearchEnabled: preferences.externalSearchEnabled,
      personalMemoryEnabled: preferences.personalMemoryEnabled,
      hasBackupSupport: true,
    },
    hasBackup: hasExportedBackup,
    availableDiskMb: bridgeStatus?.storage.freeMb ??
      (runtimeProfile?.availableStorageBytes != null
        ? Math.round(runtimeProfile.availableStorageBytes / (1024 * 1024))
        : null),
    resourceOverrides: {
      ...(bridgeStatus?.memory.availableMb != null
        ? { availableRamMb: bridgeStatus.memory.availableMb }
        : runtimeProfile?.availableRamBytes != null
          ? { availableRamMb: Math.round(runtimeProfile.availableRamBytes / (1024 * 1024)) }
          : {}),
      ...(bridgeStatus?.memory.totalMb != null
        ? { totalRamMb: bridgeStatus.memory.totalMb }
        : runtimeProfile?.totalRamBytes != null
          ? { totalRamMb: Math.round(runtimeProfile.totalRamBytes / (1024 * 1024)) }
          : {}),
      ...(bridgeStatus?.storage.freeMb != null
        ? { availableStorageMb: bridgeStatus.storage.freeMb }
        : runtimeProfile?.availableStorageBytes != null
          ? { availableStorageMb: Math.round(runtimeProfile.availableStorageBytes / (1024 * 1024)) }
          : {}),
      ...(bridgeStatus?.cpuCores != null
        ? { cpuCores: bridgeStatus.cpuCores }
        : runtimeProfile?.cpuCores != null
          ? { cpuCores: runtimeProfile.cpuCores }
          : {}),
      batteryPercent: runtimeProfile?.batteryPercent ?? null,
      networkAvailable: isOnline,
    },
    modelGatewayHealth: engine.router.healthSnapshot(),
  });

  return (
    <div
      className="flex min-h-screen w-full"
      style={{
        backgroundColor: 'var(--orion-bg)',
        color: 'var(--orion-text)',
      }}
    >
      <OrionSidebar
        currentPage={page}
        onSelectPage={setPage}
        mobileOpen={mobileNavOpen}
        onCloseMobile={() => setMobileNavOpen(false)}
        memoryCount={memories.length}
        knowledgeCount={knowledge.length}
        historyCount={history.length}
      />

      <div className="flex min-w-0 flex-1 flex-col">
        {/* Top Bar matching MainActivity.kt header contract */}
        <header
          className="sticky top-0 z-30 flex h-16 items-center justify-between gap-4 border-b px-4 sm:px-6"
          style={{
            backgroundColor: 'var(--orion-bg)',
            borderColor: 'var(--orion-divider)',
          }}
        >
          <div className="flex min-w-0 items-center gap-3">
            <button
              type="button"
              onClick={() => setMobileNavOpen(true)}
              className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl border lg:hidden"
              style={{
                borderColor: 'var(--orion-border)',
                color: 'var(--orion-text)',
              }}
              aria-label="Ouvrir le menu"
            >
              <Menu className="h-5 w-5" />
            </button>
            <h1
              className="truncate font-display text-base font-bold tracking-wide sm:text-lg"
              style={{ color: 'var(--orion-accent)' }}
            >
              ORION / {PAGE_TITLES[page]}
            </h1>
          </div>

          <button
            type="button"
            onClick={() => setPage('PARAMETRES')}
            className="flex h-10 shrink-0 items-center gap-2 rounded-xl px-4 text-sm font-semibold whitespace-nowrap"
            style={{
              backgroundColor: 'var(--orion-accent)',
              color: 'var(--orion-accent-ink)',
            }}
            aria-label="Ouvrir les paramètres"
          >
            <Settings className="h-4 w-4" />
            <span className="hidden sm:inline">Paramètres</span>
          </button>
        </header>

        {!isOnline && (
          <div
            role="status"
            className="flex items-center gap-2.5 border-b px-4 py-2 text-xs sm:px-6"
            style={{
              backgroundColor: 'var(--orion-panel)',
              borderColor: 'var(--orion-warning)',
              color: 'var(--orion-warning)',
            }}
          >
            <WifiOff className="h-3.5 w-3.5 shrink-0" />
            <span>
              Mode hors ligne actif — la mémoire locale, les documents et les sauvegardes restent
              disponibles.
            </span>
          </div>
        )}

        {/* Main Viewport */}
        <main className="flex-1 overflow-y-auto px-4 py-6 sm:px-6 sm:py-8">
          {page === 'ACCUEIL' && (
            <HomeView
              runtimeSnapshot={runtimeSnapshot}
              runtimeProfile={runtimeProfile}
              onNavigate={setPage}
              onOpenRuntimeControls={() => setRuntimeModalOpen(true)}
              onSpeakGreeting={handleSpeakGreeting}
              memoryCount={memories.length}
              knowledgeCount={knowledge.length}
              historyCount={history.length}
            />
          )}

          {page === 'ATELIER' && (
            <WorkbenchView knowledge={knowledge} onNotify={notify} />
          )}

          {page === 'REUNION' && (
            <MeetingView onExecute={(request) => runOrchestratedMission(request)} />
          )}

          {page === 'AGENTS' && <AgentsView />}

          {page === 'PROFIL' && (
            <ProfileView
              preferences={preferences}
              runtimeProfile={runtimeProfile}
              runtimeSnapshot={runtimeSnapshot}
              memoryCount={memories.length}
              knowledgeCount={knowledge.length}
              historyCount={history.length}
              taskCount={taskStats.total}
              completedTaskCount={taskStats.completed}
              grantedCapabilities={capabilities.filter((c) => c.granted).length}
              totalCapabilities={capabilities.length}
            />
          )}

          {page === 'VAULT' && (
            <VaultView
              preferences={preferences}
              onClearBridgeToken={() => {
                updatePreferences({ termuxBridgeToken: '', termuxRuntimeId: '' });
                notify('Jeton passerelle Termux effacé.');
                void refreshRuntime();
              }}
              onClearAuthorityAnchor={() => {
                updatePreferences({
                  authorityAnchor: null,
                  authorityAnchorStatus: AuthorityStorageStatus.NOT_PROVISIONED,
                });
                notify('Racine d’autorité locale effacée.');
              }}
            />
          )}

          {page === 'SYNC' && <SyncView onNotify={notify} />}

          {page === 'MESSAGERIE' && (
            <ChatView
              history={history}
              sending={sending}
              pendingMessage={pendingMessage}
              onSendMessage={(msg) => void processMessage(msg)}
              onStartVoice={handleStartVoiceListening}
              recognitionSupported={voice.recognitionSupported}
              voiceListening={voice.voiceState === 'ÉCOUTE EN COURS'}
            />
          )}

          {page === 'VOIX' && (
            <VoiceView
              voiceState={voice.voiceState}
              lastTranscript={voice.lastTranscript}
              recognitionSupported={voice.recognitionSupported}
              synthesisSupported={voice.synthesisSupported}
              onStartListening={handleStartVoiceListening}
              onStopVoice={handleStopVoice}
              onTestSpeech={() => {
                void handleSpeakText('Le système vocal est prêt.');
              }}
            />
          )}

          {page === 'INTELLIGENCE' && (
            <IntelligenceView
              runtimeSnapshot={runtimeSnapshot}
              runtimeProfile={runtimeProfile}
              bridgeStatus={bridgeStatus}
              pillars={supervision.pillars}
              specializedDomains={engine.core.listSpecializedDomains()}
              transversalGroups={engine.core.listTransversalGroups()}
              memorySpaces={engine.core.listMemorySpacePolicies()}
              memoryCounts={engine.core.getMemorySpacesManager().getCounts({
                personal: memories.filter((m) => (m.scope ?? 'personal') === 'personal').length,
                operational: memories.filter((m) => m.scope === 'mission').length,
                knowledge: knowledge.length,
                system: engine.core.getAuditLog().length,
              })}
              sensors={engine.core.getSensors()}
              queueStatus={engine.core.getQueueStatus()}
              interactionRules={engine.core.getInteractionRules()}
              auditLog={engine.core.getAuditLog()}
              architectureOverview={engine.core.getArchitectureOverview()}
              connections={supervision.connections}
              resourceEvaluation={supervision.resources}
              supervision={supervision}
              onInvokeDomain={(id, input) => {
                const res = engine.core.invokeDomain(id, input);
                bumpCoreUi();
                notify(
                  res.ok
                    ? `Domaine « ${res.domainName} » exécuté via CORE (retour IDLE).`
                    : `Domaine « ${res.domainName} » : ${res.errorCode ?? 'erreur'}.`
                );
                return res;
              }}
              onInvokeDomainWithModel={async (id, input) => {
                const res = await engine.core.invokeDomainWithLocalModel(id, input, true);
                bumpCoreUi();
                notify(
                  res.requiresQwen
                    ? `Domaine « ${res.domainName} » : résultat déterministe conservé ; analyse Qwen locale indisponible ou non autorisée.`
                    : `Analyse locale complémentaire terminée pour « ${res.domainName} ».`
                );
                return res;
              }}
              onToggleGroup={(id, active, explicitConsent) => {
                const res = active
                  ? engine.core.activateTransversalGroup(id, explicitConsent)
                  : engine.core.suspendTransversalGroup(id);
                if (!res.ok && res.reason) notify(res.reason);
                if (res.ok && id === 7 && !active) voice.markStopped();
                bumpCoreUi();
              }}
              onToggleSensor={(sensor, enabled) => {
                const res = engine.core.setSensor(sensor, enabled, true);
                if (!res.ok && res.reason) {
                  notify(res.reason);
                } else {
                  notify(
                    `${sensor === 'camera' ? 'Caméra' : 'Microphone'} ${enabled ? 'activé(e) explicitement' : 'désactivé(e)'}.`
                  );
                }
                if (res.ok && sensor === 'microphone' && !enabled) voice.markStopped();
                bumpCoreUi();
              }}
              candidates={engine.candidates}
              healthSnapshot={engine.router.healthSnapshot()}
              checking={checkingRuntime}
              onRefresh={() => void refreshRuntime()}
              onNavigate={setPage}
            />
          )}

          {page === 'MEMOIRE' && (
            <MemoryView
              memories={memories}
              conflicts={conflicts}
              knowledge={knowledge}
              history={history}
              experiential={engine.core.getMemorySpacesManager().listRecords('experiential', 'user')}
              vaultUnlocked={engine.core.getMemorySpacesManager().isVaultUnlocked()}
              privateVaultRecords={engine.core.getMemorySpacesManager().listRecords('private_vault', 'user')}
              onAddSpaceRecord={(space, title, content) => {
                const res = engine.core.getMemorySpacesManager().record(
                  space,
                  { title, content, source: 'manual:user' },
                  { personalMemoryEnabled: preferences.personalMemoryEnabled }
                );
                if (!res.ok) {
                  notify(res.reason ?? 'Impossible d’enregistrer cette entrée.');
                  return;
                }
                if (space === 'experiential') {
                  saveExperientialRecords(engine.core.getMemorySpacesManager().snapshotExperiential());
                  notify('Leçon enregistrée dans la mémoire expérientielle.');
                } else {
                  notify('Entrée stockée dans le coffre privé (session isolée / sauvegarde chiffrée uniquement).');
                }
                bumpCoreUi();
              }}
              onRemoveSpaceRecord={(space, id) => {
                engine.core.getMemorySpacesManager().removeRecord(space, id, 'user');
                if (space === 'experiential') {
                  saveExperientialRecords(engine.core.getMemorySpacesManager().snapshotExperiential());
                }
                bumpCoreUi();
              }}
              onToggleVaultLock={(unlocked) => {
                const result = engine.core.getMemorySpacesManager().setVaultUnlocked(unlocked, true);
                if (!result.allowed) {
                  notify(result.reason ?? 'Coffre privé indisponible.');
                  return;
                }
                notify('Coffre privé verrouillé.');
                bumpCoreUi();
              }}
              onAddMemory={(subject, predicate, value, content, scope) => {
                handleAddMemory(subject, predicate, value, content, 'manual:user', scope);
              }}
              onRemoveMemory={(id) => {
                engine.core.removeMemoryFact(id);
                const next = engine.core.getMemoryFacts();
                saveMemoryFacts(next);
                setMemories(next);
              }}
              onClearMemories={() => {
                engine.core.clearMemoryFacts();
                const next = engine.core.getMemoryFacts();
                saveMemoryFacts(next);
                setMemories(next);
                notify('Mémoire utilisateur effacée.');
              }}
              onRemoveKnowledge={(index) => {
                const next = knowledgeRef.current.filter((_, idx) => idx !== index);
                knowledgeRef.current = next;
                saveKnowledgeItems(next);
                setKnowledge(next);
              }}
              onClearKnowledge={() => {
                knowledgeRef.current = [];
                saveKnowledgeItems([]);
                setKnowledge([]);
                notify('Base de connaissances effacée.');
              }}
              onClearHistory={() => {
                historyRef.current = [];
                saveConversationHistory([], 200);
                setHistory([]);
                notify('Historique conversationnel effacé.');
              }}
            />
          )}

          {page === 'MODULES' && (
            <ModulesView
              architectureOverview={engine.core.getArchitectureOverview()}
              interfaceRoutes={Object.entries(PAGE_TITLES).map(([id, title]) => ({ id, title }))}
              onTestVision={handleTestVision}
              onTestMedia={handleTestMedia}
              bridgeStatus={bridgeStatus}
              capabilities={capabilities}
              importingDocument={importingDocument}
              kiwixLibrary={engine.core.getKiwixLibrary()}
              availableStorageMb={bridgeStatus?.storage.freeMb ?? null}
              onNotify={notify}
              onNavigate={setPage}
              onImportDocument={(file) => void handleImportDocument(file)}
              onTestSearch={async (query) => {
                if (!prefsRef.current.externalSearchEnabled) {
                  notify(
                    'La recherche externe Wikipédia FR est désactivée dans les paramètres de confidentialité.'
                  );
                  return [];
                }
                return engine.searchEngine.search(query, 5);
              }}
            />
          )}

          {page === 'TACHES' && (
            <TasksView
              tasks={tasks}
              stats={taskStats}
              onAddTask={(params) => {
                const created = engine.core.addPersonalTask(params);
                const updated = engine.core.getPersonalTasks();
                savePersonalTasks(updated);
                setTasks(updated);
                if (created) notify('Tâche personnelle ajoutée via CORE.');
                else notify('Le gestionnaire de tâches CORE est indisponible ou les paramètres sont invalides.');
              }}
              onSetStatus={(id, status) => {
                engine.core.setPersonalTaskStatus(id, status);
                const updated = engine.core.getPersonalTasks();
                savePersonalTasks(updated);
                setTasks(updated);
              }}
              onRemoveTask={(id) => {
                engine.core.removePersonalTask(id);
                const updated = engine.core.getPersonalTasks();
                savePersonalTasks(updated);
                setTasks(updated);
              }}
              onClearTasks={() => {
                engine.core.clearPersonalTasks();
                savePersonalTasks([]);
                setTasks([]);
                notify('Tâches personnelles effacées via CORE.');
              }}
            />
          )}

          {page === 'MASTER_AGENT' && (
            <MasterAgentView
              history={missionHistory}
              onExecute={runOrchestratedMission}
              onClearHistory={() => {
                missionHistoryRef.current = [];
                saveMissionHistory([], 30);
                setMissionHistory([]);
                notify('Historique des missions effacé.');
              }}
            />
          )}

          {page === 'PARAMETRES' && (
            <SettingsView
              preferences={preferences}
              onChangeTheme={handleChangeTheme}
              onSaveBridgeToken={(token) => {
                updatePreferences({ termuxBridgeToken: token, termuxRuntimeId: '' });
                notify('Jeton enregistré. Vérification de la passerelle locale…');
                void refreshRuntime();
              }}
              onUnpairTermux={() => {
                updatePreferences({ termuxBridgeToken: '', termuxRuntimeId: '' });
                notify('Appareil dissocié.');
                void refreshRuntime();
              }}
              onApproveAuthorityAnchor={(fingerprintSha256) => {
                updatePreferences({
                  authorityAnchor: {
                    rootFingerprintSha256: fingerprintSha256,
                    manifestVersion: 0,
                    manifestDigestSha256: 'en attente de vérification bridge',
                    approvedAtMillis: Date.now(),
                  },
                  authorityAnchorStatus: AuthorityStorageStatus.VALID,
                });
                notify(
                  'Empreinte enregistrée localement. La révocation reste désactivée tant qu’aucun manifeste signé n’est vérifié.'
                );
              }}
              onExportBackup={handleExportBackup}
              onImportBackup={handleImportBackup}
              onTestHomeAssistant={handleTestHomeAssistant}
              onRunBackupSelfTest={handleRunBackupSelfTest}
              onTogglePersonalMemory={(enabled) => {
                updatePreferences({ personalMemoryEnabled: enabled });
                notify(
                  enabled
                    ? 'Mémoire personnelle réactivée.'
                    : 'Mémoire personnelle mise en pause (la mémoire de mission reste active).'
                );
              }}
              onToggleExternalSearch={(enabled) => {
                updatePreferences({ externalSearchEnabled: enabled });
                if (!enabled) {
                  engine.searchEngine.clearCache();
                }
                notify(
                  enabled
                    ? 'Recherche externe Wikipédia FR autorisée.'
                    : 'Recherche externe désactivée et cache purgé — fonctionnement 100 % local.'
                );
              }}
              onNavigate={setPage}
              onNotify={notify}
            />
          )}
        </main>
      </div>

      {/* Runtime Controls Modal */}
      <OrionModal
        open={runtimeModalOpen}
        title="Démarrage unifié ORION"
        onClose={() => setRuntimeModalOpen(false)}
      >
        <p className="mb-4 text-xs leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
          {runtimeSnapshot.detail}
        </p>
        <div className="space-y-2.5">
          <button
            type="button"
            onClick={() => {
              void refreshRuntime();
              setRuntimeModalOpen(false);
            }}
            className="w-full rounded-xl border px-4 py-3 text-left text-sm font-medium"
            style={{
              backgroundColor: 'var(--orion-bg)',
              borderColor: 'var(--orion-border)',
            }}
          >
            Vérifier la disponibilité
          </button>
          <button
            type="button"
            onClick={() => {
              const next = !preferences.termuxAutoStart;
              updatePreferences({ termuxAutoStart: next });
              notify(
                next
                  ? 'Démarrage automatique mémorisé dans les préférences.'
                  : 'Démarrage automatique désactivé.'
              );
              setRuntimeModalOpen(false);
            }}
            className="w-full rounded-xl border px-4 py-3 text-left text-sm font-medium"
            style={{
              backgroundColor: 'var(--orion-bg)',
              borderColor: 'var(--orion-border)',
            }}
          >
            {preferences.termuxAutoStart
              ? 'Désactiver le démarrage automatique'
              : 'Activer le démarrage automatique'}
          </button>
          <div
            className="rounded-xl border px-4 py-3 text-xs"
            style={{
              borderColor: 'var(--orion-border)',
              color: 'var(--orion-text-muted)',
            }}
          >
            Le lancement et l’arrêt direct des scripts Termux (RUN_COMMAND) sont réservés à
            l’application Android native. Dans le navigateur, démarrez manuellement la passerelle
            sur <span className="font-mono-data">localhost:8080</span> pour activer Qwen local.
          </div>
        </div>
      </OrionModal>

      <OrionToast message={toast} onDismiss={() => setToast(null)} />
    </div>
  );
};
