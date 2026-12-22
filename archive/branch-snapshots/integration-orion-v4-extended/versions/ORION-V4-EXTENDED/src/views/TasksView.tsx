import React, { useMemo, useState } from 'react';
import { Check, Plus, Trash2 } from 'lucide-react';
import { OrionPersonalTask, OrionTaskPriority, OrionTaskStatus } from '../core/types';
import { OrionTaskStats } from '../core/OrionTaskManager';
import { OrionModal } from '../components/OrionModal';

interface TasksViewProps {
  tasks: OrionPersonalTask[];
  stats: OrionTaskStats;
  onAddTask: (params: {
    title: string;
    notes: string;
    priority: OrionTaskPriority;
    dueAtMillis: number | null;
    reminderLabel: string | null;
  }) => void;
  onSetStatus: (id: string, status: OrionTaskStatus) => void;
  onRemoveTask: (id: string) => void;
  onClearTasks: () => void;
}

const PRIORITY_LABEL: Record<OrionTaskPriority, string> = {
  high: 'Haute',
  medium: 'Moyenne',
  low: 'Basse',
};

const STATUS_LABEL: Record<OrionTaskStatus, string> = {
  pending: 'À faire',
  in_progress: 'En cours',
  completed: 'Terminée',
  cancelled: 'Annulée',
};

