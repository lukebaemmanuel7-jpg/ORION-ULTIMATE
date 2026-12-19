import React, { useMemo, useRef, useState } from 'react';
import { Play, Square, Trash2 } from 'lucide-react';
import { buildAgentPlan } from '../core/OrionMasterAgent';
import {
  OrionAgentTaskState,
  OrionMasterAgentResult,
  OrionMissionHistoryEntry,
} from '../core/types';
import { toSafeExternalUrl } from '../core/OrionApiAdapter';

interface MasterAgentViewProps {
  history: OrionMissionHistoryEntry[];
  onExecute: (
    request: string,
    options?: { signal?: AbortSignal }
  ) => Promise<OrionMasterAgentResult>;
  onClearHistory: () => void;
}

export const MasterAgentView: React.FC<MasterAgentViewProps> = ({
  history,
  onExecute,
  onClearHistory,
}) => {
  const [request, setRequest] = useState('');
  const [running, setRunning] = useState(false);
  const [result, setResult] = useState<OrionMasterAgentResult | null>(null);
  const [error, setError] = useState<string | null>(null);
  const abortRef = useRef<AbortController | null>(null);

  const previewPlan = useMemo(() => {
    const trimmed = request.trim();
    if (!trimmed) return null;
    try {
      return buildAgentPlan(trimmed);
    } catch {
      return null;
    }
  }, [request]);

  const handleRun = async (event: React.FormEvent) => {
    event.preventDefault();
    const trimmed = request.trim();
    if (!trimmed || running) return;
    const controller = new AbortController();
    abortRef.current = controller;
    setRunning(true);
    setError(null);
    setResult(null);
    try {
      const output = await onExecute(trimmed, { signal: controller.signal });
      setResult(output);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Erreur inconnue.');
    } finally {
      abortRef.current = null;
      setRunning(false);
    }
  };

  const handleCancel = () => {
    abortRef.current?.abort();
  };

  return (
    <div className="mx-auto w-full max-w-4xl space-y-6">
      <section
        className="rounded-2xl border p-6"
        style={{
          backgroundColor: 'var(--orion-panel)',
          borderColor: 'var(--orion-border)',
        }}
      >
        <h2 className="font-display text-xl font-bold">Orchestration séquentielle des compétences</h2>
        <p className="mt-1.5 text-sm" style={{ color: 'var(--orion-text-muted)' }}>
          Sous l’autorité unique de CORE, le Master Agent décompose la demande selon l’intention
          détectée et exécute les spécialistes <strong>séquentiellement par défaut</strong> afin de
          préserver la mémoire et le processeur de l’appareil.
        </p>

        <form onSubmit={handleRun} className="mt-5 space-y-4">
          <textarea
            value={request}
            onChange={(e) => setRequest(e.target.value)}
            rows={4}
            placeholder="Ex. : Recherche les informations sur l'astronomie et rappelle-moi ce que tu as en mémoire..."
            className="w-full resize-y rounded-xl border p-4 text-sm"
            style={{
              backgroundColor: 'var(--orion-bg)',
              borderColor: 'var(--orion-border)',
              color: 'var(--orion-text)',
            }}
          />

          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="flex flex-wrap gap-2">
              {[
                'Recherche sur le web la station spatiale internationale',
                'Rappelle-moi mes préférences en mémoire',
              ].map((example) => (
                <button
                  key={example}
                  type="button"
                  onClick={() => setRequest(example)}
                  className="rounded-lg border px-3 py-1.5 text-xs transition-colors"
                  style={{
                    borderColor: 'var(--orion-border)',
                    color: 'var(--orion-text-muted)',
                  }}
                >
                  {example}
                </button>
              ))}
            </div>

            <div className="flex items-center gap-2">
              {running && (
                <button
                  type="button"
                  onClick={handleCancel}
                  className="flex items-center gap-2 rounded-xl border px-4 py-2.5 text-sm font-semibold whitespace-nowrap"
                  style={{
                    borderColor: 'var(--orion-danger)',
                    color: 'var(--orion-danger)',
                  }}
                >
                  <Square className="h-3.5 w-3.5" />
                  Annuler
                </button>
              )}
              <button
                type="submit"
                disabled={!request.trim() || running}
                className="flex items-center gap-2 rounded-xl px-5 py-2.5 text-sm font-semibold transition-opacity disabled:opacity-40 whitespace-nowrap"
                style={{
                  backgroundColor: 'var(--orion-accent)',
                  color: 'var(--orion-accent-ink)',
                }}
              >
                <Play className="h-4 w-4" />
                {running ? 'Exécution en cours…' : 'Analyser et exécuter'}
              </button>
            </div>
          </div>
        </form>
      </section>

      {previewPlan && (
        <section
          className="rounded-2xl border p-6"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border)',
          }}
        >
          <h3
            className="font-display text-sm font-semibold"
            style={{ color: 'var(--orion-accent)' }}
          >
            Plan détecté ({previewPlan.tasks.length} étape{previewPlan.tasks.length > 1 ? 's' : ''})
          </h3>
          <ol className="mt-3 space-y-2 text-sm">
            {previewPlan.tasks.map((task, idx) => (
              <li
                key={task.id}
                className="flex flex-wrap items-center justify-between gap-2 border-b pb-2 last:border-b-0 last:pb-0"
                style={{ borderColor: 'var(--orion-border)' }}
              >
                <span>
                  <span className="font-mono-data mr-2 opacity-60">0{idx + 1}.</span>
                  <span className="font-medium">{task.id}</span>
                  <span className="mx-2 opacity-40">·</span>
                  <span style={{ color: 'var(--orion-text-muted)' }}>agent : {task.agentId}</span>
                </span>
                {(task.dependsOn?.length ?? 0) > 0 && (
                  <span className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>
                    Dépend de : {task.dependsOn?.join(', ')}
                  </span>
                )}
              </li>
            ))}
          </ol>
        </section>
      )}

      {error && (
        <section
          className="rounded-2xl border p-5 text-sm"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-danger)',
            color: 'var(--orion-danger)',
          }}
        >
          Échec de l’orchestration : {error}
        </section>
      )}

      {result && (
        <section
          className="space-y-4 rounded-2xl border p-6"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border)',
          }}
        >
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h3 className="font-display text-lg font-semibold">
              {result.success
                ? 'Exécution terminée'
                : result.errorCode === 'cancelled'
                  ? 'Exécution annulée'
                  : 'Exécution incomplète'}
            </h3>
            {result.errorCode && (
              <span className="font-mono-data text-xs" style={{ color: 'var(--orion-warning)' }}>
                Code : {result.errorCode}
              </span>
            )}
          </div>

          <p className="text-sm" style={{ color: 'var(--orion-text-muted)' }}>
            Ordre d’exécution :{' '}
            <span className="font-mono-data">
              {result.executionOrder.length > 0
                ? result.executionOrder.join(' → ')
                : 'aucune tâche réussie'}
            </span>
          </p>

          <div className="space-y-3">
            {Object.values(result.taskResults).map((task) => {
              const stateColor =
                task.state === OrionAgentTaskState.SUCCESS
                  ? 'var(--orion-success)'
                  : task.state === OrionAgentTaskState.SKIPPED
                    ? 'var(--orion-warning)'
                    : 'var(--orion-danger)';

              return (
                <div
                  key={task.taskId}
                  className="rounded-xl border p-4 text-sm"
                  style={{
                    backgroundColor: 'var(--orion-bg)',
                    borderColor: 'var(--orion-border)',
                  }}
                >
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="font-semibold">
                      <span style={{ color: stateColor }}>[{task.state}]</span> {task.taskId}
                    </div>
                    <div
                      className="text-xs tabular-nums"
                      style={{ color: 'var(--orion-text-muted)' }}
                    >
                      agent : {task.agentId} · tentatives : {task.attempts}
                    </div>
                  </div>
                  {task.errorCode && (
                    <p className="mt-2 font-mono-data text-xs" style={{ color: stateColor }}>
                      Code : {task.errorCode}
                    </p>
                  )}
                  {task.content && (
                    <p className="mt-2 whitespace-pre-wrap leading-relaxed">{task.content}</p>
                  )}
                  {task.artifacts.length > 0 && (
                    <ul className="mt-3 space-y-1.5 border-t pt-2.5 text-xs" style={{ borderColor: 'var(--orion-border)' }}>
                      {task.artifacts.map((art, idx) => (
                        <li key={idx}>
                          <span className="font-medium">{art.title}</span>
                          {art.source && (() => {
                            const safeHref = toSafeExternalUrl(art.source);
                            return safeHref ? (
                              <>
                                {' — '}
                                <a
                                  href={safeHref}
                                  target="_blank"
                                  rel="noopener noreferrer"
                                  className="underline break-all"
                                  style={{ color: 'var(--orion-accent)' }}
                                >
                                  {art.source}
                                </a>
                              </>
                            ) : (
                              <span className="break-all opacity-75">{` — ${art.source}`}</span>
                            );
                          })()}
                        </li>
                      ))}
                    </ul>
                  )}
                </div>
              );
            })}
          </div>
        </section>
      )}

      {/* Mission Execution History */}
      {history.length > 0 && (
        <section className="space-y-3">
          <div className="flex items-center justify-between gap-2">
            <h3
              className="font-display text-xs font-bold tracking-[0.16em] uppercase"
              style={{ color: 'var(--orion-cyan)' }}
            >
              Historique des missions ({history.length})
            </h3>
            <button
              type="button"
              onClick={onClearHistory}
              className="flex items-center gap-1.5 rounded-lg border px-2.5 py-1 text-xs"
              style={{
                borderColor: 'var(--orion-border)',
                color: 'var(--orion-text-muted)',
              }}
            >
              <Trash2 className="h-3.5 w-3.5" />
              Effacer
            </button>
          </div>
          <div
            className="divide-y rounded-2xl border text-xs"
            style={{
              backgroundColor: 'var(--orion-panel)',
              borderColor: 'var(--orion-border)',
            }}
          >
            {[...history].reverse().slice(0, 15).map((entry) => (
              <div
                key={entry.id}
                className="flex flex-wrap items-center justify-between gap-2 px-5 py-3.5"
                style={{ borderColor: 'var(--orion-border)' }}
              >
                <div className="min-w-0 flex-1 space-y-0.5">
                  <div className="truncate text-sm font-medium">{entry.request}</div>
                  <div className="font-mono-data text-[11px] tabular-nums" style={{ color: 'var(--orion-text-muted)' }}>
                    {new Date(entry.timestampMillis).toLocaleString('fr-FR')}
                    {entry.executionOrder.length > 0 && ` · ${entry.executionOrder.join(' → ')}`}
                  </div>
                </div>
                <span
                  className="font-mono-data shrink-0 font-semibold uppercase"
                  style={{
                    color: entry.success
                      ? 'var(--orion-success)'
                      : entry.cancelled
                        ? 'var(--orion-warning)'
                        : 'var(--orion-danger)',
                  }}
                >
                  {entry.success ? 'Succès' : entry.cancelled ? 'Annulée' : entry.errorCode ?? 'Échec'}
                </span>
              </div>
            ))}
          </div>
        </section>
      )}
    </div>
  );
};
