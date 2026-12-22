import React, { useRef, useState } from 'react';
import {
  Brain,
  Compass,
  Database,
  FileUp,
  Globe,
  Library,
  Mic,
  Search,
  Shield,
  ShieldCheck,
  Trash2,
} from 'lucide-react';
import {
  OrionCapabilityDescriptor,
  OrionKnowledgeItem,
  OrionPageId,
} from '../core/types';
import { OrionModal } from '../components/OrionModal';
import { KiwixLibraryPanel } from '../components/KiwixLibraryPanel';
import { toSafeExternalUrl } from '../core/OrionApiAdapter';
import {
  DEFAULT_STORAGE_RESERVE_MB,
  KiwixCatalogEntry,
  LARGE_DOWNLOAD_THRESHOLD_MB,
  OrionKiwixLibrary,
} from '../core/OrionKiwixLibrary';

interface ModulesViewProps {
  capabilities: OrionCapabilityDescriptor[];
  importingDocument: boolean;
  kiwixLibrary?: OrionKiwixLibrary;
  bridgeToken?: string;
  availableStorageMb?: number | null;
  onNotify?: (message: string) => void;
  onNavigate: (page: OrionPageId) => void;
  onImportDocument: (file: File) => void;
  onTestSearch: (query: string) => Promise<OrionKnowledgeItem[]>;
}