export const TasksView: React.FC<TasksViewProps> = ({
  tasks,
  stats,
  onAddTask,
  onSetStatus,
  onRemoveTask,
  onClearTasks,
}) => {
  const [filter, setFilter] = useState<'ALL' | 'OPEN' | 'DONE'>('OPEN');
  const [addOpen, setAddOpen] = useState(false);
  const [confirmClear, setConfirmClear] = useState(false);
  const [title, setTitle] = useState('');
  const [notes, setNotes] = useState('');
  const [priority, setPriority] = useState<OrionTaskPriority>('medium');
  const [dueDate, setDueDate] = useState('');
  const [reminderLabel, setReminderLabel] = useState('');

  const filtered = useMemo(() => {
    return tasks.filter((t) => {
      if (filter === 'OPEN') return t.status === 'pending' || t.status === 'in_progress';
      if (filter === 'DONE') return t.status === 'completed' || t.status === 'cancelled';
      return true;
    });
  }, [tasks, filter]);

  const handleCreate = (event: React.FormEvent) => {
    event.preventDefault();
    if (!title.trim()) return;
    const dueAtMillis = dueDate ? new Date(`${dueDate}T18:00:00`).getTime() : null;
    onAddTask({
      title: title.trim(),
      notes: notes.trim(),
      priority,
      dueAtMillis: dueAtMillis !== null && Number.isFinite(dueAtMillis) ? dueAtMillis : null,
      reminderLabel: reminderLabel.trim() || null,
    });
    setTitle('');
    setNotes('');
    setPriority('medium');
    setDueDate('');
    setReminderLabel('');
    setAddOpen(false);
  };

  return (
    <div className="mx-auto w-full max-w-4xl space-y-6">
      {/* Stats Strip */}
      <section className="grid grid-cols-2 gap-3 sm:grid-cols-4">
        {[
          { label: 'Total', value: stats.total, color: 'var(--orion-accent-bright)' },
          { label: 'À faire / En cours', value: stats.pending + stats.inProgress, color: 'var(--orion-cyan-bright)' },
          { label: 'Terminées', value: stats.completed, color: 'var(--orion-success)' },
          { label: 'En retard', value: stats.overdue, color: stats.overdue > 0 ? 'var(--orion-danger)' : 'var(--orion-text-muted)' },
        ].map((item) => (
          <div
            key={item.label}
            className="rounded-2xl border p-4"
            style={{
              backgroundColor: 'var(--orion-panel)',
              borderColor: 'var(--orion-border)',
            }}
          >
            <div className="font-mono-data text-2xl font-medium tabular-nums" style={{ color: item.color }}>
              {item.value}
            </div>
            <div
              className="mt-1 text-[11px] font-semibold tracking-[0.1em] uppercase"
              style={{ color: 'var(--orion-text-muted)' }}
            >
              {item.label}
            </div>
          </div>
        ))}
      </section>

      {/* Toolbar */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div
          role="tablist"
          aria-label="Filtrer les tâches"
          className="flex items-center gap-1 rounded-xl border p-1"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border)',
          }}
        >
          {(
            [
              ['OPEN', 'Actives'],
              ['DONE', 'Clôturées'],
              ['ALL', 'Toutes'],
            ] as const
          ).map(([id, label]) => {
            const active = filter === id;
            return (
              <button
                key={id}
                type="button"
                role="tab"
                aria-selected={active}
                onClick={() => setFilter(id)}
                className="rounded-lg px-3 py-1.5 text-xs font-medium whitespace-nowrap transition-colors"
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

        <div className="flex items-center gap-2">
          {tasks.length > 0 && (
            <button
              type="button"
              onClick={() => setConfirmClear(true)}
              className="flex h-10 items-center gap-1.5 rounded-xl border px-3 text-xs font-medium whitespace-nowrap"
              style={{
                borderColor: 'var(--orion-border)',
                color: 'var(--orion-danger)',
              }}
            >
              <Trash2 className="h-3.5 w-3.5" />
              Tout effacer
            </button>
          )}
          <button
            type="button"
            onClick={() => setAddOpen(true)}
            className="flex h-10 items-center gap-2 rounded-xl px-4 text-sm font-semibold whitespace-nowrap"
            style={{
              backgroundColor: 'var(--orion-accent)',
              color: 'var(--orion-accent-ink)',
            }}
          >
            <Plus className="h-4 w-4" />
            Nouvelle tâche
          </button>
        </div>
      </div>

      {/* Note about separation */}
      <p className="text-xs" style={{ color: 'var(--orion-text-muted)' }}>
        Les tâches personnelles sont distinctes des missions techniques exécutées par le Master
        Agent. Elles sont incluses dans les sauvegardes chiffrées <span className="font-mono-data">ORIONBK1</span>.
      </p>

      {/* Task List */}
      {filtered.length === 0 ? (
        <div
          className="rounded-2xl border p-6 text-sm"
          style={{
            backgroundColor: 'var(--orion-panel)',
            borderColor: 'var(--orion-border)',
            color: 'var(--orion-text-muted)',
          }}
        >
          Aucune tâche dans cette vue.
        </div>
      ) : (
        <div className="space-y-3">
          {filtered.map((task) => {
            const done = task.status === 'completed';
            const overdue =
              (task.status === 'pending' || task.status === 'in_progress') &&
              task.dueAtMillis !== null &&
              task.dueAtMillis < Date.now();
            return (
              <article
                key={task.id}
                className="flex items-start justify-between gap-4 rounded-2xl border p-5"
                style={{
                  backgroundColor: 'var(--orion-panel)',
                  borderColor: overdue ? 'var(--orion-danger)' : 'var(--orion-border)',
                }}
              >
                <div className="flex min-w-0 items-start gap-3">
                  <button
                    type="button"
                    onClick={() => onSetStatus(task.id, done ? 'pending' : 'completed')}
                    className="mt-0.5 flex h-6 w-6 shrink-0 items-center justify-center rounded-lg border"
                    style={{
                      backgroundColor: done ? 'var(--orion-success)' : 'transparent',
                      borderColor: done ? 'var(--orion-success)' : 'var(--orion-border-strong)',
                      color: '#050505',
                    }}
                    aria-label={done ? 'Rouvrir cette tâche' : 'Marquer comme terminée'}
                  >
                    {done && <Check className="h-3.5 w-3.5" />}
                  </button>
                  <div className="min-w-0 space-y-1">
                    <h3
                      className={`font-display text-sm font-semibold ${done ? 'line-through opacity-60' : ''}`}
                      style={{ color: done ? 'var(--orion-text-muted)' : 'var(--orion-text)' }}
                    >
                      {task.title}
                    </h3>
                    {task.notes && (
                      <p className="text-xs leading-relaxed" style={{ color: 'var(--orion-text-dim)' }}>
                        {task.notes}
                      </p>
                    )}
                    <div className="text-xs tabular-nums" style={{ color: 'var(--orion-text-muted)' }}>
                      Priorité : {PRIORITY_LABEL[task.priority]}
                      <span aria-hidden="true"> · </span>
                      {STATUS_LABEL[task.status]}
                      {task.dueAtMillis !== null && (
                        <>
                          <span aria-hidden="true"> · </span>
                          <span style={{ color: overdue ? 'var(--orion-danger)' : undefined }}>
                            Échéance : {new Date(task.dueAtMillis).toLocaleDateString('fr-FR')}
                          </span>
                        </>
                      )}
                      {task.reminderLabel && (
                        <>
                          <span aria-hidden="true"> · </span>
                          Rappel : {task.reminderLabel}
                        </>
                      )}
                    </div>
                  </div>
                </div>
                <button
                  type="button"
                  onClick={() => onRemoveTask(task.id)}
                  className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg border opacity-70 hover:opacity-100"
                  style={{ borderColor: 'var(--orion-border)' }}
                  aria-label="Supprimer cette tâche"
                >
                  <Trash2 className="h-3.5 w-3.5" />
                </button>
              </article>
            );
          })}
        </div>
      )}

      {/* Add Task Modal */}
      <OrionModal
        open={addOpen}
        title="Nouvelle tâche personnelle"
        onClose={() => setAddOpen(false)}
      >
        <form onSubmit={handleCreate} className="space-y-4">
          <label className="block space-y-1 text-xs">
            <span style={{ color: 'var(--orion-text-muted)' }}>Titre</span>
            <input
              type="text"
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              required
              placeholder="Ex. : Tester le bridge Termux sur l’Infinix"
              className="h-10 w-full rounded-lg border px-3 text-sm"
              style={{
                backgroundColor: 'var(--orion-bg)',
                borderColor: 'var(--orion-border)',
                color: 'var(--orion-text)',
              }}
            />
          </label>
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
            <label className="space-y-1 text-xs">
              <span style={{ color: 'var(--orion-text-muted)' }}>Priorité</span>
              <select
                value={priority}
                onChange={(e) => setPriority(e.target.value as OrionTaskPriority)}
                className="h-10 w-full rounded-lg border px-3 text-sm"
                style={{
                  backgroundColor: 'var(--orion-bg)',
                  borderColor: 'var(--orion-border)',
                  color: 'var(--orion-text)',
                }}
              >
                <option value="high">Haute</option>
                <option value="medium">Moyenne</option>
                <option value="low">Basse</option>
              </select>
            </label>
            <label className="space-y-1 text-xs">
              <span style={{ color: 'var(--orion-text-muted)' }}>Échéance (optionnelle)</span>
              <input
                type="date"
                value={dueDate}
                onChange={(e) => setDueDate(e.target.value)}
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
            <span style={{ color: 'var(--orion-text-muted)' }}>Rappel (libellé local)</span>
            <input
              type="text"
              value={reminderLabel}
              onChange={(e) => setReminderLabel(e.target.value)}
              placeholder="Ex. : Demain matin 09h00"
              className="h-10 w-full rounded-lg border px-3 text-sm"
              style={{
                backgroundColor: 'var(--orion-bg)',
                borderColor: 'var(--orion-border)',
                color: 'var(--orion-text)',
              }}
            />
          </label>
          <label className="block space-y-1 text-xs">
            <span style={{ color: 'var(--orion-text-muted)' }}>Notes (optionnelles)</span>
            <textarea
              value={notes}
              onChange={(e) => setNotes(e.target.value)}
              rows={2}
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
              Ajouter
            </button>
          </div>
        </form>
      </OrionModal>

      <OrionModal
        open={confirmClear}
        title="Effacer toutes les tâches personnelles ?"
        onClose={() => setConfirmClear(false)}
        footer={
          <>
            <button
              type="button"
              onClick={() => setConfirmClear(false)}
              className="rounded-xl border px-4 py-2 text-sm font-medium"
              style={{ borderColor: 'var(--orion-border)' }}
            >
              Annuler
            </button>
            <button
              type="button"
              onClick={() => {
                onClearTasks();
                setConfirmClear(false);
              }}
              className="rounded-xl px-4 py-2 text-sm font-semibold text-white"
              style={{ backgroundColor: '#ff3b30' }}
            >
              Effacer
            </button>
          </>
        }
      >
        <p className="text-xs leading-relaxed" style={{ color: 'var(--orion-text-muted)' }}>
          Cette opération supprime uniquement vos tâches personnelles locales (sans affecter la
          mémoire ni l’historique des missions).
        </p>
      </OrionModal>
    </div>
  );
};
