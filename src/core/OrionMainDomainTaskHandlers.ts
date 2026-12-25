import type { OrionMainDomainCapabilityHandlers } from './OrionMainDomainExecutors';
import type { OrionPersonalTask, OrionTaskPriority, OrionTaskStatus } from './types';

export interface OrionTaskRuntimePort {
  list(): OrionPersonalTask[];
  stats(): { total: number; pending: number; inProgress: number; completed: number; cancelled: number; overdue: number };
  add(input: { title: string; notes?: string; priority?: OrionTaskPriority; dueAtMillis?: number | null; reminderLabel?: string | null }): OrionPersonalTask | null;
  setStatus(id: string, status: OrionTaskStatus): OrionPersonalTask | null;
}

const priorities: readonly OrionTaskPriority[] = ['low', 'medium', 'high'];
const statuses: readonly OrionTaskStatus[] = ['pending', 'in_progress', 'completed', 'cancelled'];

export function createOrionMainDomain09Handlers(port: OrionTaskRuntimePort): OrionMainDomainCapabilityHandlers {
  return {
    'main-domain-09:Liste de tâches': (input) => {
      if (input.action === 'create') {
        if (input.explicitUserConsent !== true) throw new Error('TASK_CREATION_REQUIRES_EXPLICIT_REQUEST');
        const title = typeof input.title === 'string' ? input.title.trim() : '';
        if (!title || title.length > 240) throw new Error('TASK_TITLE_REQUIRED_OR_TOO_LONG');
        const priority = priorities.includes(input.priority as OrionTaskPriority)
          ? input.priority as OrionTaskPriority : 'medium';
        const dueAtMillis = typeof input.dueAtMillis === 'number' && Number.isFinite(input.dueAtMillis)
          ? input.dueAtMillis : null;
        const task = port.add({
          title,
          ...(typeof input.notes === 'string' ? { notes: input.notes.slice(0, 2_000) } : {}),
          priority,
          dueAtMillis,
          ...(typeof input.reminderLabel === 'string' ? { reminderLabel: input.reminderLabel.slice(0, 120) } : {}),
        });
        if (!task) throw new Error('TASK_MANAGER_UNAVAILABLE_OR_WRITE_FAILED');
        return { action: 'created', task, requiresCoreValidation: true };
      }
      if (input.action !== undefined && input.action !== 'list') throw new Error('TASK_ACTION_UNSUPPORTED');
      return { action: 'list', tasks: port.list(), stats: port.stats(), requiresCoreValidation: true };
    },
    'main-domain-09:Priorisation': (_input) => {
      const tasks = port.list();
      const rank: Record<OrionTaskPriority, number> = { high: 0, medium: 1, low: 2 };
      const ordered = [...tasks].sort((a, b) =>
        rank[a.priority] - rank[b.priority] ||
        (a.dueAtMillis ?? Number.MAX_SAFE_INTEGER) - (b.dueAtMillis ?? Number.MAX_SAFE_INTEGER) ||
        a.createdAtMillis - b.createdAtMillis
      );
      return { orderedTasks: ordered, method: 'priority-then-deadline-then-created', noTaskMutation: true, requiresCoreValidation: true };
    },
    'main-domain-09:Suivi d’avancement': (input) => {
      const id = typeof input.taskId === 'string' ? input.taskId : '';
      if (id && input.status !== undefined) {
        if (input.explicitUserConsent !== true) throw new Error('TASK_STATUS_CHANGE_REQUIRES_EXPLICIT_REQUEST');
        if (!statuses.includes(input.status as OrionTaskStatus)) throw new Error('TASK_STATUS_INVALID');
        const updated = port.setStatus(id, input.status as OrionTaskStatus);
        if (!updated) throw new Error('TASK_NOT_FOUND_OR_UPDATE_FAILED');
        return { updatedTask: updated, stats: port.stats(), requiresCoreValidation: true };
      }
      return { tasks: port.list(), stats: port.stats(), requiresCoreValidation: true };
    },
  };
}
