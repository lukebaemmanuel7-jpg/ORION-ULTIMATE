import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Menu, Settings } from 'lucide-react';
import {
  AuthorityStorageStatus,
  BackupConflictPolicy,
  OrionConversationTurn,
  OrionKnowledgeItem,
  OrionMemoryFact,
  OrionMemoryRelation,
  OrionPageId,
  OrionPreferences,
  OrionRuntimeProfile,
  OrionRuntimeSnapshot,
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
  TermuxQwenModelGateway,
  getRegisteredCapabilities,
  inspectLocalRuntime,
  loadConversationHistory,
  loadKnowledgeItems,
  loadMemoryFacts,
  loadPreferences,
  probeRuntimeProfile,
  saveConversationHistory,
  saveKnowledgeItems,
  saveMemoryFacts,
  savePreferences,
} from './core/OrionStorage';
import { OrionSidebar } from './components/OrionSidebar';
import { OrionModal, OrionToast } from './components/OrionModal';
import { useOrionVoice } from './hooks/useOrionVoice';
import { HomeView } from './views/HomeView';
import { ChatView } from './views/ChatView';
import { VoiceView } from './views/VoiceView';
import { IntelligenceView } from './views/IntelligenceView';
import { MemoryView } from './views/MemoryView';
import { ModulesView } from './views/ModulesView';
import { MasterAgentView } from './views/MasterAgentView';
import { SettingsView } from './views/SettingsView';

