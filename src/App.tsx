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
import { OrionApiAdapter } from './core/OrionApiAdapter';
import { OrionIntelligentMemory } from './core/OrionIntelligentMemory';
import { OrionMasterAgent, createBuiltInSpecialists } from './core/OrionMasterAgent';
import { OrionTaskManager } from './core/OrionTaskManager';
import {
  OrionUnifiedSearchEngine,
  TermuxWebResearchProvider,
  WikipediaSearchProvider,
} from './core/OrionUnifiedSearchEngine';
import {
  exportEncryptedDataArchive,
  importEncryptedDataArchive,
} from './core/OrionDataBackup';
import { parseImportedDocument } from './core/OrionDocumentParser';
import { searchDocumentPassagesHybrid } from './core/OrionRagIndex';
import { OrionEmbeddingAdapter } from './core/OrionEmbeddingAdapter';
import {
  TermuxQwenModelGateway,
  getRegisteredCapabilities,
  inspectLocalRuntime,
  loadConversationHistory,
  loadKnowledgeItems,
  loadMemoryFacts,
  loadMissionHistory,
  loadPersonalTasks,
  loadPreferences,
  probeRuntimeProfile,
  saveConversationHistory,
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

  const knowledgeRef = useRef(knowledge);
  knowledgeRef.current = knowledge;
  const historyRef = useRef(history);
  historyRef.current = history;
  const missionHistoryRef = useRef(missionHistory);
  missionHistoryRef.current = missionHistory;
  const prefsRef = useRef(preferences);
  prefsRef.current = preferences;

  const embeddingAdapterRef = useRef<OrionEmbeddingAdapter | null>(null);
  if (!embeddingAdapterRef.current) {
    embeddingAdapterRef.current = new OrionEmbeddingAdapter(
      () => prefsRef.current.termuxBridgeToken
    );
  }
  const pageRef = useRef(page);
  pageRef.current = page;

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

  const searchLocalKnowledge = useCallback(async (
    query: string,
    limit: number
  ): Promise<OrionKnowledgeItem[]> => {
    return searchDocumentPassagesHybrid(
      knowledgeRef.current,
      query,
      (texts) => embeddingAdapterRef.current!.embed(texts),
      limit
    );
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
    const searchEngine = new OrionUnifiedSearchEngine([
      new TermuxWebResearchProvider(() => prefsRef.current.termuxBridgeToken),
      new WikipediaSearchProvider(),
    ]);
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
    const core = new OrionCore({
      modelGateway: router,
      searchMemory: searchMemoryItems,
      searchLocalKnowledge,
      saveKnowledge: persistKnowledgeItem,
      searchProvider: consentGatedSearchProvider,
      masterAgent,
      externalSearchEnabled: () => prefsRef.current.externalSearchEnabled,
    });

    return { searchEngine, router, core, candidates };
  }, [persistKnowledgeItem, searchLocalKnowledge, searchMemoryItems]);

  const refreshRuntime = useCallback(async () => {
    setCheckingRuntime(true);
    try {
      const [profile, snapshot] = await Promise.all([
        probeRuntimeProfile(prefsRef.current.termuxBridgeToken),
        inspectLocalRuntime(prefsRef.current.termuxBridgeToken),
      ]);
      setRuntimeProfile(profile);
      setRuntimeSnapshot(snapshot);
    } finally {
      setCheckingRuntime(false);
    }
  }, []);

  useEffect(() => {
    void refreshRuntime();
  }, [refreshRuntime]);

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
      voice.stop();
    } else {
      speakNextAssistantTurnRef.current = true;
      setPage('MESSAGERIE');
      processMessageRef.current(transcript);
    }
  });

  const finishAssistantTurn = useCallback(
    (answer: string) => {
      setPendingMessage(null);
      setSending(false);
      appendHistory(`ORION: ${answer}`);
      if (speakNextAssistantTurnRef.current) {
        speakNextAssistantTurnRef.current = false;
        voice.speak(answer);
      }
    },
    [appendHistory, voice]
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
      const result = memoryStoreRef.current!.remember({
        subject,
        predicate,
        value,
        content,
        source,
        scope,
        confidence: 0.95,
        tags: scope === 'mission' ? ['mission', 'explicite'] : ['utilisateur', 'explicite'],
      });
      const snapshot = memoryStoreRef.current!.snapshot();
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
    [notify]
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
      setImportingDocument(true);
      notify('Import du document en cours…');
      try {
        const extension = file.name.toLowerCase().split('.').pop() ?? '';
        let doc: { title: string; content: string; source: string };
        if (file.type === 'image/png' || file.type === 'image/jpeg' || extension === 'png' || extension === 'jpg' || extension === 'jpeg') {
          const bridgeToken = prefsRef.current.termuxBridgeToken.trim();
          if (!bridgeToken) {
            throw new Error("L'OCR local des images nécessite une passerelle Termux appairée et Tesseract installé.");
          }
          const ocr = await new OrionApiAdapter({ tokenProvider: () => bridgeToken }).ocrImage(file);
          if (!ocr.ok) throw new Error(ocr.message);
          doc = {
            title: file.name.slice(0, 180),
            content: ocr.data.text,
            source: 'ocr:tesseract-termux',
          };
        } else {
          doc = await parseImportedDocument(file);
        }
        const saved = persistKnowledgeItem(doc);
        if (!saved) {
          notify('Document déjà présent dans la base de connaissances.');
        } else {
          notify('Document enregistré dans la base de connaissances ORION.');
        }
      } catch (err) {
        notify(err instanceof Error ? err.message : "Échec de l'importation du document.");
      } finally {
        setImportingDocument(false);
      }
    },
    [notify, persistKnowledgeItem]
  );

  const handleExportBackup = useCallback(
    async (passphrase: string) => {
      try {
        const encrypted = await exportEncryptedDataArchive(
          {
            memories: memoryStoreRef.current!.snapshot(),
            knowledge: knowledgeRef.current,
            history: historyRef.current,
            tasks: taskManagerRef.current!.snapshot(),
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
        notify('Sauvegarde ORION DATA chiffrée créée et téléchargée.');
      } catch (err) {
        notify(err instanceof Error ? err.message : 'Échec de la sauvegarde.');
      }
    },
    [notify, preferences]
  );

  const handleImportBackup = useCallback(
    async (file: File, passphrase: string, policy: BackupConflictPolicy) => {
      try {
        const bytes = new Uint8Array(await file.arrayBuffer());
        const result = await importEncryptedDataArchive(
          bytes,
          passphrase,
          {
            memories: memoryStoreRef.current!.snapshot(),
            knowledge: knowledgeRef.current,
            history: historyRef.current,
            tasks: taskManagerRef.current!.snapshot(),
            preferences,
          },
          policy
        );

        memoryStoreRef.current!.restore(result.payload.memories);
        const nextMemories = memoryStoreRef.current!.snapshot();
        saveMemoryFacts(nextMemories);
        setMemories(nextMemories);

        knowledgeRef.current = result.payload.knowledge;
        saveKnowledgeItems(result.payload.knowledge);
        setKnowledge(result.payload.knowledge);

        historyRef.current = result.payload.history;
        saveConversationHistory(result.payload.history, 200);
        setHistory(result.payload.history);

        if (result.payload.tasks) {
          taskManagerRef.current!.restore(result.payload.tasks);
          const nextTasks = taskManagerRef.current!.snapshot();
          savePersonalTasks(nextTasks);
          setTasks(nextTasks);
        }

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

        notify(`Restauration terminée : ${result.importedFiles} fichier(s) importé(s).`);
      } catch (err) {
        notify(err instanceof Error ? err.message : 'Échec de la restauration.');
      }
    },
    [notify, preferences, updatePreferences]
  );

  const conflicts = useMemo(() => memoryStoreRef.current!.conflicts(), [memories]);
  const taskStats = useMemo(() => taskManagerRef.current!.stats(), [tasks]);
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

  const handleSpeakGreeting = useCallback(() => {
    const ok = voice.speak('ORION est opérationnel. En attente de vos instructions.');
    if (!ok) {
      notify("La synthèse vocale n'est pas disponible sur ce navigateur.");
    }
  }, [notify, voice]);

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
              onStartVoice={() => {
                const ok = voice.startListening();
                if (!ok) notify('Reconnaissance vocale indisponible sur ce navigateur.');
              }}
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
              onStartListening={() => {
                const ok = voice.startListening();
                if (!ok) notify('Reconnaissance vocale indisponible sur ce navigateur.');
              }}
              onStopVoice={voice.stop}
              onTestSpeech={() => {
                voice.speak('Le système vocal est prêt.');
              }}
            />
          )}

          {page === 'INTELLIGENCE' && (
            <IntelligenceView
              runtimeSnapshot={runtimeSnapshot}
              runtimeProfile={runtimeProfile}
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
              onAddMemory={(subject, predicate, value, content, scope) => {
                handleAddMemory(subject, predicate, value, content, 'manual:user', scope);
              }}
              onRemoveMemory={(id) => {
                memoryStoreRef.current!.remove(id);
                const next = memoryStoreRef.current!.snapshot();
                saveMemoryFacts(next);
                setMemories(next);
              }}
              onClearMemories={() => {
                memoryStoreRef.current!.clear();
                saveMemoryFacts([]);
                setMemories([]);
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
              capabilities={capabilities}
              importingDocument={importingDocument}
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
              bridgeToken={preferences.termuxBridgeToken}
            />
          )}

          {page === 'TACHES' && (
            <TasksView
              tasks={tasks}
              stats={taskStats}
              onAddTask={(params) => {
                taskManagerRef.current!.add(params);
                const next = taskManagerRef.current!.snapshot();
                savePersonalTasks(next);
                setTasks(next);
                notify('Tâche personnelle ajoutée.');
              }}
              onSetStatus={(id, status) => {
                taskManagerRef.current!.setStatus(id, status);
                const next = taskManagerRef.current!.snapshot();
                savePersonalTasks(next);
                setTasks(next);
              }}
              onRemoveTask={(id) => {
                taskManagerRef.current!.remove(id);
                const next = taskManagerRef.current!.snapshot();
                savePersonalTasks(next);
                setTasks(next);
              }}
              onClearTasks={() => {
                taskManagerRef.current!.clear();
                savePersonalTasks([]);
                setTasks([]);
                notify('Tâches personnelles effacées.');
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
