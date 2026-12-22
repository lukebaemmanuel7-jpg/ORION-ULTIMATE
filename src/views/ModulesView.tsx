import React, { useRef, useState } from 'react';
import {
  Brain,
  BookOpen,
  Compass,
  Database,
  FileUp,
  Globe,
  Mic,
  Search,
  Shield,
} from 'lucide-react';
import {
  OrionCapabilityDescriptor,
  OrionKnowledgeItem,
  OrionPageId,
} from '../core/types';
import { OrionModal } from '../components/OrionModal';
import { toSafeExternalUrl } from '../core/OrionApiAdapter';
import { KiwixLibraryPanel } from '../components/KiwixLibraryPanel';

interface ModulesViewProps {
  capabilities: OrionCapabilityDescriptor[];
  importingDocument: boolean;
  onNavigate: (page: OrionPageId) => void;
  onImportDocument: (file: File) => void;
  onTestSearch: (query: string) => Promise<OrionKnowledgeItem[]>;
  bridgeToken: string;
}

export const ModulesView: React.FC<ModulesViewProps> = ({
  capabilities,
  importingDocument,
  onNavigate,
  onImportDocument,
  onTestSearch,
  bridgeToken,
}) => {
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const [searchModalOpen, setSearchModalOpen] = useState(false);
  const [searchQuery, setSearchQuery] = useState('');
  const [searchResults, setSearchResults] = useState<OrionKnowledgeItem[] | null>(null);
  const [searching, setSearching] = useState(false);
  const [systemModalOpen, setSystemModalOpen] = useState(false);
  const [kiwixModalOpen, setKiwixModalOpen] = useState(false);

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
      title: 'Bibliothèque hors ligne',
      description: 'Catalogue Kiwix, acquisition ZIM avec consentement et lecture locale des archives vérifiées.',
      icon: BookOpen,
      action: () => setKiwixModalOpen(true),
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
  ];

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

      <KiwixLibraryPanel
        open={kiwixModalOpen}
        onClose={() => setKiwixModalOpen(false)}
        bridgeToken={bridgeToken}
      />
    </div>
  );
};
