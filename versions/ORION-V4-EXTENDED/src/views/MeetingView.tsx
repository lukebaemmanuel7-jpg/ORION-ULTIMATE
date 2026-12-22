import React, { useState } from 'react';
import { Send } from 'lucide-react';
import { OrionAgentTaskState, OrionMasterAgentResult } from '../core/types';

interface MeetingViewProps {
  onExecute: (request: string) => Promise<OrionMasterAgentResult>;
}

const PARTICIPANTS = [
  { id: 'athena', name: 'ATHENA', role: 'Stratège', symbol: '◈', accent: 'var(--orion-cyan-bright)' },
  { id: 'seshat', name: 'SESHAT', role: 'Recherche', symbol: '⌕', accent: 'var(--orion-warning)' },
  { id: 'thoth', name: 'THOTH', role: 'Sciences', symbol: '△', accent: 'var(--orion-success)' },
  { id: 'harmonia', name: 'HARMONIA', role: 'Synthèse', symbol: '◈', accent: 'var(--orion-purple)' },
];

export const MeetingView: React.FC<MeetingViewProps> = ({ onExecute }) => {
  const [topic, setTopic] = useState(
    'Quelle stratégie mémoire et modèle local privilégier sur un Infinix ?'
  );
  const [running, setRunning] = useState(false);
  const [result, setResult] = useState<OrionMasterAgentResult | null>(null);

  const handleSubmit = async (event: React.FormEvent) => {
    event.preventDefault();
    const cleaned = topic.trim();
    if (!cleaned || running) return;
    setRunning(true);
    try {
      const outcome = await onExecute(cleaned);
      setResult(outcome);
    } finally {
      setRunning(false);
    }
  };

  return (
    <div className="mx-auto w-full max-w-4xl space-y-6">
      {/* Header status card */}
      <section
        className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border p-5"
        style={{
          backgroundColor: 'var(--orion-panel)',
          borderColor: 'var(--orion-border-strong)',
        }}
      >
        <div>
          <h2 className="font-display text-lg font-bold">Think Tank — Consultation ORION</h2>
          <p className="mt-1 text-xs" style={{ color: 'var(--orion-text-muted)' }}>
            Exécution séquentielle réelle via CORE / OrionMasterAgent. Aucun échange simulé.
          </p>
        </div>
        <span
          className="font-mono-data text-xs font-semibold tracking-[0.12em] uppercase"
          style={{ color: running ? 'var(--orion-warning)' : 'var(--orion-cyan)' }}
        >
          {running ? 'Consultation en cours' : 'Mission · Prêt'}
        </span>
      </section>

      {/* Participant chips */}
      <section className="space-y-3">
        <h3
          className="font-display text-xs font-bold tracking-[0.16em] uppercase"
          style={{ color: 'var(--orion-cyan)' }}
        >
          Facettes subordonnées à CORE
        </h3>
        <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
          {PARTICIPANTS.map((p) => (
              <div
                key={p.id}
                className="flex flex-col items-center rounded-2xl border px-3 py-3 text-center"
                style={{
                  backgroundColor: 'var(--orion-panel)',
                  borderColor: running ? 'var(--orion-border-strong)' : 'var(--orion-border)',
                }}
              >
                <span className="text-xl" style={{ color: p.accent }}>
                  {p.symbol}
                </span>
                <span
                  className="mt-1.5 font-display text-[11px] font-bold tracking-[0.12em] uppercase"
                  style={{ color: 'var(--orion-cyan-bright)' }}
                >
                  {p.name}
                </span>
                <span className="text-[11px]" style={{ color: 'var(--orion-text-muted)' }}>
                  {p.role}
                </span>
              </div>
          ))}
        </div>
      </section>

      {/* Topic input */}
      <form
        onSubmit={(e) => void handleSubmit(e)}
        className="flex flex-col gap-3 rounded-2xl border p-4 sm:flex-row sm:items-center"
        style={{
          backgroundColor: 'var(--orion-panel)',
          borderColor: 'var(--orion-border)',
        }}
      >
        <input
          type="text"
          value={topic}
          onChange={(e) => setTopic(e.target.value)}
          placeholder="Sujet de consultation soumis à CORE…"
          className="h-11 flex-1 rounded-xl border px-4 text-sm"
          style={{
            backgroundColor: 'var(--orion-panel-deep)',
            borderColor: 'var(--orion-border)',
            color: 'var(--orion-text)',
          }}
        />
        <button
          type="submit"
          disabled={running || !topic.trim()}
          className="flex h-11 shrink-0 items-center justify-center gap-2 rounded-xl px-5 text-sm font-semibold whitespace-nowrap disabled:opacity-40"
          style={{
            backgroundColor: 'var(--orion-accent)',
            color: 'var(--orion-accent-ink)',
          }}
        >
          <Send className="h-4 w-4" />
          {running ? 'Exécution…' : 'Consulter CORE'}
        </button>
      </form>

      {/* Real task results */}
      {result && (
        <section className="space-y-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h3
              className="font-display text-xs font-bold tracking-[0.16em] uppercase"
              style={{ color: 'var(--orion-cyan)' }}
            >
              Compte rendu d’exécution
            </h3>
            <span
              className="font-mono-data text-xs tabular-nums"
              style={{
                color: result.success ? 'var(--orion-success)' : 'var(--orion-warning)',
              }}
            >
              {result.success ? 'Terminé' : result.errorCode ?? 'Incomplet'}
            </span>
          </div>

          <div className="space-y-3">
            {Object.values(result.taskResults).map((task) => {
              const borderColor =
                task.state === OrionAgentTaskState.SUCCESS
                  ? 'var(--orion-accent)'
                  : task.state === OrionAgentTaskState.SKIPPED
                    ? 'var(--orion-warning)'
                    : 'var(--orion-danger)';
              return (
                <article
                  key={task.taskId}
                  className="rounded-2xl border p-4"
                  style={{
                    backgroundColor: 'var(--orion-panel)',
                    borderColor,
                  }}
                >
                  <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
                    <span
                      className="font-display font-bold tracking-[0.12em] uppercase"
                      style={{ color: 'var(--orion-cyan-bright)' }}
                    >
                      {task.agentId} · {task.taskId}
                    </span>
                    <span className="font-mono-data tabular-nums" style={{ color: 'var(--orion-text-muted)' }}>
                      {task.state} · {task.attempts} essai{task.attempts > 1 ? 's' : ''}
                    </span>
                  </div>
                  <p
                    className="mt-2 whitespace-pre-wrap text-sm leading-relaxed"
                    style={{ color: 'var(--orion-text-dim)' }}
                  >
                    {task.content ||
                      (task.errorCode
                        ? `Aucun contenu généré (${task.errorCode}). Connectez une passerelle Qwen locale sur localhost:8080 pour la synthèse linguistique.`
                        : 'Aucun contenu retourné.')}
                  </p>
                </article>
              );
            })}
          </div>
        </section>
      )}
    </div>
  );
};
