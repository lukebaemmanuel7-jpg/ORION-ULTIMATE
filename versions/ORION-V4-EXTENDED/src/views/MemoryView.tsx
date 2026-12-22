import React, { useMemo, useState } from 'react';
import { AlertTriangle, Lock, Plus, Search, Trash2, Unlock } from 'lucide-react';
import { OrionKnowledgeItem, OrionMemoryFact, OrionMemoryScope } from '../core/types';
import { OrionMemorySpaceRecord } from '../core/OrionMemorySpaces';
import { OrionModal } from '../components/OrionModal';
import { toSafeExternalUrl } from '../core/OrionApiAdapter';

interface MemoryViewProps {
  memories: OrionMemoryFact[];
  conflicts: Array<[OrionMemoryFact, OrionMemoryFact]>;
  knowledge: OrionKnowledgeItem[];
  history: string[];
  experiential?: OrionMemorySpaceRecord[];
  vaultUnlocked?: boolean;
  privateVaultRecords?: OrionMemorySpaceRecord[];
  onAddSpaceRecord?: (space: 'experiential' | 'private_vault', title: string, content: string) => void;
  onRemoveSpaceRecord?: (space: 'experiential' | 'private_vault', id: string) => void;
  onToggleVaultLock?: (unlocked: boolean) => void;
  onAddMemory: (
    subject: string,
    predicate: string,
    value: string,
    content: string,
    scope: OrionMemoryScope
  ) => void;
  onRemoveMemory: (id: string) => void;
  onClearMemories: () => void;
  onRemoveKnowledge: (index: number) => void;
  onClearKnowledge: () => void;
  onClearHistory: () => void;
}

type ConfirmTarget = 'MEMORY' | 'KNOWLEDGE' | 'HISTORY' | null;

