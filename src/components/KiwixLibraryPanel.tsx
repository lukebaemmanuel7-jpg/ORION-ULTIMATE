import React, { useEffect, useMemo, useState } from 'react';
import { OrionApiAdapter, OrionKiwixCatalogueEntry, OrionKiwixSearchResult, OrionKiwixStatusPayload } from '../core/OrionApiAdapter';
import { formatBytes } from '../core/OrionStorage';
import { OrionModal } from './OrionModal';

interface KiwixLibraryPanelProps {
  open: boolean;
  onClose: () => void;
  bridgeToken: string;
}

export const KiwixLibraryPanel: React.FC<KiwixLibraryPanelProps> = ({
  open,
  onClose,
  bridgeToken,
}) => {
  const api = useMemo(
    () => new OrionApiAdapter({ tokenProvider: () => bridgeToken }),
    [bridgeToken]
  );
  const [status, setStatus] = useState<OrionKiwixStatusPayload | null>(null);
  const [catalogueQuery, setCatalogueQuery] = useState('');
  const [catalogue, setCatalogue] = useState<OrionKiwixCatalogueEntry[]>([]);
  const [localQuery, setLocalQuery] = useState('');
  const [localResults, setLocalResults] = useState<OrionKiwixSearchResult[]>([]);
  const [article, setArticle] = useState<{ title: string; text: string; truncated: boolean } | null>(null);
  const [pendingDownload, setPendingDownload] = useState<OrionKiwixCatalogueEntry | null>(null);
  const [busy, setBusy] = useState('');
  const [error, setError] = useState('');

  const refreshStatus = async () => {
    if (!bridgeToken.trim()) {
      setStatus(null);
      return;
    }
    const result = await api.getKiwixStatus();
    if (result.ok) {
      setStatus(result.data);
      setError('');
    } else {
      setStatus(null);
      setError(result.message);
    }
  };

  useEffect(() => {
    if (open) void refreshStatus();
  }, [open, bridgeToken]);

  const runCatalogueSearch = async (event: React.FormEvent) => {
    event.preventDefault();
    if (!catalogueQuery.trim()) return;
    setBusy('catalogue');
    setError('');
    setCatalogue([]);
    setPendingDownload(null);
    try {
      const result = await api.searchKiwixCatalogue(catalogueQuery, 30, 25000);
      if (result.ok) setCatalogue(result.data);
      else setError(result.message);
    } finally {
      setBusy('');
    }
  };

  const downloadEntry = async (entry: OrionKiwixCatalogueEntry, confirmed = false) => {
    if (!Number.isSafeInteger(entry.size_bytes) || (entry.size_bytes ?? 0) <= 0) {
      setError('Taille OPDS inconnue : téléchargement bloqué pour éviter une acquisition non bornée.');
      return;
    }
    if (!confirmed && entry.size_bytes > 256 * 1024 * 1024) {
      setPendingDownload(entry);
      return;
    }
    setBusy('download');
    setError('');
    try {
      const result = await api.downloadKiwixEntry(
        entry,
        confirmed ? entry.size_bytes ?? undefined : undefined,
        120000
      );
      if (result.ok) {
        setPendingDownload(null);
        await refreshStatus();
      } else {
        if (result.status === 409) {
          setPendingDownload(entry);
          setError('Le serveur demande une confirmation supplémentaire. Vérifiez la taille annoncée avant de confirmer.');
        } else {
          setError(result.message);
        }
      }
    } finally {
      setBusy('');
    }
  };

  const runLocalSearch = async (event: React.FormEvent) => {
    event.preventDefault();
    if (!localQuery.trim()) return;
    setBusy('local-search');
    setError('');
    setLocalResults([]);
    setArticle(null);
    try {
      const result = await api.searchKiwix(localQuery, undefined, 20, 10000);
      if (result.ok) setLocalResults(result.data);
      else setError(result.status === 503
        ? 'Lecteur libzim absent ou indisponible. Les archives peuvent être conservées, mais la recherche locale nécessite python-libzim.'
        : result.message);
    } finally {
      setBusy('');
    }
  };

  const readArticle = async (item: OrionKiwixSearchResult) => {
    setBusy('article');
    setError('');
    try {
      const result = await api.readKiwixArticle(item.sha256, item.path, 15000);
      if (result.ok) {
        setArticle({ title: result.data.title, text: result.data.text, truncated: result.data.truncated });
      } else {
        setError(result.message);
      }
    } finally {
      setBusy('');
    }
  };

  const readerAvailable = status?.reader?.available === true;

  return (
    <OrionModal
      open={open}
      title="Bibliothèque hors ligne Kiwix / ZIM"
      onClose={onClose}
      maxWidthClass="max-w-3xl"
    >
      {!bridgeToken.trim() ? (
        <p className="text-sm" style={{ color: 'var(--orion-warning)' }}>
          Configurez d’abord le jeton de la passerelle Termux dans les paramètres ORION.
        </p>
      ) : (
        <>
          <section className="rounded-xl border p-3" style={{ borderColor: 'var(--orion-border)', backgroundColor: 'var(--orion-bg)' }}>
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div>
                <div className="text-sm font-semibold">État de la bibliothèque</div>
                <div className="mt-1 text-xs" style={{ color: 'var(--orion-text-muted)' }}>
                  {status
                    ? \`\${status.verified}/\${status.registered} archive(s) vérifiée(s) · \${formatBytes(status.used_bytes)} utilisées\`
                    : 'État non disponible'}
                </div>
              </div>
              <button
                type="button"
                onClick={() => void refreshStatus()}
                className="rounded-lg border px-3 py-2 text-xs font-semibold"
                style={{ borderColor: 'var(--orion-border)' }}
              >
                Actualiser
              </button>
            </div>
            <div className="mt-2 text-xs" style={{ color: readerAvailable ? 'var(--orion-success)' : 'var(--orion-warning)' }}>
              {readerAvailable
                ? 'Lecteur local libzim disponible.'
                : 'Lecteur libzim absent : le catalogue et le stockage restent préparés, la lecture locale est indisponible.'}
            </div>
            {status && (
              <div className="mt-2 text-xs" style={{ color: 'var(--orion-text-muted)' }}>
                Budget automatique : {formatBytes(status.automatic_storage_budget_bytes)}.
              </div>
            )}
          </section>

          <section className="mt-4 space-y-3">
            <div className="text-sm font-semibold">Catalogue public OPDS</div>
            <p className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>
              La recherche interroge le catalogue Kiwix. Aucun fichier n’est téléchargé sans action explicite.
            </p>
            <form onSubmit={runCatalogueSearch} className="flex gap-2">
              <input
                value={catalogueQuery}
                onChange={(event) => setCatalogueQuery(event.target.value)}
                placeholder="Ex. physique, mathématiques, médecine…"
                className="h-10 min-w-0 flex-1 rounded-lg border px-3 text-sm"
                style={{ backgroundColor: 'var(--orion-bg)', borderColor: 'var(--orion-border)', color: 'var(--orion-text)' }}
              />
              <button
                type="submit"
                disabled={!catalogueQuery.trim() || busy === 'catalogue'}
                className="rounded-lg px-3 text-xs font-semibold disabled:opacity-40"
                style={{ backgroundColor: 'var(--orion-accent)', color: 'var(--orion-accent-ink)' }}
              >
                {busy === 'catalogue' ? 'Recherche…' : 'Chercher'}
              </button>
            </form>
            {catalogue.map((entry) => (
              <div key={entry.id || entry.download_url} className="rounded-lg border p-3" style={{ borderColor: 'var(--orion-border)' }}>
                <div className="text-sm font-semibold">{entry.title}</div>
                <div className="mt-1 text-xs" style={{ color: 'var(--orion-text-muted)' }}>
                  {[entry.author, entry.language, entry.size_bytes ? formatBytes(entry.size_bytes) : 'Taille inconnue'].filter(Boolean).join(' · ')}
                </div>
                {entry.description && <p className="mt-2 text-xs leading-relaxed">{entry.description.slice(0, 500)}</p>}
                <div className="mt-2 flex flex-wrap gap-2">
                  <button
                    type="button"
                    disabled={busy === 'download' || !Number.isSafeInteger(entry.size_bytes) || (entry.size_bytes ?? 0) <= 0}
                    onClick={() => void downloadEntry(entry)}
                    className="rounded-lg border px-3 py-2 text-xs font-semibold disabled:opacity-40"
                    style={{ borderColor: 'var(--orion-border)' }}
                  >
                    Télécharger
                  </button>
                </div>
              </div>
            ))}
            {pendingDownload && (
              <div className="rounded-lg border p-3" style={{ borderColor: 'var(--orion-warning)' }}>
                <div className="text-sm font-semibold">Confirmation de téléchargement volumineux</div>
                <p className="mt-1 text-xs">
                  {pendingDownload.title} · {formatBytes(pendingDownload.size_bytes)}
                </p>
                <p className="mt-1 text-xs" style={{ color: 'var(--orion-text-muted)' }}>
                  Confirmez explicitement cette archive avant son téléchargement. L’espace et l’empreinte seront contrôlés.
                </p>
                <button
                  type="button"
                  disabled={busy === 'download'}
                  onClick={() => void downloadEntry(pendingDownload, true)}
                  className="mt-3 rounded-lg px-3 py-2 text-xs font-semibold disabled:opacity-40"
                  style={{ backgroundColor: 'var(--orion-accent)', color: 'var(--orion-accent-ink)' }}
                >
                  {busy === 'download' ? 'Téléchargement…' : 'Confirmer le téléchargement'}
                </button>
              </div>
            )}
          </section>

          <section className="mt-5 space-y-3 border-t pt-4" style={{ borderColor: 'var(--orion-border)' }}>
            <div className="text-sm font-semibold">Recherche dans les archives locales</div>
            <form onSubmit={runLocalSearch} className="flex gap-2">
              <input
                value={localQuery}
                onChange={(event) => setLocalQuery(event.target.value)}
                placeholder="Rechercher dans les ZIM vérifiés…"
                className="h-10 min-w-0 flex-1 rounded-lg border px-3 text-sm"
                style={{ backgroundColor: 'var(--orion-bg)', borderColor: 'var(--orion-border)', color: 'var(--orion-text)' }}
              />
              <button
                type="submit"
                disabled={!localQuery.trim() || busy === 'local-search' || !readerAvailable}
                className="rounded-lg border px-3 text-xs font-semibold disabled:opacity-40"
                style={{ borderColor: 'var(--orion-border)' }}
              >
                {busy === 'local-search' ? 'Recherche…' : 'Rechercher'}
              </button>
            </form>
            {localResults.map((item, index) => (
              <div key={\`\${item.sha256}:\${item.path}:\${index}\`} className="rounded-lg border p-3" style={{ borderColor: 'var(--orion-border)' }}>
                <div className="text-sm font-semibold">{item.title}</div>
                <div className="mt-1 text-xs" style={{ color: 'var(--orion-text-muted)' }}>{item.book_title}</div>
                {item.snippet && <p className="mt-1 text-xs">{item.snippet}</p>}
                <button
                  type="button"
                  disabled={busy === 'article'}
                  onClick={() => void readArticle(item)}
                  className="mt-2 text-xs font-semibold underline"
                  style={{ color: 'var(--orion-accent)' }}
                >
                  Lire l’article
                </button>
              </div>
            ))}
            {article && (
              <article className="max-h-72 overflow-y-auto rounded-lg border p-3" style={{ borderColor: 'var(--orion-border)', backgroundColor: 'var(--orion-bg)' }}>
                <h4 className="text-sm font-semibold">{article.title}</h4>
                <pre className="mt-2 whitespace-pre-wrap break-words text-xs leading-relaxed">{article.text}</pre>
                {article.truncated && <p className="mt-2 text-xs" style={{ color: 'var(--orion-warning)' }}>Article tronqué à la limite de lecture.</p>}
              </article>
            )}
          </section>

          {error && <p className="mt-4 text-xs" style={{ color: 'var(--orion-warning)' }}>{error}</p>}
        </>
      )}
    </OrionModal>
  );
};
