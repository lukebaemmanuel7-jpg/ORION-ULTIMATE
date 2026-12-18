import React, { useMemo, useState } from 'react';
import { Play } from 'lucide-react';
import { buildAgentPlan } from '../core/OrionMasterAgent';
import { OrionAgentTaskState, OrionMasterAgentResult } from '../core/types';

interface MasterAgentViewProps {
  onExecute: (request: string) => Promise<OrionMasterAgentResult>;
}

export const MasterAgentView: React.FC<MasterAgentViewProps> = ({ onExecute }) => {
  const [request, setRequest] = useState('');
  const [running, setRunning] = useState(false);
  const [result, setResult] = useState<OrionMasterAgentResult | null>(null);
  const [error, setError] = useState<string | null>(null);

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
    setRunning(true);
    setError(null);
    setResult(null);
    try {
      const output = await onExecute(trimmed);
      setResult(output);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Erreur inconnue.');
    } finally {
      setRunning(false);
    }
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
        <h2 className="font-display text-xl font-bold">Orchestration des compétences</h2>
        <p className="mt-1.5 text-sm" style={{ color: 'var(--orion-text-muted)' }}>
          Le Master Agent décompose la demande selon l’intention détectée, exécute les spécialistes
          mémoire et recherche Web en parallèle, puis transmet les résultats à la synthèse.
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
              {result.success ? 'Exécution terminée' : 'Exécution incomplète'}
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
                      Erreur : {task.errorCode}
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
                          {art.source && (
                            <>
                              {' — '}
                              <a
                                href={art.source}
                                target="_blank"
                                rel="noopener noreferrer"
                                className="underline break-all"
                                style={{ color: 'var(--orion-accent)' }}
                              >
                                {art.source}
                              </a>
                            </>
                          )}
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
    </div>
  );
};