export const ModulesView: React.FC<ModulesViewProps> = ({
  capabilities,
  importingDocument,
  kiwixLibrary,
  bridgeToken = '',
  availableStorageMb = null,
  onNotify,
  onNavigate,
  onImportDocument,
  onTestSearch,
}) => {
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const zimFileInputRef = useRef<HTMLInputElement | null>(null);
  const [searchModalOpen, setSearchModalOpen] = useState(false);
  const [searchQuery, setSearchQuery] = useState('');
  const [searchResults, setSearchResults] = useState<OrionKnowledgeItem[] | null>(null);
  const [searching, setSearching] = useState(false);
  const [systemModalOpen, setSystemModalOpen] = useState(false);
  const [kiwixModalOpen, setKiwixModalOpen] = useState(false);\n  const [remoteKiwixOpen, setRemoteKiwixOpen] = useState(false);
  const [kiwixQuery, setKiwixQuery] = useState('');
  const [kiwixTick, setKiwixTick] = useState(0);
  const [kiwixConsent, setKiwixConsent] = useState(false);
  const [selectedKiwixId, setSelectedKiwixId] = useState<string | null>(null);
  const [expectedShaInput, setExpectedShaInput] = useState('');
  const [kiwixFeedback, setKiwixFeedback] = useState<string | null>(null);
  const [verifyingZim, setVerifyingZim] = useState(false);
  const verifyTargetIdRef = useRef<string | null>(null);

  const handleFileChange = (event: React.ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0];
    event.target.value = '';
    if (file) onImportDocument(file);
  };

  const handleSearch = async (event: React.FormEvent) => {
    event.preventDefault();
    const trimmed = searchQuery.trim();
    if (!trimmed) return;
    setSearching(true);
    try {
      const results = await onTestSearch(trimmed);
      setSearchResults(results);
    } finally {
      setSearching(false);
    }
  };

  const modules = [
    {
      title: 'Intelligence artificielle',
      description: 'État du moteur Qwen / Termux, profil matériel et diagnostic du routeur.',
      icon: Brain,
      action: () => onNavigate('INTELLIGENCE'),
    },
    {
      title: 'Voix',
      description: 'Reconnaissance et synthèse vocale française via Web Speech API.',
      icon: Mic,
      action: () => onNavigate('VOIX'),
    },
    {
      title: 'Mémoire',
      description: 'Conservation locale structurée, base de connaissances et historique.',
      icon: Database,
      action: () => onNavigate('MEMOIRE'),
    },
    {
      title: 'Recherche',
      description:
        'Recherche distante via Wikipédia en français. Tester une requête et examiner les sources.',
      icon: Globe,
      action: () => setSearchModalOpen(true),
    },
    {
      title: 'Master Agent',
      description:
        'Décomposer une demande, mobiliser la mémoire et la recherche, puis coordonner la synthèse.',
      icon: Compass,
      action: () => onNavigate('MASTER_AGENT'),
    },
    {
      title: 'Importer un document',
      description: importingDocument
        ? 'Import et extraction du document en cours…'
        : 'Importer TXT, Markdown, CSV, JSON, XML, DOCX, XLSX ou PPTX dans la base locale.',
      icon: FileUp,
      action: () => fileInputRef.current?.click(),
    },
    {
      title: 'Système',
      description: 'Registre des capacités CORE et état des autorisations du navigateur.',
      icon: Shield,
      action: () => setSystemModalOpen(true),
    },
    ...(kiwixLibrary
      ? [
          {
            title: 'Bibliothèque hors ligne Kiwix / ZIM',
            description:
              'Catalogue hors ligne, contrôle du budget stockage et vérification SHA-256 réelle.',
            icon: Library,
            action: () => setKiwixModalOpen(true),
          },
        ]
      : []),
  ];

  const kiwixEntries: KiwixCatalogEntry[] = kiwixLibrary
    ? kiwixLibrary.searchCatalog(kiwixQuery)
    : [];
  const kiwixSummary = kiwixLibrary ? kiwixLibrary.getSummary() : null;
  void kiwixTick;

  const handlePlanKiwixDownload = (entryId: string) => {
    if (!kiwixLibrary) return;
    const freeMb = availableStorageMb ?? 2048;
    const plan = kiwixLibrary.planDownload(entryId, {
      freeMb,
      userAuthorizedLargeDownload: kiwixConsent,
    });
    setSelectedKiwixId(entryId);
    setKiwixFeedback(
      plan.commandHint ? `${plan.reason}\nCommande Termux : ${plan.commandHint}` : plan.reason,
    );
    if (!plan.allowed && onNotify) onNotify(plan.reason);
  };

  const handleTriggerVerifyZim = (entryId: string) => {
    verifyTargetIdRef.current = entryId;
    zimFileInputRef.current?.click();
  };

  const handleVerifyZimFile = async (event: React.ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0];
    event.target.value = '';
    const targetId = verifyTargetIdRef.current;
    if (!file || !targetId || !kiwixLibrary) return;
    setVerifyingZim(true);
    try {
      const bytes = await file.arrayBuffer();
      const { verification } = await kiwixLibrary.verifyEntryBytes(
        targetId,
        bytes,
        expectedShaInput.trim() ? expectedShaInput.trim() : undefined,
      );
      setKiwixTick((t) => t + 1);
      setKiwixFeedback(
        `${verification.reason}\nFichier : ${file.name} (${file.size} octets)\nSHA-256 calculé : ${verification.computedSha256}`,
      );
      onNotify?.(verification.reason);
    } catch (err) {
      const message = err instanceof Error ? err.message : 'Échec de la vérification SHA-256.';
      setKiwixFeedback(message);
      onNotify?.(message);
    } finally {
      setVerifyingZim(false);
    }
  };

  const handleRemoveKiwixEntry = (entryId: string) => {
    if (!kiwixLibrary) return;
    kiwixLibrary.removeEntry(entryId, true);
    setKiwixTick((t) => t + 1);
    setKiwixFeedback('Entrée réinitialisée à RESSOURCE_ABSENTE.');
    onNotify?.('Référence Kiwix réinitialisée.');
  };

  return (
    <div className="mx-auto w-full max-w-4xl space-y-6">
      <div>
        <h2 className="font-display text-2xl font-bold">Architecture ORION</h2>
        <p className="mt-1 text-sm" style={{ color: 'var(--orion-text-muted)' }}>
          Modules connectés au CORE et orchestrés selon les autorisations disponibles.
        </p>
      </div>

      <input
        ref={fileInputRef}
        type="file"
        accept=".txt,.md,.csv,.json,.xml,.docx,.xlsx,.pptx,.pdf,.jpg,.jpeg,.png,.webp"
        onChange={handleFileChange}
        className="hidden"
      />

      <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
        {modules.map((mod) => {
          const Icon = mod.icon;
          return (
            <button
              key={mod.title}
              type="button"
              onClick={mod.action}
              disabled={mod.title === 'Importer un document' && importingDocument}
              className="flex flex-col gap-2 rounded-2xl border p-5 text-left transition-colors hover:opacity-95 disabled:opacity-50"
              style={{
                backgroundColor: 'var(--orion-panel)',
                borderColor: 'var(--orion-border)',
              }}
            >
              <div className="flex items-center justify-between gap-3">
                <h3
                  className="font-display text-base font-semibold"
                  style={{ color: 'var(--orion-accent)' }}
                >
                  {mod.title}
                </h3>
                <Icon className="h-4 w-4 shrink-0 opacity-80" />
              </div>
              <p className="text-sm leading-relaxed" style={{ color: 'var(--orion-text)' }}>
                {mod.description}
              </p>
            </button>
          );
        })}
      </div>

      {/* Live Wikipedia FR Search Modal */}
      <OrionModal
        open={searchModalOpen}
        title="Recherche Wikipédia FR"
        onClose={() => setSearchModalOpen(false)}
        maxWidthClass="max-w-2xl"
      >
        <p className="mb-4 text-xs" style={{ color: 'var(--orion-text-muted)' }}>
          ORION interroge directement l’API publique de Wikipédia en français. Dans un navigateur,
          les adaptateurs DuckDuckGo Instant Answer et Bing RSS sont limités par CORS et restent
          côté natif Android/Termux.
        </p>

        <form onSubmit={handleSearch} className="flex gap-2">
          <div className="relative flex-1">
            <Search
              className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2"
              style={{ color: 'var(--orion-text-muted)' }}
            />
            <input
              type="text"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              placeholder="Rechercher un sujet…"
              className="h-10 w-full rounded-lg border pl-9 pr-3 text-sm"
              style={{
                backgroundColor: 'var(--orion-bg)',
                borderColor: 'var(--orion-border)',
                color: 'var(--orion-text)',
              }}
            />
          </div>
          <button
            type="submit"
            disabled={!searchQuery.trim() || searching}
            className="rounded-lg px-4 text-sm font-semibold disabled:opacity-40 whitespace-nowrap"
            style={{
              backgroundColor: 'var(--orion-accent)',
              color: 'var(--orion-accent-ink)',
            }}
          >
            {searching ? 'Recherche…' : 'Rechercher'}
          </button>
        </form>

        {searchResults && (
          <div className="mt-4 max-h-80 space-y-3 overflow-y-auto pr-1">
            {searchResults.length === 0 ? (
              <p className="text-sm" style={{ color: 'var(--orion-text-muted)' }}>
                Aucun résultat trouvé pour cette requête.
              </p>
            ) : (
              searchResults.map((item, idx) => (
                <div
                  key={idx}
                  className="rounded-xl border p-3.5 text-sm"
                  style={{
                    backgroundColor: 'var(--orion-bg)',
                    borderColor: 'var(--orion-border)',
                  }}
                >
                  <div className="font-semibold" style={{ color: 'var(--orion-accent)' }}>
                    {item.title}
                  </div>
                  <p className="mt-1 text-xs leading-relaxed">{item.content}</p>
                  {item.source && (() => {
                    const safeHref = toSafeExternalUrl(item.source);
                    return safeHref ? (
                      <a
                        href={safeHref}
                        target="_blank"
                        rel="noopener noreferrer"
                        className="mt-1.5 inline-block text-xs underline break-all"
                        style={{ color: 'var(--orion-accent)' }}
                      >
                        {item.source}
                      </a>
                    ) : (
                      <span
                        className="mt-1.5 inline-block text-xs break-all"
                        style={{ color: 'var(--orion-text-muted)' }}
                      >
                        {item.source}
                      </span>
                    );
                  })()}
                </div>
              ))
            )}
          </div>
        )}
      </OrionModal>

      {/* Capability Registry Modal */}
      <OrionModal
        open={systemModalOpen}
        title="Registre des capacités ORION"
        onClose={() => setSystemModalOpen(false)}
        maxWidthClass="max-w-2xl"
      >
        <div className="max-h-96 divide-y overflow-y-auto pr-1" style={{ borderColor: 'var(--orion-border)' }}>
          {capabilities.map((cap) => (
            <div
              key={cap.id}
              className="flex flex-col justify-between gap-1 py-3 sm:flex-row sm:items-start"
              style={{ borderColor: 'var(--orion-border)' }}
            >
              <div className="space-y-0.5 pr-3">
                <div className="text-sm font-semibold">
                  {cap.title}{' '}
                  <span className="font-mono-data text-xs opacity-60">({cap.id})</span>
                </div>
                <p className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>
                  {cap.description}
                </p>
              </div>
              <span
                className="shrink-0 text-xs font-semibold whitespace-nowrap"
                style={{
                  color: cap.granted ? 'var(--orion-success)' : 'var(--orion-warning)',
                }}
              >
                {cap.granted ? 'Autorisée' : 'Indisponible'}
              </span>
            </div>
          ))}
        </div>
      </OrionModal>

      {/* Kiwix / ZIM Offline Library Modal */}
      {kiwixLibrary && (
        <OrionModal
          open={kiwixModalOpen}
          title="Bibliothèque hors ligne Kiwix / ZIM"
          onClose={() => setKiwixModalOpen(false)}
          maxWidthClass="max-w-3xl"
        >
          <button
            type="button"
            onClick={() => setRemoteKiwixOpen(true)}
            className="mb-3 rounded-lg border px-3 py-2 text-xs font-semibold"
            style={{ borderColor: 'var(--orion-border)' }}
          >
            Ouvrir la bibliothèque Termux connectée
          </button>
          <input
            ref={zimFileInputRef}
            type="file"
            onChange={(e) => void handleVerifyZimFile(e)}
            className="hidden"
          />
          <div className="space-y-4">
            <p className="text-xs leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
              Aucune archive <span className="font-mono-data">.zim</span> n’est préinstallée : l’état initial
              reste honnêtement <span className="font-mono-data">RESSOURCE_ABSENTE</span>. Stockage pris en
              compte :{' '}
              <span className="font-mono-data">
                {availableStorageMb != null
                  ? `${Math.round(availableStorageMb)} Mo (mesuré Termux)`
                  : '2048 Mo (estimation navigateur)'}
              </span>
              , réserve de sécurité obligatoire :{' '}
              <span className="font-mono-data">{DEFAULT_STORAGE_RESERVE_MB} Mo</span>.
            </p>

            {kiwixSummary && (
              <div className="flex flex-wrap gap-4 font-mono-data text-xs tabular-nums">
                <span>Catalogue : {kiwixSummary.totalEntries}</span>
                <span>Absentes : {kiwixSummary.absentCount}</span>
                <span>Vérifiées : {kiwixSummary.verifiedCount}</span>
              </div>
            )}

            <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
              <input
                type="text"
                value={kiwixQuery}
                onChange={(e) => setKiwixQuery(e.target.value)}
                placeholder="Filtrer le catalogue (ex. wikipédia, médicale)…"
                className="h-10 rounded-lg border px-3 text-sm"
                style={{
                  backgroundColor: 'var(--orion-bg)',
                  borderColor: 'var(--orion-border)',
                  color: 'var(--orion-text)',
                }}
              />
              <input
                type="text"
                value={expectedShaInput}
                onChange={(e) => setExpectedShaInput(e.target.value)}
                placeholder="SHA-256 officiel attendu (optionnel, 64 hex)"
                className="h-10 rounded-lg border px-3 font-mono-data text-xs"
                style={{
                  backgroundColor: 'var(--orion-bg)',
                  borderColor: 'var(--orion-border)',
                  color: 'var(--orion-text)',
                }}
              />
            </div>

            <label className="flex items-center gap-2 text-xs">
              <input
                type="checkbox"
                checked={kiwixConsent}
                onChange={(e) => setKiwixConsent(e.target.checked)}
              />
              <span>
                J’autorise explicitement la préparation de téléchargements dépassant{' '}
                {LARGE_DOWNLOAD_THRESHOLD_MB} Mo.
              </span>
            </label>

            {kiwixFeedback && (
              <pre
                className="whitespace-pre-wrap break-all rounded-xl border p-3 font-mono-data text-xs"
                style={{
                  backgroundColor: 'var(--orion-bg)',
                  borderColor: 'var(--orion-border)',
                  color: 'var(--orion-text)',
                }}
              >
                {kiwixFeedback}
              </pre>
            )}

            <div className="max-h-80 space-y-2.5 overflow-y-auto pr-1">
              {kiwixEntries.map((entry) => (
                <div
                  key={entry.id}
                  className="rounded-xl border p-3.5 text-xs space-y-2"
                  style={{
                    backgroundColor: 'var(--orion-bg)',
                    borderColor:
                      selectedKiwixId === entry.id
                        ? 'var(--orion-accent)'
                        : 'var(--orion-border)',
                  }}
                >
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <span className="text-sm font-semibold">{entry.title}</span>
                    <span
                      className="font-mono-data font-semibold"
                      style={{
                        color:
                          entry.status === 'VERIFIE'
                            ? 'var(--orion-success)'
                            : entry.status === 'ERREUR_INTEGRITE'
                              ? 'var(--orion-danger)'
                              : 'var(--orion-warning)',
                      }}
                    >
                      {entry.status}
                    </span>
                  </div>
                  <p style={{ color: 'var(--orion-text-muted)' }}>{entry.description}</p>
                  <div className="flex flex-wrap items-center justify-between gap-2 font-mono-data opacity-80">
                    <span>
                      {entry.filename} · ~{entry.sizeMb} Mo · {entry.language.toUpperCase()}
                    </span>
                    <div className="flex flex-wrap items-center gap-2 font-sans">
                      <button
                        type="button"
                        onClick={() => handlePlanKiwixDownload(entry.id)}
                        className="rounded-lg border px-2.5 py-1 text-xs font-medium"
                        style={{
                          borderColor: 'var(--orion-border)',
                          color: 'var(--orion-accent)',
                        }}
                      >
                        Vérifier budget / plan
                      </button>
                      <button
                        type="button"
                        disabled={verifyingZim}
                        onClick={() => handleTriggerVerifyZim(entry.id)}
                        className="flex items-center gap-1 rounded-lg border px-2.5 py-1 text-xs font-medium disabled:opacity-50"
                        style={{
                          borderColor: 'var(--orion-border)',
                          color: 'var(--orion-text)',
                        }}
                      >
                        <ShieldCheck className="h-3.5 w-3.5" />
                        Vérifier SHA-256 local
                      </button>
                      {(entry.installed || entry.downloadedBytes > 0) && (
                        <button
                          type="button"
                          onClick={() => handleRemoveKiwixEntry(entry.id)}
                          className="flex items-center gap-1 rounded-lg border px-2 py-1 text-xs"
                          style={{
                            borderColor: 'var(--orion-border)',
                            color: 'var(--orion-danger)',
                          }}
                          aria-label={`Réinitialiser ${entry.title}`}
                        >
                          <Trash2 className="h-3.5 w-3.5" />
                        </button>
                      )}
                    </div>
                  </div>
                </div>
              ))}
            </div>
          </div>
        </OrionModal>
      )}
      <KiwixLibraryPanel
        open={remoteKiwixOpen}
        onClose={() => setRemoteKiwixOpen(false)}
        bridgeToken={bridgeToken}
      />
    </div>
  );
};