const PAGE_TITLES: Record<OrionPageId, string> = {
  ACCUEIL: 'CENTRE DE COMMANDE',
  MESSAGERIE: 'MESSAGERIE',
  VOIX: 'ASSISTANT VOCAL',
  INTELLIGENCE: 'INTELLIGENCE',
  MEMOIRE: 'MÉMOIRE',
  MODULES: 'MODULES',
  MASTER_AGENT: 'MASTER AGENT',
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

  const memoryStoreRef = useRef<OrionIntelligentMemory | null>(null);
  if (!memoryStoreRef.current) {
    memoryStoreRef.current = new OrionIntelligentMemory(loadMemoryFacts());
  }

  const [memories, setMemories] = useState<OrionMemoryFact[]>(() =>
    memoryStoreRef.current!.snapshot()
  );
  const [knowledge, setKnowledge] = useState<OrionKnowledgeItem[]>(() => loadKnowledgeItems());
  const [history, setHistory] = useState<string[]>(() => loadConversationHistory(200));

  const knowledgeRef = useRef(knowledge);
  knowledgeRef.current = knowledge;
  const historyRef = useRef(history);
  historyRef.current = history;
  const prefsRef = useRef(preferences);
  prefsRef.current = preferences;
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

  const searchLocalKnowledge = useCallback((query: string, limit: number): OrionKnowledgeItem[] => {
    const terms = query
      .toLowerCase()
      .split(/[^\p{L}\p{N}]+/u)
      .filter((t) => t.length >= 2);
    if (terms.length === 0) return [];
    return knowledgeRef.current
      .map((item) => {
        const hay = `${item.title} ${item.content}`.toLowerCase();
        const score = terms.reduce((acc, t) => acc + (hay.includes(t) ? 1 : 0), 0);
        return { item, score };
      })
      .filter((entry) => entry.score > 0)
      .sort((a, b) => b.score - a.score)
      .slice(0, limit)
      .map((entry) => entry.item);
  }, []);

  const searchMemoryItems = useCallback((query: string, limit: number): OrionKnowledgeItem[] => {
    return memoryStoreRef.current!.search(query, limit).map((hit) => ({
      title: `${hit.fact.subject} — ${hit.fact.predicate}`,
      content: hit.fact.content,
      source: hit.fact.source,
    }));
  }, []);

  const engine = useMemo(() => {
    const searchEngine = new OrionUnifiedSearchEngine([new WikipediaSearchProvider()]);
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
      searchProvider: searchEngine,
    });
    const masterAgent = new OrionMasterAgent(specialists);
    const core = new OrionCore({
      modelGateway: router,
      searchMemory: searchMemoryItems,
      searchLocalKnowledge,
      saveKnowledge: persistKnowledgeItem,
      searchProvider: searchEngine,
      masterAgent,
    });

    return { searchEngine, router, core, candidates };
  }, [persistKnowledgeItem, searchLocalKnowledge, searchMemoryItems]);

  const refreshRuntime = useCallback(async () => {
    setCheckingRuntime(true);
    try {
      const [profile, snapshot] = await Promise.all([
        probeRuntimeProfile(),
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
    (subject: string, predicate: string, value: string, content: string, source = 'manual:user') => {
      const result = memoryStoreRef.current!.remember({
        subject,
        predicate,
        value,
        content,
        source,
        confidence: 0.95,
        tags: ['utilisateur', 'explicite'],
      });
      const snapshot = memoryStoreRef.current!.snapshot();
      saveMemoryFacts(snapshot);
      setMemories(snapshot);

      if (result.relation === OrionMemoryRelation.DUPLICATE) {
        notify('Cette information est déjà présente dans la mémoire locale.');
      } else if (result.relation === OrionMemoryRelation.CONTRADICTION) {
        notify('Mémoire enregistrée — une contradiction avec un fait existant a été détectée.');
      } else {
        notify('Information enregistrée dans la mémoire locale ORION.');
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
          'conversation:user-explicit'
        );
        const saved = result.relation !== OrionMemoryRelation.DUPLICATE;
        finishAssistantTurn(
          saved
            ? "C'est enregistré dans la mémoire locale ORION."
            : 'Cette information est vide ou déjà présente dans la mémoire locale.'
        );
        return;
      }

      if (trimmed.toLowerCase().includes('paramètre')) {
        finishAssistantTurn('Ouverture des paramètres.');
        setPage('PARAMETRES');
        return;
      }
      if (trimmed.toLowerCase().includes('module')) {
        finishAssistantTurn('Ouverture des modules.');
        setPage('MODULES');
        return;
      }
      if (trimmed.toLowerCase().includes('mémoire')) {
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
        const doc = await parseImportedDocument(file);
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
        window.setTimeout(() => URL.revokeObjectURL(url), 1000);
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

        if (result.payload.preferences?.theme) {
          updatePreferences({ theme: result.payload.preferences.theme });
        }

        notify(`Restauration terminée : ${result.importedFiles} fichier(s) importé(s).`);
      } catch (err) {
        notify(err instanceof Error ? err.message : 'Échec de la restauration.');
      }
    },
    [notify, preferences, updatePreferences]
  );

  const conflicts = useMemo(() => memoryStoreRef.current!.conflicts(), [memories]);
  const capabilities = useMemo(
    () => getRegisteredCapabilities(voice.recognitionSupported),
    [voice.recognitionSupported]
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

        {/* Main Viewport */}
        <main className="flex-1 overflow-y-auto px-4 py-6 sm:px-6 sm:py-8">
          {page === 'ACCUEIL' && (
            <HomeView
              runtimeSnapshot={runtimeSnapshot}
              onNavigate={setPage}
              onOpenRuntimeControls={() => setRuntimeModalOpen(true)}
              onSpeakGreeting={handleSpeakGreeting}
              memoryCount={memories.length}
              knowledgeCount={knowledge.length}
              historyCount={history.length}
            />
          )}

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
              onAddMemory={(subject, predicate, value, content) => {
                handleAddMemory(subject, predicate, value, content, 'manual:user');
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
              onTestSearch={(query) => engine.searchEngine.search(query, 5)}
            />
          )}

          {page === 'MASTER_AGENT' && (
            <MasterAgentView onExecute={(request) => engine.core.orchestrateRequest(request)} />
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