export const MemoryView: React.FC<MemoryViewProps> = ({
  memories,
  conflicts,
  knowledge,
  history,
  experiential = [],
  vaultUnlocked = false,
  privateVaultRecords = [],
  onAddSpaceRecord,
  onRemoveSpaceRecord,
  onToggleVaultLock,
  onAddMemory,
  onRemoveMemory,
  onClearMemories,
  onRemoveKnowledge,
  onClearKnowledge,
  onClearHistory,
}) => {
  const [filter, setFilter] = useState('');
  const [expTitle, setExpTitle] = useState('');
  const [expContent, setExpContent] = useState('');
  const [vaultTitle, setVaultTitle] = useState('');
  const [vaultContent, setVaultContent] = useState('');
  const [scopeFilter, setScopeFilter] = useState<'ALL' | OrionMemoryScope>('ALL');
  const [confirmTarget, setConfirmTarget] = useState<ConfirmTarget>(null);
  const [addOpen, setAddOpen] = useState(false);
  const [subject, setSubject] = useState('Utilisateur');
  const [predicate, setPredicate] = useState('information déclarée');
  const [value, setValue] = useState('');
  const [content, setContent] = useState('');
  const [scope, setScope] = useState<OrionMemoryScope>('personal');

  const normalizedFilter = filter.trim().toLowerCase();

  const filteredMemories = useMemo(() => {
    return memories.filter((m) => {
      const factScope: OrionMemoryScope = m.scope ?? 'personal';
      if (scopeFilter !== 'ALL' && factScope !== scopeFilter) return false;
      if (!normalizedFilter) return true;
      return `${m.subject} ${m.predicate} ${m.value} ${m.content} ${m.source}`
        .toLowerCase()
        .includes(normalizedFilter);
    });
  }, [memories, normalizedFilter, scopeFilter]);

  const filteredKnowledge = useMemo(() => {
    if (!normalizedFilter) return knowledge;
    return knowledge.filter((k) =>
      `${k.title} ${k.content} ${k.source ?? ''}`.toLowerCase().includes(normalizedFilter)
    );
  }, [knowledge, normalizedFilter]);

  const filteredHistory = useMemo(() => {
    if (!normalizedFilter) return history;
    return history.filter((h) => h.toLowerCase().includes(normalizedFilter));
  }, [history, normalizedFilter]);

  const handleAddSubmit = (event: React.FormEvent) => {
    event.preventDefault();
    if (!subject.trim() || !predicate.trim() || !value.trim()) return;
    onAddMemory(
      subject.trim(),
      predicate.trim(),
      value.trim(),
      content.trim() || value.trim(),
      scope
    );
    setValue('');
    setContent('');
    setAddOpen(false);
  };

  return (
    <div className="mx-auto w-full max-w-4xl space-y-8">
      {/* Search & Primary Action */}
      <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
        <div className="relative flex-1">
          <Search
            className="pointer-events-none absolute left-3.5 top-1/2 h-4 w-4 -translate-y-1/2"
            style={{ color: 'var(--orion-text-muted)' }}
          />
          <input
            type="text"
            value={filter}
            onChange={(e) => setFilter(e.target.value)}
            placeholder="Filtrer la mémoire, les connaissances et l’historique…"
            className="h-11 w-full rounded-xl border pl-10 pr-4 text-sm"
            style={{
              backgroundColor: 'var(--orion-panel)',
              borderColor: 'var(--orion-border)',
              color: 'var(--orion-text)',
            }}
          />
        </div>
        <button
          type="button"
          onClick={() => setAddOpen(true)}
          className="flex h-11 shrink-0 items-center justify-center gap-2 rounded-xl px-4 text-sm font-semibold whitespace-nowrap"
          style={{
            backgroundColor: 'var(--orion-accent)',
            color: 'var(--orion-accent-ink)',
          }}
        >
          <Plus className="h-4 w-4" />
          Ajouter un fait
        </button>
      </div>

      {/* Contradiction Alert */}
      {conflicts.length > 0 && (
        <section
          className="rounded-2xl border p-5"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-warning)',
          }}
        >
          <div className="flex items-center gap-2 font-display text-sm font-semibold" style={{ color: 'var(--orion-warning)' }}>
            <AlertTriangle className="h-4 w-4 shrink-0" />
            <span>
              {conflicts.length} contradiction{conflicts.length > 1 ? 's' : ''} détectée
              {conflicts.length > 1 ? 's' : ''} en mémoire
            </span>
          </div>
          <ul className="mt-3 space-y-2 text-xs" style={{ color: 'var(--orion-text-muted)' }}>
            {conflicts.map(([a, b], idx) => (
              <li key={idx}>
                {a.subject} — {a.predicate} : « {a.value} » contre « {b.value} »
              </li>
            ))}
          </ul>
        </section>
      )}

      {/* Structured User Memory */}
      <section className="space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex flex-wrap items-center gap-3">
            <h2 className="font-display text-xl font-bold">
              Mémoire structurée{' '}
              <span className="font-mono-data text-sm font-normal opacity-60 tabular-nums">
                ({filteredMemories.length})
              </span>
            </h2>
            <div
              role="tablist"
              aria-label="Filtrer par portée mémoire"
              className="flex items-center gap-1 rounded-xl border p-1"
              style={{
                backgroundColor: 'var(--orion-panel)',
                borderColor: 'var(--orion-border)',
              }}
            >
              {(
                [
                  ['ALL', 'Toutes'],
                  ['personal', 'Personnelle'],
                  ['mission', 'Mission'],
                ] as Array<['ALL' | OrionMemoryScope, string]>
              ).map(([id, label]) => {
                const active = scopeFilter === id;
                return (
                  <button
                    key={id}
                    type="button"
                    role="tab"
                    aria-selected={active}
                    onClick={() => setScopeFilter(id)}
                    className="rounded-lg px-2.5 py-1 text-xs font-medium whitespace-nowrap transition-colors"
                    style={{
                      backgroundColor: active ? 'var(--orion-accent)' : 'transparent',
                      color: active ? 'var(--orion-accent-ink)' : 'var(--orion-text-muted)',
                    }}
                  >
                    {label}
                  </button>
                );
              })}
            </div>
          </div>
          {memories.length > 0 && (
            <button
              type="button"
              onClick={() => setConfirmTarget('MEMORY')}
              className="flex items-center gap-1.5 rounded-lg border px-3 py-1.5 text-xs font-medium"
              style={{
                borderColor: 'var(--orion-border)',
                color: 'var(--orion-danger)',
              }}
            >
              <Trash2 className="h-3.5 w-3.5" />
              Effacer la mémoire
            </button>
          )}
        </div>

        {filteredMemories.length === 0 ? (
          <div
            className="rounded-2xl border p-6 text-sm"
            style={{
              backgroundColor: 'var(--orion-panel)',
              borderColor: 'var(--orion-border)',
              color: 'var(--orion-text-muted)',
            }}
          >
            Aucune mémoire enregistrée. Utilisez « mémorise que … » dans la messagerie ou le bouton
            « Ajouter un fait ».
          </div>
        ) : (
          <div className="space-y-3">
            {filteredMemories.map((fact) => (
              <article
                key={fact.id}
                className="flex items-start justify-between gap-4 rounded-2xl border p-5"
                style={{
                  backgroundColor: 'var(--orion-panel)',
                  borderColor: 'var(--orion-border)',
                }}
              >
                <div className="min-w-0 space-y-1.5">
                  <h3
                    className="font-display text-sm font-semibold"
                    style={{ color: 'var(--orion-accent)' }}
                  >
                    {fact.subject} — {fact.predicate}
                  </h3>
                  <p className="text-sm leading-relaxed break-words">{fact.content}</p>
                  <div
                    className="text-xs tabular-nums"
                    style={{ color: 'var(--orion-text-muted)' }}
                  >
                    {(fact.scope ?? 'personal') === 'mission' ? 'Mission' : 'Personnelle'}
                    <span aria-hidden="true"> · </span>
                    Source : {fact.source}
                    <span aria-hidden="true"> · </span>
                    Confiance : {Math.round(fact.confidence * 100)} %
                    <span aria-hidden="true"> · </span>
                    {new Date(fact.createdAtMillis).toLocaleString('fr-FR')}
                  </div>
                </div>
                <button
                  type="button"
                  onClick={() => onRemoveMemory(fact.id)}
                  className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg border opacity-70 hover:opacity-100"
                  style={{ borderColor: 'var(--orion-border)' }}
                  aria-label="Supprimer cette mémoire"
                >
                  <Trash2 className="h-3.5 w-3.5" />
                </button>
              </article>
            ))}
          </div>
        )}
      </section>

      {/* Knowledge Base */}
      <section className="space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="font-display text-xl font-bold">
            Base de connaissances{' '}
            <span className="font-mono-data text-sm font-normal opacity-60 tabular-nums">
              ({filteredKnowledge.length})
            </span>
          </h2>
          {knowledge.length > 0 && (
            <button
              type="button"
              onClick={() => setConfirmTarget('KNOWLEDGE')}
              className="flex items-center gap-1.5 rounded-lg border px-3 py-1.5 text-xs font-medium"
              style={{
                borderColor: 'var(--orion-border)',
                color: 'var(--orion-danger)',
              }}
            >
              <Trash2 className="h-3.5 w-3.5" />
              Effacer les connaissances
            </button>
          )}
        </div>

        {filteredKnowledge.length === 0 ? (
          <div
            className="rounded-2xl border p-6 text-sm"
            style={{
              backgroundColor: 'var(--orion-panel)',
              borderColor: 'var(--orion-border)',
              color: 'var(--orion-text-muted)',
            }}
          >
            Aucune connaissance enregistrée. Les documents importés et les résultats Wikipédia FR
            pertinents apparaîtront ici.
          </div>
        ) : (
          <div className="space-y-3">
            {filteredKnowledge.map((item, idx) => (
              <article
                key={`${item.title}-${idx}`}
                className="flex items-start justify-between gap-4 rounded-2xl border p-5"
                style={{
                  backgroundColor: 'var(--orion-panel)',
                  borderColor: 'var(--orion-border)',
                }}
              >
                <div className="min-w-0 space-y-1.5">
                  <h3
                    className="font-display text-sm font-semibold"
                    style={{ color: 'var(--orion-accent)' }}
                  >
                    {item.title}
                  </h3>
                  <p className="text-sm leading-relaxed break-words">
                    {item.content.length > 420
                      ? `${item.content.slice(0, 420)}…`
                      : item.content}
                  </p>
                  {item.source && (() => {
                    const safeHref = toSafeExternalUrl(item.source);
                    return (
                      <div className="text-xs break-all" style={{ color: 'var(--orion-text-muted)' }}>
                        Source :{' '}
                        {safeHref ? (
                          <a
                            href={safeHref}
                            target="_blank"
                            rel="noopener noreferrer"
                            className="underline"
                            style={{ color: 'var(--orion-accent)' }}
                          >
                            {item.source}
                          </a>
                        ) : (
                          item.source
                        )}
                      </div>
                    );
                  })()}
                </div>
                <button
                  type="button"
                  onClick={() => onRemoveKnowledge(idx)}
                  className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg border opacity-70 hover:opacity-100"
                  style={{ borderColor: 'var(--orion-border)' }}
                  aria-label="Supprimer cette connaissance"
                >
                  <Trash2 className="h-3.5 w-3.5" />
                </button>
              </article>
            ))}
          </div>
        )}
      </section>

      {/* Conversation History */}
      <section className="space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="font-display text-xl font-bold">
            Historique conversationnel{' '}
            <span className="font-mono-data text-sm font-normal opacity-60 tabular-nums">
              ({filteredHistory.length})
            </span>
          </h2>
          {history.length > 0 && (
            <button
              type="button"
              onClick={() => setConfirmTarget('HISTORY')}
              className="flex items-center gap-1.5 rounded-lg border px-3 py-1.5 text-xs font-medium"
              style={{
                borderColor: 'var(--orion-border)',
                color: 'var(--orion-danger)',
              }}
            >
              <Trash2 className="h-3.5 w-3.5" />
              Effacer l’historique
            </button>
          )}
        </div>

        {filteredHistory.length === 0 ? (
          <div
            className="rounded-2xl border p-6 text-sm"
            style={{
              backgroundColor: 'var(--orion-panel)',
              borderColor: 'var(--orion-border)',
              color: 'var(--orion-text-muted)',
            }}
          >
            Aucun message enregistré sur cet appareil.
          </div>
        ) : (
          <div
            className="divide-y rounded-2xl border"
            style={{
              backgroundColor: 'var(--orion-panel)',
              borderColor: 'var(--orion-border)',
            }}
          >
            {filteredHistory.slice(-40).reverse().map((msg, idx) => (
              <div
                key={idx}
                className="px-5 py-3.5 text-sm leading-relaxed break-words"
                style={{ borderColor: 'var(--orion-border)' }}
              >
                {msg}
              </div>
            ))}
          </div>
        )}
      </section>

      {/* Experiential Memory */}
      {onAddSpaceRecord && (
        <section className="space-y-4">
          <h2 className="font-display text-xl font-bold">
            Mémoire expérientielle{' '}
            <span className="font-mono-data text-sm font-normal opacity-60 tabular-nums">
              ({experiential.length})
            </span>
          </h2>
          <p className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>
            Retours d’expérience validés manuellement — jamais injectés automatiquement dans le LLM.
          </p>
          <form
            onSubmit={(e) => {
              e.preventDefault();
              if (!expTitle.trim() || !expContent.trim()) return;
              onAddSpaceRecord('experiential', expTitle.trim(), expContent.trim());
              setExpTitle('');
              setExpContent('');
            }}
            className="grid grid-cols-1 gap-2 sm:grid-cols-3"
          >
            <input
              type="text"
              value={expTitle}
              onChange={(e) => setExpTitle(e.target.value)}
              placeholder="Titre / leçon"
              className="h-10 rounded-lg border px-3 text-sm"
              style={{
                backgroundColor: 'var(--orion-panel)',
                borderColor: 'var(--orion-border)',
                color: 'var(--orion-text)',
              }}
            />
            <input
              type="text"
              value={expContent}
              onChange={(e) => setExpContent(e.target.value)}
              placeholder="Méthode validée ou erreur évitée"
              className="h-10 rounded-lg border px-3 text-sm"
              style={{
                backgroundColor: 'var(--orion-panel)',
                borderColor: 'var(--orion-border)',
                color: 'var(--orion-text)',
              }}
            />
            <button
              type="submit"
              className="h-10 rounded-lg px-4 text-sm font-semibold"
              style={{
                backgroundColor: 'var(--orion-accent)',
                color: 'var(--orion-accent-ink)',
              }}
            >
              Enregistrer la leçon
            </button>
          </form>
          {experiential.length > 0 && (
            <div className="space-y-2">
              {experiential.map((rec) => (
                <article
                  key={rec.id}
                  className="flex items-start justify-between gap-3 rounded-xl border p-4"
                  style={{
                    backgroundColor: 'var(--orion-panel)',
                    borderColor: 'var(--orion-border)',
                  }}
                >
                  <div className="min-w-0">
                    <div className="text-sm font-semibold" style={{ color: 'var(--orion-accent)' }}>
                      {rec.title}
                    </div>
                    <p className="mt-1 text-xs break-words">{rec.content}</p>
                  </div>
                  <button
                    type="button"
                    onClick={() => onRemoveSpaceRecord?.('experiential', rec.id)}
                    aria-label="Supprimer cette entrée expérientielle"
                    className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg border"
                    style={{ borderColor: 'var(--orion-border)' }}
                  >
                    <Trash2 className="h-3.5 w-3.5" />
                  </button>
                </article>
              ))}
            </div>
          )}
        </section>
      )}

      {/* Isolated Private Vault (never plaintext localStorage, never LLM) */}
      {onToggleVaultLock && (
        <section
          className="space-y-4 rounded-2xl border p-5"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border)',
          }}
        >
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div>
              <h2 className="flex items-center gap-2 font-display text-lg font-bold">
                {vaultUnlocked ? <Unlock className="h-4 w-4" /> : <Lock className="h-4 w-4" />}
                Coffre privé isolé
              </h2>
              <p className="mt-1 text-xs" style={{ color: 'var(--orion-text-muted)' }}>
                Jamais écrit en clair dans localStorage ni envoyé à Qwen/recherche externe. Persistant uniquement via sauvegarde chiffrée ORIONBK1.
              </p>
            </div>
            <button
              type="button"
              onClick={() => onToggleVaultLock(!vaultUnlocked)}
              className="rounded-xl border px-3.5 py-2 text-xs font-semibold"
              style={{
                borderColor: vaultUnlocked ? 'var(--orion-warning)' : 'var(--orion-accent)',
                color: vaultUnlocked ? 'var(--orion-warning)' : 'var(--orion-accent)',
              }}
            >
              {vaultUnlocked ? 'Verrouiller le coffre' : 'Déverrouiller le coffre'}
            </button>
          </div>

          {vaultUnlocked && onAddSpaceRecord && (
            <>
              <form
                onSubmit={(e) => {
                  e.preventDefault();
                  if (!vaultTitle.trim() || !vaultContent.trim()) return;
                  onAddSpaceRecord('private_vault', vaultTitle.trim(), vaultContent.trim());
                  setVaultTitle('');
                  setVaultContent('');
                }}
                className="grid grid-cols-1 gap-2 sm:grid-cols-3"
              >
                <input
                  type="text"
                  value={vaultTitle}
                  onChange={(e) => setVaultTitle(e.target.value)}
                  placeholder="Libellé sensible"
                  className="h-10 rounded-lg border px-3 text-sm"
                  style={{
                    backgroundColor: 'var(--orion-bg)',
                    borderColor: 'var(--orion-border)',
                    color: 'var(--orion-text)',
                  }}
                />
                <input
                  type="password"
                  value={vaultContent}
                  onChange={(e) => setVaultContent(e.target.value)}
                  placeholder="Valeur privée (masquée)"
                  className="h-10 rounded-lg border px-3 text-sm"
                  style={{
                    backgroundColor: 'var(--orion-bg)',
                    borderColor: 'var(--orion-border)',
                    color: 'var(--orion-text)',
                  }}
                />
                <button
                  type="submit"
                  className="h-10 rounded-lg px-4 text-sm font-semibold"
                  style={{
                    backgroundColor: 'var(--orion-accent)',
                    color: 'var(--orion-accent-ink)',
                  }}
                >
                  Stocker au coffre
                </button>
              </form>
              {privateVaultRecords.length > 0 && (
                <div className="space-y-2">
                  {privateVaultRecords.map((rec) => (
                    <div
                      key={rec.id}
                      className="flex items-center justify-between gap-3 rounded-lg border px-3.5 py-2.5 text-xs"
                      style={{
                        backgroundColor: 'var(--orion-bg)',
                        borderColor: 'var(--orion-border)',
                      }}
                    >
                      <span className="font-semibold">{rec.title} — ••••••••</span>
                      <button
                        type="button"
                        onClick={() => onRemoveSpaceRecord?.('private_vault', rec.id)}
                        aria-label="Supprimer du coffre"
                        className="flex h-7 w-7 items-center justify-center rounded border"
                        style={{ borderColor: 'var(--orion-border)' }}
                      >
                        <Trash2 className="h-3 w-3" />
                      </button>
                    </div>
                  ))}
                </div>
              )}
            </>
          )}
        </section>
      )}

      {/* Confirm Clear Modal */}
      <OrionModal
        open={confirmTarget !== null}
        title={
          confirmTarget === 'MEMORY'
            ? 'Effacer la mémoire utilisateur ?'
            : confirmTarget === 'KNOWLEDGE'
              ? 'Effacer les connaissances ?'
              : 'Effacer l’historique ?'
        }
        onClose={() => setConfirmTarget(null)}
        footer={
          <>
            <button
              type="button"
              onClick={() => setConfirmTarget(null)}
              className="rounded-xl border px-4 py-2 text-sm font-medium"
              style={{ borderColor: 'var(--orion-border)' }}
            >
              Annuler
            </button>
            <button
              type="button"
              onClick={() => {
                if (confirmTarget === 'MEMORY') onClearMemories();
                if (confirmTarget === 'KNOWLEDGE') onClearKnowledge();
                if (confirmTarget === 'HISTORY') onClearHistory();
                setConfirmTarget(null);
              }}
              className="rounded-xl px-4 py-2 text-sm font-semibold text-white"
              style={{ backgroundColor: '#DC2626' }}
            >
              Effacer
            </button>
          </>
        }
      >
        <p style={{ color: 'var(--orion-text-muted)' }}>
          {confirmTarget === 'MEMORY'
            ? 'Cette opération supprimera les informations mémorisées par ORION.'
            : confirmTarget === 'KNOWLEDGE'
              ? 'Cette opération supprimera les connaissances acquises localement.'
              : 'Cette opération supprimera les conversations enregistrées.'}
        </p>
      </OrionModal>

      {/* Add Fact Modal */}
      <OrionModal
        open={addOpen}
        title="Ajouter un fait en mémoire"
        onClose={() => setAddOpen(false)}
      >
        <form onSubmit={handleAddSubmit} className="space-y-4">
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
            <label className="space-y-1 text-xs">
              <span style={{ color: 'var(--orion-text-muted)' }}>Sujet</span>
              <input
                type="text"
                value={subject}
                onChange={(e) => setSubject(e.target.value)}
                required
                className="h-10 w-full rounded-lg border px-3 text-sm"
                style={{
                  backgroundColor: 'var(--orion-bg)',
                  borderColor: 'var(--orion-border)',
                  color: 'var(--orion-text)',
                }}
              />
            </label>
            <label className="space-y-1 text-xs">
              <span style={{ color: 'var(--orion-text-muted)' }}>Prédicat</span>
              <input
                type="text"
                value={predicate}
                onChange={(e) => setPredicate(e.target.value)}
                required
                className="h-10 w-full rounded-lg border px-3 text-sm"
                style={{
                  backgroundColor: 'var(--orion-bg)',
                  borderColor: 'var(--orion-border)',
                  color: 'var(--orion-text)',
                }}
              />
            </label>
          </div>
          <label className="block space-y-1 text-xs">
            <span style={{ color: 'var(--orion-text-muted)' }}>Valeur</span>
            <input
              type="text"
              value={value}
              onChange={(e) => setValue(e.target.value)}
              placeholder="Ex. : actif, désactivé, Lyon…"
              required
              className="h-10 w-full rounded-lg border px-3 text-sm"
              style={{
                backgroundColor: 'var(--orion-bg)',
                borderColor: 'var(--orion-border)',
                color: 'var(--orion-text)',
              }}
            />
          </label>
          <label className="block space-y-1 text-xs">
            <span style={{ color: 'var(--orion-text-muted)' }}>Portée mémoire</span>
            <select
              value={scope}
              onChange={(e) => setScope(e.target.value as OrionMemoryScope)}
              className="h-10 w-full rounded-lg border px-3 text-sm"
              style={{
                backgroundColor: 'var(--orion-bg)',
                borderColor: 'var(--orion-border)',
                color: 'var(--orion-text)',
              }}
            >
              <option value="personal">Mémoire personnelle</option>
              <option value="mission">Mémoire de mission</option>
            </select>
          </label>
          <label className="block space-y-1 text-xs">
            <span style={{ color: 'var(--orion-text-muted)' }}>Détail (optionnel)</span>
            <textarea
              value={content}
              onChange={(e) => setContent(e.target.value)}
              rows={3}
              placeholder="Texte complet conservé dans la mémoire structurée…"
              className="w-full rounded-lg border p-3 text-sm"
              style={{
                backgroundColor: 'var(--orion-bg)',
                borderColor: 'var(--orion-border)',
                color: 'var(--orion-text)',
              }}
            />
          </label>
          <div className="flex justify-end gap-3 pt-2">
            <button
              type="button"
              onClick={() => setAddOpen(false)}
              className="rounded-xl border px-4 py-2 text-sm font-medium"
              style={{ borderColor: 'var(--orion-border)' }}
            >
              Annuler
            </button>
            <button
              type="submit"
              className="rounded-xl px-4 py-2 text-sm font-semibold"
              style={{
                backgroundColor: 'var(--orion-accent)',
                color: 'var(--orion-accent-ink)',
              }}
            >
              Enregistrer
            </button>
          </div>
        </form>
      </OrionModal>
    </div>
  );
};
